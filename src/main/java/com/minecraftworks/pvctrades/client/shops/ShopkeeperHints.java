package com.minecraftworks.pvctrades.client.shops;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

import com.minecraftworks.pvctrades.ModConfig;
import com.minecraftworks.pvctrades.PvcTradesClient;
import com.minecraftworks.pvctrades.client.sync.SyncController;
import com.minecraftworks.pvctrades.deals.KnownShops;
import com.minecraftworks.pvctrades.report.UnknownShopkeepers;
import com.minecraftworks.pvctrades.route.Position;

/**
 * The shopkeepers around the player that the website doesn't list ({@link UnknownShopkeepers}), for the HUD to point
 * out: a server shop to add with its trade window's "Add to PVC Trades". Every few ticks, the ones the player can see
 * within the deals distance; only where that button shows (paired, on the trade server, the shop deals in). Used on the
 * client thread.
 */
public final class ShopkeeperHints {
    /** Ticks between looking for them: shopkeepers don't move. */
    private static final int SCAN_TICKS = 10;
    /** Most pointed out at once. */
    private static final int MAX_HINTS = 8;
    /** The hint's point above the mob's head: over its name tag. */
    private static final double ABOVE_HEAD = 0.9;

    /**
     * A shopkeeper to point out.
     *
     * @param point where its hint goes, over its head
     * @param distance from the player, blocks
     */
    public record Hint(Vec3 point, double distance) {}

    private final SyncController controller;
    private final DealsController deals;
    private final ModConfig config;
    private final UnknownShopkeepers unknown = new UnknownShopkeepers();
    private List<Hint> hints = List.of();
    private int ticks;

    public ShopkeeperHints(SyncController controller, DealsController deals, ModConfig config) {
        this.controller = controller;
        this.deals = deals;
        this.config = config;
    }

    /**
     * Looks for them when due.
     *
     * @param player the player, or {@code null} when not in a world
     */
    public void tick(@Nullable LocalPlayer player) {
        if (player == null
                || !config.unknownShops
                || !controller.isInTradeWorld()
                || !controller.isActive()
                || deals.deals().at() == 0) {
            hints = List.of();
            return;
        }
        if (++ticks % SCAN_TICKS == 0) {
            hints = scan(player);
        }
    }

    /** The shopkeepers to point out, nearest first. */
    public List<Hint> hints() {
        return hints;
    }

    /** The shops reported in this game, which are no longer pointed out. */
    public UnknownShopkeepers unknown() {
        return unknown;
    }

    private List<Hint> scan(LocalPlayer player) {
        KnownShops known = deals.known();
        String world = PvcTradesClient.world(player.level());
        double radius = config.dealsDistance;
        List<Hint> found = new ArrayList<>();
        for (Mob mob : player.level()
                .getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(radius))) {
            Component name = mob.getCustomName();
            BlockPos block = mob.blockPosition();
            Position place = new Position(block.getX(), block.getY(), block.getZ(), world);
            double distance = mob.distanceTo(player);
            if (distance <= radius
                    && unknown.isUnknown(name == null ? null : name.getString(), mob.isNoAi(), place, known)
                    && player.hasLineOfSight(mob)) {
                Vec3 point = new Vec3(mob.getX(), mob.getY() + mob.getBbHeight() + ABOVE_HEAD, mob.getZ());
                found.add(new Hint(point, distance));
            }
        }
        found.sort(Comparator.comparingDouble(Hint::distance));
        return List.copyOf(found.subList(0, Math.min(found.size(), MAX_HINTS)));
    }
}
