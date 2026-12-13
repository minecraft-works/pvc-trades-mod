package com.minecraftworks.pvctrades.visit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ServerVisitTest {
    private final Object first = new Object();
    private final Object second = new Object();
    private int left;
    private final ServerVisit visit = new ServerVisit(() -> left++);

    @Test
    void leavesWhenATickFindsNoConnection() {
        visit.joined(first);
        visit.ticked(first);
        assertEquals(0, left);
        assertTrue(visit.isJoined());
        // The disconnect event's task was dropped: the tick sees the game without a connection
        visit.ticked(null);
        assertEquals(1, left);
        assertFalse(visit.isJoined());
        visit.ticked(null);
        assertEquals(1, left);
    }

    @Test
    void leavesWhenATickFindsAnotherConnection() {
        visit.joined(first);
        visit.ticked(second);
        assertEquals(1, left);
        visit.joined(second);
        assertEquals(1, left);
    }

    @Test
    void leavesTheEarlierConnectionWhenJoiningAnother() {
        visit.joined(first);
        visit.joined(second);
        assertEquals(1, left);
        visit.joined(second);
        visit.ticked(second);
        assertEquals(1, left);
    }

    @Test
    void leavesOnceForTheDisconnectEventAndTheTick() {
        visit.joined(first);
        visit.disconnected(first);
        assertEquals(1, left);
        visit.disconnected(first);
        visit.ticked(null);
        assertEquals(1, left);
    }

    @Test
    void ignoresTheDisconnectOfAConnectionNotJoined() {
        visit.disconnected(first);
        visit.joined(second);
        visit.disconnected(first);
        assertEquals(0, left);
    }

    @Test
    void doesNothingBeforeAJoin() {
        visit.ticked(null);
        visit.ticked(first);
        assertEquals(0, left);
    }
}
