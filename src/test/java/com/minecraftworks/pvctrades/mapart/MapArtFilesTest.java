package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MapArtFilesTest {
    @TempDir
    Path folder;

    private final Deque<Runnable> io = new ArrayDeque<>();

    private static byte[] picture(int color) {
        byte[] picture = new byte[MapColors.SIZE];
        Arrays.fill(picture, (byte) color);
        return picture;
    }

    private void runIo() {
        while (!io.isEmpty()) {
            io.poll().run();
        }
    }

    @Test
    void opensAndWritesOnlyOnItsExecutor() throws Exception {
        MapArtFiles files = new MapArtFiles(folder, io::add);

        CompletableFuture<MapArtCache> opening = files.open();
        assertFalse(opening.isDone());
        runIo();
        assertTrue(opening.join().pictures().isEmpty());

        List<String> written = new ArrayList<>();
        AtomicBoolean made = new AtomicBoolean();
        files.save(
                () -> {
                    made.set(true);
                    return "{\"v\":1}";
                },
                Map.of("a", picture(5)),
                (hash, colors) -> written.add(hash));
        assertFalse(Files.exists(folder.resolve("index.json")));
        assertFalse(made.get(), "the index's text is made on the io thread");
        runIo();
        assertEquals(List.of("a"), written);
        assertEquals("{\"v\":1}", Files.readString(folder.resolve("index.json")));

        CompletableFuture<byte[]> read = files.read("a");
        assertFalse(read.isDone());
        runIo();
        assertArrayEquals(picture(5), read.join());

        files.delete(List.of("a"));
        runIo();
        CompletableFuture<byte[]> gone = files.read("a");
        runIo();
        assertNull(gone.join());
    }

    @Test
    void aFolderThatCannotBeWrittenKeepsThePicturesInMemory() throws Exception {
        Path blocked = folder.resolve("blocked");
        Files.writeString(blocked, "a file where the folder should be");
        MapArtFiles files = new MapArtFiles(blocked, Runnable::run);
        List<String> written = new ArrayList<>();

        files.save(() -> "{}", Map.of("a", picture(5)), (hash, colors) -> written.add(hash));
        files.delete(List.of("a"));

        assertTrue(written.isEmpty());
    }
}
