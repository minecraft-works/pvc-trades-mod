package com.minecraftworks.pvctrades.mapart;

/**
 * A {@link MapArtCache}'s changes: what the list shows ({@link #revision}), what may change what is sent or settled
 * ({@link #sendRevision}), and since when something is to be saved. Used on one thread.
 */
final class CacheChanges {
    private long revision;
    private long sendRevision;
    private boolean dirty;
    private long changedAt;

    /** A picture, link or larger picture changed. */
    void changed(long now) {
        sendRevision++;
        sighted(now);
    }

    /** A sighting changed a picture (its name, place, last sighting, map ids): shown, but nothing to send or settle. */
    void sighted(long now) {
        revision++;
        unsaved(now);
    }

    /** Only something to save changed: a frame (the frames count their own changes, {@link FrameMemory#revision}). */
    void unsaved(long now) {
        if (!dirty) {
            changedAt = now;
        }
        dirty = true;
    }

    /** Whether something has been waiting to be saved for {@code delay} ms. */
    boolean isSaveDue(long now, long delay) {
        return dirty && now - changedAt >= delay;
    }

    /** Whether something was to be saved; from now on nothing is. */
    boolean takeUnsaved() {
        boolean was = dirty;
        dirty = false;
        return was;
    }

    long revision() {
        return revision;
    }

    long sendRevision() {
        return sendRevision;
    }
}
