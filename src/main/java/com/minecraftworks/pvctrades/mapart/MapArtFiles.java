package com.minecraftworks.pvctrades.mapart;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The files of one server's {@link MapArtCache} ({@code config/pvctrades/map-art/<server>/}): {@code index.json} and
 * {@code pictures/<hash>.bin}, the indices as raw deflate. Everything runs on the {@code io} executor, in order, so a
 * read after a write sees it; the caller's thread never waits for the disk.
 */
public final class MapArtFiles implements MapArtCache.Disk {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    private static final String INDEX = "index.json";
    private static final String PICTURES = "pictures";

    private final Path folder;
    private final Executor io;

    /**
     * @param folder this server's folder
     * @param io runs the reads and writes, in order
     */
    public MapArtFiles(Path folder, Executor io) {
        this.folder = folder;
        this.io = io;
    }

    /** A server's folder name: its address in lowercase, other characters than letters, digits, dot and dash as "_". */
    public static String folderName(String server) {
        String name = server.strip().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9.-]", "_");
        name = name.replaceAll("^\\.+", "");
        return name.isEmpty() ? "server" : name;
    }

    /** Reads the cache from its index on the io executor: an empty one when there is none or it can't be read. */
    public CompletableFuture<MapArtCache> open() {
        return open(MapArtCache.MAX_PICTURES);
    }

    CompletableFuture<MapArtCache> open(int maxPictures) {
        return CompletableFuture.supplyAsync(
                () -> {
                    MapArtCache cache = new MapArtCache(this, maxPictures);
                    JsonObject index = readIndex();
                    if (index != null) {
                        cache.load(index);
                    }
                    return cache;
                },
                io);
    }

    private @Nullable JsonObject readIndex() {
        Path index = folder.resolve(INDEX);
        if (!Files.exists(index)) {
            return null;
        }
        try {
            return JsonParser.parseString(Files.readString(index, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            LOG.warn("Could not read the map art index {}: starting afresh", index, e);
            return null;
        }
    }

    /** A picture's indices from its file, read on the io executor; {@code null} when it can't be read. */
    public CompletableFuture<byte @Nullable []> read(String hash) {
        return CompletableFuture.supplyAsync(
                () -> {
                    try {
                        return MapColors.inflate(Files.readAllBytes(file(hash)));
                    } catch (IOException | IllegalArgumentException e) {
                        LOG.debug("Map art picture {} not read: {}", hash, e.toString());
                        return null;
                    }
                },
                io);
    }

    @Override
    public void save(Supplier<String> index, Map<String, byte[]> pictures, BiConsumer<String, byte[]> written) {
        io.execute(() -> write(index, pictures, written));
    }

    private void write(Supplier<String> index, Map<String, byte[]> pictures, BiConsumer<String, byte[]> written) {
        try {
            Files.createDirectories(folder.resolve(PICTURES));
            for (Map.Entry<String, byte[]> picture : pictures.entrySet()) {
                Files.write(file(picture.getKey()), MapColors.deflate(picture.getValue()));
                written.accept(picture.getKey(), picture.getValue());
            }
            Path temporary = folder.resolve(INDEX + ".tmp");
            Files.writeString(temporary, index.get(), StandardCharsets.UTF_8);
            Files.move(temporary, folder.resolve(INDEX), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOG.warn("Could not save the map art pictures in {}", folder, e);
        }
    }

    @Override
    public void delete(List<String> hashes) {
        List<Path> files = hashes.stream().map(this::file).toList();
        io.execute(() -> files.forEach(MapArtFiles::delete));
    }

    private Path file(String hash) {
        return folder.resolve(PICTURES).resolve(hash + ".bin");
    }

    private static void delete(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            LOG.debug("Could not delete {}: {}", file, e.toString());
        }
    }
}
