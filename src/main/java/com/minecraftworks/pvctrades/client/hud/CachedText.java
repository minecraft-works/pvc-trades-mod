package com.minecraftworks.pvctrades.client.hud;

import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * A text drawn every frame that changes now and then (a marker's distance): kept as one component while it stays the
 * same, so the game lays it out once (its visual order, the bidirectional text pass) rather than every frame. Used on
 * the render thread.
 */
final class CachedText {
    private String text = "";
    private MutableComponent component = Component.literal("");
    private int width;

    /** The component of this text, the same one as last time when the text is the same. */
    Component of(String next, Font font) {
        if (!next.equals(text)) {
            text = next;
            component = Component.literal(next);
            width = font.width(component);
        }
        return component;
    }

    /** The width of the text last asked for. */
    int width() {
        return width;
    }
}
