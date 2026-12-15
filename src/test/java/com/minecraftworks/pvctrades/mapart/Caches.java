package com.minecraftworks.pvctrades.mapart;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;

/** Caches on disk for tests: everything on the test's thread, at once. */
final class Caches {
    private Caches() {}

    /** The cache in a folder, as the game opens it. */
    static MapArtCache open(Path folder) {
        return new MapArtFiles(folder, Runnable::run).open().join();
    }

    /** The cache in a folder, keeping at most so many pictures. */
    static MapArtCache open(Path folder, int maxPictures) {
        return new MapArtFiles(folder, Runnable::run).open(maxPictures).join();
    }

    /** The pictures' colours of a cache in a folder, read at once. */
    static MapArtColors colors(MapArtCache cache, Path folder) {
        return new MapArtColors(cache::unsaved, new MapArtFiles(folder, Runnable::run)::read, Runnable::run);
    }

    /** A picture's colours from memory or its file, {@code null} when it can't be read. */
    static byte @Nullable [] read(MapArtCache cache, Path folder, String hash) {
        AtomicReference<byte @Nullable []> found = new AtomicReference<>();
        colors(cache, folder).get(hash, found::set);
        return found.get();
    }
}
