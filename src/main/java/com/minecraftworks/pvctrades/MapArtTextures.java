package com.minecraftworks.pvctrades;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.platform.NativeImage;
import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.material.MapColor;

import com.minecraftworks.pvctrades.mapart.MapArtCache;
import com.minecraftworks.pvctrades.mapart.MapColors;
import com.minecraftworks.pvctrades.mapart.Piece;

/**
 * The gallery's textures: one per picture and rotation, made from the indices with the game's own map palette when
 * first drawn (a few per frame, so scrolling never stalls), and released when out of view or when the gallery closes.
 */
final class MapArtTextures {
    private static final int SIDE = 128;
    private static final int QUARTER_TURNS = 4;
    /** Textures made in one frame at most. */
    private static final int MADE_PER_FRAME = 6;
    /** Textures kept at most (64 kB each): past it those the last frame didn't draw are freed. */
    private static final int MAX_TEXTURES = 256;

    private static final int BACKDROP = 0xFF202020;

    private final Minecraft minecraft;
    private final MapArtCache cache;
    private final Map<String, Identifier> textures = new HashMap<>();
    private final Set<String> unreadable = new HashSet<>();
    private final Set<String> drawn = new HashSet<>();
    private int made;

    MapArtTextures(Minecraft minecraft, MapArtCache cache) {
        this.minecraft = minecraft;
        this.cache = cache;
    }

    /** A new frame: what it draws is kept, and a few textures may be made. */
    void startFrame() {
        drawn.clear();
        made = 0;
    }

    /**
     * Draws a picture in a square.
     *
     * @param rotation quarter turns clockwise
     * @param now make its texture now, whatever this frame made already (the selected picture)
     */
    void draw(GuiGraphics graphics, String hash, int rotation, int x, int y, int size, boolean now) {
        String key = hash + "/" + Math.floorMod(rotation, QUARTER_TURNS);
        drawn.add(key);
        Identifier texture = textures.get(key);
        if (texture == null && (now || made < MADE_PER_FRAME)) {
            texture = make(hash, Math.floorMod(rotation, QUARTER_TURNS));
        }
        if (texture != null) {
            graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, 0, 0, size, size, SIDE, SIDE, SIDE, SIDE);
        }
    }

    /** Draws a larger picture centred in a square, each map with its rotation, empty frames left dark. */
    void drawPiece(GuiGraphics graphics, Piece.Layout layout, int x, int y, int size, boolean now) {
        int cell = Math.max(1, size / Math.max(layout.width(), layout.height()));
        int left = x + (size - cell * layout.width()) / 2;
        int top = y + (size - cell * layout.height()) / 2;
        graphics.fill(left, top, left + cell * layout.width(), top + cell * layout.height(), BACKDROP);
        for (int i = 0; i < layout.cells().size(); i++) {
            Piece.Cell map = layout.cells().get(i);
            if (map != null) {
                int column = i % layout.width();
                int row = i / layout.width();
                draw(graphics, map.hash(), map.rotation(), left + column * cell, top + row * cell, cell, now);
            }
        }
    }

    /** Frees a picture's textures, e.g. when it is forgotten. */
    void release(String hash) {
        textures.entrySet().removeIf(entry -> {
            if (!entry.getKey().startsWith(hash + "/")) {
                return false;
            }
            minecraft.getTextureManager().release(entry.getValue());
            return true;
        });
    }

    /** Past {@link #MAX_TEXTURES}, frees those the last frame didn't draw: between frames, never while one draws. */
    void trim() {
        if (textures.size() <= MAX_TEXTURES) {
            return;
        }
        textures.entrySet().removeIf(entry -> {
            if (drawn.contains(entry.getKey())) {
                return false;
            }
            minecraft.getTextureManager().release(entry.getValue());
            return true;
        });
    }

    /** Frees every texture: the gallery closed. */
    void close() {
        for (Identifier texture : textures.values()) {
            minecraft.getTextureManager().release(texture);
        }
        textures.clear();
    }

    private @Nullable Identifier make(String hash, int rotation) {
        if (unreadable.contains(hash)) {
            return null;
        }
        byte[] colors = cache.colors(hash);
        if (colors == null || colors.length != MapColors.SIZE) {
            unreadable.add(hash);
            return null;
        }
        made++;
        NativeImage image = new NativeImage(SIDE, SIDE, false);
        int last = SIDE - 1;
        for (int i = 0; i < colors.length; i++) {
            int index = Byte.toUnsignedInt(colors[i]);
            int x = i % SIDE;
            int y = i / SIDE;
            // Turned clockwise as the item frame draws it: the top-left corner goes to the top right
            int toX = switch (rotation) {
                case 1 -> last - y;
                case 2 -> last - x;
                case 3 -> y;
                default -> x;
            };
            int toY = switch (rotation) {
                case 1 -> x;
                case 2 -> last - y;
                case 3 -> last - x;
                default -> y;
            };
            image.setPixel(toX, toY, index < MapColors.PALETTE_SIZE ? MapColor.getColorFromPackedId(index) : 0);
        }
        Identifier id = Identifier.fromNamespaceAndPath(PvcTradesClient.MOD_ID, "map_art/" + hash + "_" + rotation);
        minecraft.getTextureManager().register(id, new DynamicTexture(() -> "PVC Trades map art " + hash, image));
        textures.put(hash + "/" + rotation, id);
        return id;
    }
}
