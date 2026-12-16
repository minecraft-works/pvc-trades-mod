package com.minecraftworks.pvctrades.visit;

import org.jspecify.annotations.Nullable;

/**
 * Which play connection the mod joined, so that leaving it is told exactly once. The connection's disconnect event
 * alone is not enough: it may come on the network thread, and a task it hands to the client thread is dropped when the
 * game empties its queue as it disconnects. So every client tick also compares the connection the game has now with
 * the one joined: none, or another one (a new world or server), means the joined one was left. Used on the client
 * thread.
 */
public final class ServerVisit {
    private final Runnable leave;
    private @Nullable Object joined;

    /** @param leave lets go of everything of the connection left (sync connection, route, map art) */
    public ServerVisit(Runnable leave) {
        this.leave = leave;
    }

    /**
     * The player joined through a connection. An earlier one whose leaving was not seen yet is left first.
     *
     * @param connection the play connection (a game's connection equals only itself)
     */
    public void joined(Object connection) {
        leaveUnless(connection);
        joined = connection;
    }

    /** The disconnect event of a connection: leaves it when it is the one joined. */
    public void disconnected(Object connection) {
        if (joined != null && joined.equals(connection)) {
            leave();
        }
    }

    /**
     * A client tick: leaves the connection joined when the game no longer has it.
     *
     * @param connection the game's play connection now, {@code null} when it has none
     */
    public void ticked(@Nullable Object connection) {
        leaveUnless(connection);
    }

    /** Whether a connection is joined and its leaving not seen yet. */
    public boolean isJoined() {
        return joined != null;
    }

    private void leaveUnless(@Nullable Object connection) {
        if (joined != null && !joined.equals(connection)) {
            leave();
        }
    }

    private void leave() {
        joined = null;
        leave.run();
    }
}
