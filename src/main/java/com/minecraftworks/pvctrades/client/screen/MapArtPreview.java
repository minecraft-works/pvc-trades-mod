package com.minecraftworks.pvctrades.client.screen;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.platform.NativeImage;
import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.material.MapColor;

import com.minecraftworks.pvctrades.PvcTradesClient;
import com.minecraftworks.pvctrades.mapart.MapArtColors;
import com.minecraftworks.pvctrades.mapart.MapColors;
import com.minecraftworks.pvctrades.mapart.MapEdges;
import com.minecraftworks.pvctrades.mapart.Piece;

/**
 * The map art list's preview: one texture per picture or larger picture shown, made with the game's own map palette
 * (a larger picture as one texture of at most {@link #MAX_SIDE} pixels, each map turned as it hangs). Its pictures'
 * colours are read off the client thread ({@link MapArtColors}): until they came, a dark square stands in. At most
 * {@link #MAX_TEXTURES} are kept; the oldest is released, and all when the list closes.
 */
final class MapArtPreview {
    /** Most textures kept. */
    private static final int MAX_TEXTURES = 4;
    /** A larger picture's texture is at most this wide or high. */
    private static final int MAX_SIDE = 256;

    private static final int MIN_CELL = 8;
    private static final int BACKDROP = 0xFF202020;

    private record Made(Identifier id, int width, int height) {}

    private final Minecraft minecraft;
    private final MapArtColors colors;
    private final Map<String, Made> textures = new LinkedHashMap<>(MAX_TEXTURES, 0.75f, true);
    /** Colours read for the textures to make, {@code null} for a picture that can't be read: kept until made. */
    private final Map<String, byte @Nullable []> fetched = new HashMap<>();

    private final Set<String> reading = new HashSet<>();
    private int made;

    MapArtPreview(Minecraft minecraft, MapArtColors colors) {
        this.minecraft = minecraft;
        this.colors = colors;
    }

    /**
     * Draws a picture or larger picture fitted into a square, at its top.
     *
     * @return the height drawn
     */
    int draw(GuiGraphicsExtractor graphics, String id, Piece.Layout layout, int x, int y, int size) {
        Made texture = textures.get(id);
        if (texture == null) {
            texture = make(layout);
            if (texture == null) {
                return drawWaiting(graphics, layout, x, y, size);
            }
            textures.put(id, texture);
            while (textures.size() > MAX_TEXTURES) {
                Map.Entry<String, Made> eldest = textures.entrySet().iterator().next();
                minecraft.getTextureManager().release(eldest.getValue().id());
                textures.remove(eldest.getKey());
            }
        }
        double scale = Math.min((double) size / texture.width(), (double) size / texture.height());
        int width = (int) (texture.width() * scale);
        int height = (int) (texture.height() * scale);
        graphics.blit(
                RenderPipelines.GUI_TEXTURED,
                texture.id(),
                x + (size - width) / 2,
                y,
                0,
                0,
                width,
                height,
                texture.width(),
                texture.height(),
                texture.width(),
                texture.height());
        return height;
    }

    /** The dark square of the texture's size, while its pictures are read. */
    private static int drawWaiting(GuiGraphicsExtractor graphics, Piece.Layout layout, int x, int y, int size) {
        int cell = cell(layout);
        double scale = Math.min((double) size / (layout.width() * cell), (double) size / (layout.height() * cell));
        int width = (int) (layout.width() * cell * scale);
        int height = (int) (layout.height() * cell * scale);
        int left = x + (size - width) / 2;
        graphics.fill(left, y, left + width, y + height, BACKDROP);
        return height;
    }

    /** Releases every texture: the list closed. */
    void close() {
        for (Made texture : textures.values()) {
            minecraft.getTextureManager().release(texture.id());
        }
        textures.clear();
        fetched.clear();
    }

    private static int cell(Piece.Layout layout) {
        return Math.clamp(MAX_SIDE / Math.max(layout.width(), layout.height()), MIN_CELL, MapEdges.SIDE);
    }

    /** The texture of a layout, {@code null} while its pictures are read (asked for now). */
    private @Nullable Made make(Piece.Layout layout) {
        Map<String, byte @Nullable []> pictures = new HashMap<>();
        boolean missing = false;
        for (Piece.Cell map : layout.cells()) {
            if (map == null || pictures.containsKey(map.hash())) {
                continue;
            }
            String hash = map.hash();
            byte[] known = fetched.containsKey(hash) ? fetched.get(hash) : colors.now(hash);
            if (known != null || fetched.containsKey(hash)) {
                pictures.put(hash, known);
            } else {
                missing = true;
                if (reading.add(hash)) {
                    colors.get(hash, found -> {
                        reading.remove(hash);
                        fetched.put(hash, found);
                    });
                }
            }
        }
        if (missing) {
            return null;
        }
        pictures.keySet().forEach(fetched::remove);
        return make(layout, pictures);
    }

    private Made make(Piece.Layout layout, Map<String, byte @Nullable []> pictures) {
        int cell = cell(layout);
        NativeImage image = new NativeImage(layout.width() * cell, layout.height() * cell, false);
        for (int i = 0; i < layout.cells().size(); i++) {
            Piece.Cell map = layout.cells().get(i);
            byte[] colors = map == null ? null : pictures.get(map.hash());
            int left = i % layout.width() * cell;
            int top = i / layout.width() * cell;
            for (int y = 0; y < cell; y++) {
                for (int x = 0; x < cell; x++) {
                    int color = BACKDROP;
                    if (map != null && colors != null && colors.length == MapColors.SIZE) {
                        // Drawn as it hangs: the same turn the walls' seams are read with
                        int at = MapEdges.source(x * MapEdges.SIDE / cell, y * MapEdges.SIDE / cell, map.rotation());
                        int index = Byte.toUnsignedInt(colors[at]);
                        color = index < MapColors.PALETTE_SIZE ? MapColor.getColorFromPackedId(index) : 0;
                    }
                    image.setPixel(left + x, top + y, color);
                }
            }
        }
        Identifier id = Identifier.fromNamespaceAndPath(PvcTradesClient.MOD_ID, "map_art/preview_" + made++);
        minecraft.getTextureManager().register(id, new DynamicTexture(() -> "PVC Trades map art preview", image));
        return new Made(id, image.getWidth(), image.getHeight());
    }
}
