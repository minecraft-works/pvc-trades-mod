package com.minecraftworks.pvctrades.client.shops;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import com.minecraftworks.pvctrades.PvcTradesClient;
import com.minecraftworks.pvctrades.client.sync.SyncController;
import com.minecraftworks.pvctrades.report.FoundShops;
import com.minecraftworks.pvctrades.report.UnknownShopkeepers;
import com.minecraftworks.pvctrades.route.Position;

/**
 * Keeps the shops the player found ({@link FoundShops}): every shopkeeper the mod points out is spotted, and one that,
 * used, opens a trade window or answers that it has no offers is known to have trades or to be empty. The HUD marks
 * them with their distance; they are saved in {@code config/pvctrades/found-shops.json} (written off the client
 * thread) and stay, whatever the website lists later, until their shopkeeper is gone from the server.
 * Used on the client thread.
 */
public final class FoundShopsController {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    /** The shopkeeper answers this soon after it is used. */
    private static final long ANSWER_MS = 3000;
    /** Ticks between taking the spotted shopkeepers and ordering the found shops by distance. */
    private static final int REFRESH_TICKS = 10;
    /** Found shops this near (blocks) are looked at: the server sends their shopkeeper for sure. */
    private static final double CHECK_DISTANCE = 16;
    /** A shopkeeper this close to its shop's place (blocks) still stands there: as the website counts the same place. */
    private static final double SAME_PLACE_XZ = 1.5;

    private static final double SAME_PLACE_Y = 2.5;
    /** The marker's height over the mob's head, as the hint's. */
    private static final double ABOVE_HEAD = 0.9;

    /** A marked shopkeeper the player just used. */
    private record Used(
            Position place, double markerY, @Nullable String name, long at) {}

