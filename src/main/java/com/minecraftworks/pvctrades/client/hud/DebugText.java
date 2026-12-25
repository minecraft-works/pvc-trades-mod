package com.minecraftworks.pvctrades.client.hud;

import net.minecraft.client.Minecraft;

/**
 * Whether the debug screen's text is open (F3), which the HUD keeps clear of. Not
 * {@code DebugScreenOverlay.showDebugScreen()}: since 26.x that is also true while any debug option is set to always
 * on, such as the hitboxes (F3+B) or chunk borders, which draw no text; the route panel and the markers then stayed
 * hidden for good.
 */
public final class DebugText {
    private DebugText() {}

    public static boolean shown(Minecraft minecraft) {
        return minecraft.debugEntries.isOverlayVisible();
    }
}
