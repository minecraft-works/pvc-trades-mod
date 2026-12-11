package com.minecraftworks.pvctrades.mapart;

import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * A map's picture: 128 × 128 map colour indices, row by row ({@code MapItemSavedData.colors}), each
 * {@code base colour × 4 + shade} (docs/map-art.md in the web repository). On the wire as raw deflate.
 */
public final class MapColors {
    /** Indices in a picture. */
    public static final int SIZE = 128 * 128;
    /** Indices below this are a colour of the game's palette (62 base colours × 4 shades in Minecraft 1.21). */
    public static final int PALETTE_SIZE = 248;
    /** Base colour 0, every shade: transparent. */
    private static final int TRANSPARENT_BELOW = 4;

    private static final int CHUNK = 8192;

    private MapColors() {}

    /** The picture's key: SHA-256 of its indices as unsigned bytes, lowercase hex. */
    public static String hash(byte[] colors) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(colors));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java has SHA-256", e);
        }
    }

    /** Whether the website takes it: 16,384 indices of the palette, not all transparent. */
    public static boolean isPicture(byte[] colors) {
        if (colors.length != SIZE) {
            return false;
        }
        boolean blank = true;
        for (byte color : colors) {
            int index = Byte.toUnsignedInt(color);
            if (index >= PALETTE_SIZE) {
                return false;
            }
            blank &= index < TRANSPARENT_BELOW;
        }
        return !blank;
    }

    /** Raw deflate (RFC 1951, no zlib header) of the indices, as the protocol sends them. */
    public static byte[] deflate(byte[] colors) {
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION, true);
        try {
            deflater.setInput(colors);
            deflater.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream(colors.length / 4);
            byte[] buffer = new byte[CHUNK];
            while (!deflater.finished()) {
                out.write(buffer, 0, deflater.deflate(buffer));
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    /**
     * The indices of a raw deflate stream.
     *
     * @throws IllegalArgumentException when it is no deflate stream or not exactly {@link #SIZE} bytes
     */
    public static byte[] inflate(byte[] deflated) {
        Inflater inflater = new Inflater(true);
        try {
            inflater.setInput(deflated);
            // One byte more than a picture: a longer stream is refused, not cut
            byte[] colors = new byte[SIZE + 1];
            int length = 0;
            while (!inflater.finished() && length < colors.length) {
                int read = inflater.inflate(colors, length, colors.length - length);
                if (read == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                    break;
                }
                length += read;
            }
            if (length != SIZE || !inflater.finished()) {
                throw new IllegalArgumentException("Not a map picture: " + length + " bytes");
            }
            byte[] picture = new byte[SIZE];
            System.arraycopy(colors, 0, picture, 0, SIZE);
            return picture;
        } catch (DataFormatException e) {
            throw new IllegalArgumentException("Not a deflate stream", e);
        } finally {
            inflater.end();
        }
    }
}
