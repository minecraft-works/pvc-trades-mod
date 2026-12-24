package com.minecraftworks.pvctrades.client.shops;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import com.minecraftworks.pvctrades.ModConfig;
import com.minecraftworks.pvctrades.PvcTradesClient;
import com.minecraftworks.pvctrades.deals.DealText;
import com.minecraftworks.pvctrades.deals.KnownShops;
import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.deals.ShopDealsFetcher;
import com.minecraftworks.pvctrades.deals.ShopIndex;
import com.minecraftworks.pvctrades.route.Position;

/**
 * The shop deals around the player: fetched from the history Worker while on the
 * trade server (at most every {@link #REFRESH_MS}), and every few ticks the nearby
 * shops the player can see. Used on the client thread.
 */
public final class DealsController {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    /** The document changes once an hour; the Worker's cache keeps it 10 minutes. */
    static final long REFRESH_MS = 10 * 60 * 1000;
    /** Most shops labelled at once. */
    private static final int MAX_SHOPS = 8;
    /** Ticks between working out the visible shops (ray casts). */
    private static final int VISIBILITY_TICKS = 5;
    /** Height of a shop's label point above its block: over the shopkeeper's head. */
    public static final double LABEL_HEIGHT = 2.4;
    /** A ray that stops this close to the shop still sees it (the shopkeeper's own block). */
    private static final double SEE_THROUGH = 1.5;

    private final ModConfig config;
    private final Executor clientThread;
    private final String userAgent;
    private final LongSupplier clock;

    private ShopDeals deals = ShopDeals.EMPTY;
    private ShopIndex index = new ShopIndex(List.of());
    private KnownShops known = KnownShops.NONE;
    private List<DealText.Nearby> visible = List.of();
    private @Nullable Position looked;
    private @Nullable ShopDealsFetcher fetcher;
    private @Nullable String fetcherUrl;
    private boolean fetching;
    private long lastFetch = Long.MIN_VALUE;
    private int ticks;

    public DealsController(ModConfig config, Executor clientThread, String userAgent, LongSupplier clock) {
        this.config = config;
        this.clientThread = clientThread;
        this.userAgent = userAgent;
        this.clock = clock;
    }

    /**
     * Fetches when due and works out the visible shops.
     *
     * @param active whether the player is on the trade server (or in the single-player test mode)
     * @param player the player, or {@code null} when not in a world
     */
    public void tick(boolean active, @Nullable LocalPlayer player) {
        if (!active || !(config.deals || config.unknownShops) || player == null) {
            visible = List.of();
            looked = null;
            return;
        }
        long now = clock.getAsLong();
        if (!fetching && (lastFetch == Long.MIN_VALUE || now - lastFetch >= REFRESH_MS)) {
            fetch(now);
        }
        if (!config.deals) {
            // Fetched only to know the shops: no labels
            visible = List.of();
            looked = null;
            return;
        }
        if (++ticks % VISIBILITY_TICKS == 0) {
            visible = see(player);
        }
        looked = lookedAt(player);
    }

    /** Uses a document (from the Worker, or the game test). */
    public void accept(ShopDeals document) {
        deals = document;
        index = new ShopIndex(document.shops());
        known = new KnownShops(document);
    }

    /** Every shop the website knows, closed ones included. */
    public KnownShops known() {
        return known;
    }

    /** The labelled shops, nearest first. */
    public List<DealText.Nearby> visible() {
        return visible;
    }

    /**
     * The place of the visible shop under the crosshair, as the shop deals give it ({@link DealText#lookedAt}), as of
     * the last tick; {@code null} for none.
     */
    public @Nullable Position looked() {
        return looked;
    }

    public ShopDeals deals() {
        return deals;
    }

    private void fetch(long now) {
        lastFetch = now;
        fetching = true;
        CompletableFuture<?> _ = fetcher()
                .fetch()
                .whenCompleteAsync(
                        (document, error) -> {
                            fetching = false;
                            if (error != null) {
                                LOG.debug("Shop deals not fetched: {}", error.toString());
                            } else if (document != null) {
                                document.ifPresent(this::accept);
                            }
                        },
                        clientThread);
    }

    private ShopDealsFetcher fetcher() {
        ShopDealsFetcher current = fetcher;
        if (current == null || !config.historyUrl.equals(fetcherUrl)) {
            current = new ShopDealsFetcher(URI.create(config.historyUrl), userAgent);
            fetcher = current;
            fetcherUrl = config.historyUrl;
        }
        return current;
    }

    /** The nearby shops with nothing solid between the player's eyes and the shopkeeper. */
    private List<DealText.Nearby> see(LocalPlayer player) {
        Position at = PvcTradesClient.position(player);
        List<DealText.Nearby> seen = new ArrayList<>();
        for (DealText.Nearby near : index.nearby(at, config.dealsDistance, MAX_SHOPS)) {
            Position place = near.shop().place();
            if (canSee(player, new Vec3(place.x() + 0.5, place.y() + 1.0, place.z() + 0.5))) {
                seen.add(near);
            }
        }
        return List.copyOf(seen);
    }

    /**
     * Whether nothing solid is between the player's eyes and a point: glass and other blocks drawn see-through don't
     * count, nor a block the ray stops at close to the point (the shopkeeper's own, its counter).
     */
    static boolean canSee(LocalPlayer player, Vec3 target) {
        HitResult hit = player.level()
                .clip(new ClipContext(
                        player.getEyePosition(), target, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceTo(target) <= SEE_THROUGH;
    }

    private @Nullable Position lookedAt(LocalPlayer player) {
        if (visible.isEmpty()) {
            return null;
        }
        Vec3 eyes = player.getEyePosition();
        Vec3 view = player.getViewVector(1);
        DealText.Nearby shop = DealText.lookedAt(
                visible,
                new Position(eyes.x, eyes.y, eyes.z, Position.OVERWORLD),
                new Position(view.x, view.y, view.z, Position.OVERWORLD));
        return shop == null ? null : shop.shop().place();
    }
}
