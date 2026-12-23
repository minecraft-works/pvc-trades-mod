package com.minecraftworks.pvctrades.report;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.deals.KnownShops;
import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.route.Position;

/**
 * Which mobs in the game the mod points out as a shop the website doesn't list: one with a name tag and no AI, as the
 * server's Shopkeepers are, where no known shop stands ({@link KnownShops}). Left out: villagers named "Lobotomite",
 * which the server's villager optimisation freezes but which are no shop, and shops reported in this game, until the
 * shop deals list them. Used on the client thread.
 */
public final class UnknownShopkeepers {
    /** The name that freezes a villager on the server (its villager optimisation): a trading hall, not a shop. */
    static final String OPTIMISED_VILLAGER = "lobotomite";

    private final List<Position> reported = new ArrayList<>();
    private KnownShops reportedShops = KnownShops.NONE;

    /**
     * Whether a mob is a shopkeeper the website doesn't know.
     *
     * @param name its name tag; {@code null} for none
     * @param noAi whether it has no AI
     * @param place its block
     * @param known the shops the website knows
     */
    public boolean isUnknown(@Nullable String name, boolean noAi, Position place, KnownShops known) {
        return looksLikeShopkeeper(name, noAi) && !known.knows(place) && !reportedShops.knows(place);
    }

    /** A shop at this place was reported: no longer pointed out in this game. */
    public void reported(Position place) {
        reported.add(place);
        reportedShops = new KnownShops(new ShopDeals(0, List.of(), List.copyOf(reported)));
    }

    static boolean looksLikeShopkeeper(@Nullable String name, boolean noAi) {
        return noAi
                && name != null
                && !name.isBlank()
                && !name.strip().toLowerCase(Locale.ROOT).equals(OPTIMISED_VILLAGER);
    }
}
