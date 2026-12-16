package com.minecraftworks.pvctrades.client.sync;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;

import com.minecraftworks.pvctrades.sync.Travel;

/** How a player moves, as the {@code presence} tells the web pages (docs/sync-protocol.md). */
public final class PlayerTravel {
    private PlayerTravel() {}

    /**
     * The first that applies: flying with an elytra; in a boat or raft (chests too); in a minecart; on a horse-like
     * mount (horses, donkeys, mules, camels); on any other mount; swimming or in water; else walking.
     */
    public static Travel of(Player player) {
        if (player.isFallFlying()) {
            return Travel.ELYTRA;
        }
        Entity vehicle = player.getVehicle();
        if (vehicle instanceof AbstractBoat) {
            return Travel.BOAT;
        }
        if (vehicle instanceof AbstractMinecart) {
            return Travel.MINECART;
        }
        if (vehicle instanceof AbstractHorse) {
            return Travel.HORSE;
        }
        if (vehicle != null) {
            return Travel.RIDE;
        }
        return player.isSwimming() || player.isInWater() ? Travel.SWIM : Travel.WALK;
    }
}