    private final SyncController controller;
    private final DealsController deals;
    private final UnknownShopkeepers unknown;
    private final Path file;
    private final Consumer<String> say;
    private final LongSupplier clock;
    private final ExecutorService io = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "PVC Trades found shops");
        thread.setDaemon(true);
        return thread;
    });
    private final FoundShops found;
    private @Nullable Used used;
    /** The found shops reachable from the player's world, nearest first, as of the last refresh. */
    private List<FoundShops.Shop> nearest = List.of();

    private int ticks;

    public FoundShopsController(
            SyncController controller,
            DealsController deals,
            UnknownShopkeepers unknown,
            Path file,
            Consumer<String> say,
            LongSupplier clock) {
        this.controller = controller;
        this.deals = deals;
        this.unknown = unknown;
        this.file = file;
        this.say = say;
        this.clock = clock;
        this.found = read(file);
    }

    /** The player used an entity: remembered when it is a shopkeeper the website doesn't list, or a found shop. */
    public void used(Entity entity) {
        used = null;
        if (!(entity instanceof Mob mob)
                || !controller.isInTradeWorld()
                || deals.deals().at() == 0) {
            return;
        }
        Component tag = mob.getCustomName();
        String name = tag == null || tag.getString().isBlank() ? null : tag.getString();
        BlockPos block = mob.blockPosition();
        Position place = new Position(block.getX(), block.getY(), block.getZ(), PvcTradesClient.world(mob.level()));
        if (found.at(place) != null
                || unknown.judge(name, mob.isNoAi(), place, deals.known()) == UnknownShopkeepers.Verdict.UNKNOWN) {
            used = new Used(place, mob.getY() + mob.getBbHeight() + ABOVE_HEAD, name, clock.getAsLong());
        }
    }

    /** A screen opened: a trade window just after using a marked shopkeeper makes it a found shop. */
    public void opened(Screen screen) {
        if (screen instanceof MerchantScreen) {
            answered(FoundShops.Kind.TRADES);
        }
    }

    /** A chat line came in: the answer that the shopkeeper just used has no offers makes it a found shop too. */
    public void message(Component message) {
        if (FoundShops.isNoOffersMessage(message.getString())) {
            answered(FoundShops.Kind.NO_OFFERS);
        }
    }

    /**
     * Every few ticks: the shopkeepers pointed out are spotted shops, those of the server's shops the website lists are
     * found shops with trades, a found shop near the player whose shopkeeper is gone from the server is forgotten, and
     * the found shops are ordered by their distance.
     *
     * @param player the player, {@code null} when not in a world
     * @param hints the shopkeepers pointed out now
     * @param listedAdmins the shopkeepers around of the server's shops the website lists
     */
    public void tick(
            @Nullable LocalPlayer player, List<ShopkeeperHints.Hint> hints, List<ShopkeeperHints.Hint> listedAdmins) {
        if (player == null || ++ticks % REFRESH_TICKS != 0) {
            return;
        }
        boolean changed = false;
        long now = clock.getAsLong();
        for (ShopkeeperHints.Hint hint : hints) {
            changed |= found.found(
                    new FoundShops.Shop(hint.place(), hint.point().y, hint.name(), FoundShops.Kind.SPOTTED, now));
        }
        for (ShopkeeperHints.Hint admin : listedAdmins) {
            // The website lists its trades; once found, only its own answers change it (empty: grey)
            if (found.at(admin.place()) == null) {
                changed |= found.found(
                        new FoundShops.Shop(admin.place(), admin.point().y, admin.name(), FoundShops.Kind.TRADES, now));
            }
        }
        Position at = PvcTradesClient.position(player);
        if (controller.isInTradeWorld()) {
            changed |= lookForShopkeepers(player, at);
        }
        if (changed) {
            save();
        }
        nearest = found.nearest(at);
    }

    /**
     * The found shops near the player, their chunk loaded: whether their shopkeeper (a mob without AI) still stands
     * there. One missing long enough was removed from the server: forgotten, with a chat line.
     *
     * @return whether a shop was forgotten
     */
    private boolean lookForShopkeepers(LocalPlayer player, Position at) {
        boolean forgotten = false;
        Level level = player.level();
        for (FoundShops.Shop shop : nearest) {
            Position place = shop.place();
            if (!place.world().equals(at.world())) {
                continue;
            }
            if (place.distanceTo(at) > CHECK_DISTANCE) {
                break;
            }
            BlockPos block = BlockPos.containing(place.x(), place.y(), place.z());
            if (!level.hasChunk(
                    SectionPos.blockToSectionCoord(block.getX()), SectionPos.blockToSectionCoord(block.getZ()))) {
                continue;
            }
            boolean present = !level.getEntitiesOfClass(
                            Mob.class, new AABB(block).inflate(SAME_PLACE_XZ, SAME_PLACE_Y, SAME_PLACE_XZ), Mob::isNoAi)
                    .isEmpty();
            if (found.looked(shop, present)) {
                forgotten = true;
                say.accept((shop.name() == null ? "A found shop" : shop.name())
                        + " is gone from the server: no longer marked.");
            }
        }
        return forgotten;
    }

    /** Forgets every found shop, for the game test's start; the player can't. Returns how many there were. */
    public int clear() {
        int count = found.shops().size();
        if (found.clear()) {
            save();
        }
        nearest = List.of();
        return count;
    }

    /** The found shops that can be reached from the player's world, nearest first, as of the last few ticks. */
    public List<FoundShops.Shop> nearest() {
        return nearest;
    }

    /** The found shop at a shopkeeper's place, {@code null} for none. */
    public FoundShops.@Nullable Shop at(Position place) {
        return found.at(place);
    }

    private void answered(FoundShops.Kind kind) {
        Used shop = used;
        if (shop == null || clock.getAsLong() - shop.at() > ANSWER_MS) {
            return;
        }
        if (found.found(new FoundShops.Shop(shop.place(), shop.markerY(), shop.name(), kind, shop.at()))) {
            save();
            say.accept((shop.name() == null ? "This shop" : shop.name())
                    + (kind == FoundShops.Kind.NO_OFFERS
                            ? " has no offers now: its square is grey."
                            : " has trades: its square is black.")
                    + " It stays marked with its distance (/pvctrades found).");
        }
    }

    private void save() {
        String json = found.toJson();
        CompletableFuture<?> _ = CompletableFuture.runAsync(
                        () -> {
                            try {
                                Path parent = file.getParent();
                                if (parent != null) {
                                    Files.createDirectories(parent);
                                }
                                Files.writeString(file, json, StandardCharsets.UTF_8);
                            } catch (IOException e) {
                                throw new UncheckedIOException(e);
                            }
                        },
                        io)
                .exceptionally(error -> {
                    LOG.warn("Could not save the found shops", error);
                    return null;
                });
    }

    private static FoundShops read(Path file) {
        if (!Files.exists(file)) {
            return new FoundShops();
        }
        try {
            return FoundShops.parse(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            LOG.warn("Could not read the found shops", e);
            return new FoundShops();
        }
    }
}
