package com.minecraftworks.pvctrades.client.hud;

import com.minecraftworks.pvctrades.route.Position;

/** The web app's Pale Garden colours (styles/base.css there), as ARGB for the HUD. */
public final class Palette {
    /** Panels: the pale oak log's bark, translucent. */
    static final int BACKGROUND = 0x90201A1D;
    /** Headers: leaf sage (--color-accent). */
    static final int ACCENT = 0xFFB2BEA8;

    static final int TEXT = 0xFFF2EEE8;
    static final int SECONDARY = 0xFFB8AEB0;
    /** --color-good-deal */
    static final int GOOD_DEAL = 0xFFA6C79A;
    /** --color-bad-deal: eyeblossom orange */
    static final int BAD_DEAL = 0xFFF08A24;
    /** --color-overworld: leaf green */
    static final int OVERWORLD = 0xFFA6C79A;
    /** --color-nether: eyeblossom orange */
    static final int NETHER = 0xFFF08A24;
    /** The End has no colour in the web app: chorus purple. */
    static final int END = 0xFFC9A6E0;
    /**
     * A shopkeeper the website doesn't list: a square like the route's, but black (with a light edge, to show on dark
     * blocks and at night), so it never reads as a stop.
     */
    static final int UNKNOWN_SHOP = 0xFF000000;
    /** A found shop that said it has no offers: the same square in grey. */
    static final int EMPTY_SHOP = 0xFF808080;

    private Palette() {}

    /** The colour of a world, so a place's world shows at a glance. */
    static int world(String world) {
        return switch (Position.worldId(world)) {
            case Position.NETHER -> NETHER;
            case Position.END -> END;
            default -> OVERWORLD;
        };
    }
}
