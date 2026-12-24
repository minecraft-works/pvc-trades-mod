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
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;

import com.minecraftworks.pvctrades.PvcTradesClient;
import com.minecraftworks.pvctrades.client.sync.SyncController;
import com.minecraftworks.pvctrades.report.FoundShops;
import com.minecraftworks.pvctrades.report.UnknownShopkeepers;
import com.minecraftworks.pvctrades.route.Position;

/**
 * Keeps the shops the player found ({@link FoundShops}): a marked shopkeeper that, used, opens a trade window or answers
 * that it has no offers. The HUD marks them with their distance; they are saved in {@code
 * config/pvctrades/found-shops.json} (written off the client thread) and forgotten once the website lists them or the
 * player adds them. Used on the client thread.
 */
public final class FoundShopsController {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    /** The shopkeeper answers this soon after it is used. */
    private static final long ANSWER_MS = 3000;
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
    /** The shop deals the found shops were last checked against. */
    private long checkedAt;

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

    /** The player used an entity: remembered when it is a shopkeeper the website doesn't list. */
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
        if (unknown.judge(name, mob.isNoAi(), place, deals.known()) == UnknownShopkeepers.Verdict.UNKNOWN) {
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

    /** Forgets the shops the website lists, once a new shop deals document is in. */
    public void tick() {
        long at = deals.deals().at();
        if (at != 0 && at != checkedAt) {
            checkedAt = at;
            if (found.forgetKnown(deals.known())) {
                save();
            }
        }
    }

    /** The player added the shop at a place: no longer a found shop. */
    public void reported(Position place) {
        if (found.forget(place)) {
            save();
        }
    }

    /** Forgets every found shop; returns how many there were. */
    public int clear() {
        int count = found.shops().size();
        if (found.clear()) {
            save();
        }
        return count;
    }

    /** The nearest found shops that can be reached from the player's world, nearest first. */
    public List<FoundShops.Shop> nearest(Position player, int max) {
        return found.nearest(player, max);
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
        boolean isNew = found.at(shop.place()) == null;
        if (found.found(new FoundShops.Shop(shop.place(), shop.markerY(), shop.name(), kind, shop.at()))) {
            save();
            if (isNew) {
                say.accept("Found " + (shop.name() == null ? "a shop" : shop.name()) + " that PVC Trades doesn't list"
                        + (kind == FoundShops.Kind.NO_OFFERS ? " (no offers now)" : "")
                        + ": it stays marked with its distance (/pvctrades found).");
            }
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
