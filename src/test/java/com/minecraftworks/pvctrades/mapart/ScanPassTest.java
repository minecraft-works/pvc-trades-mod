package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class ScanPassTest {
    private static List<Integer> things(int count) {
        return new ArrayList<>(IntStream.rangeClosed(1, count).boxed().toList());
    }

    @Test
    void aPassStartsEveryFewTicksAndTakesAFewThingsATick() {
        ScanPass<Integer> pass = new ScanPass<>(3, 2);

        assertFalse(pass.tick());
        assertFalse(pass.tick());
        assertTrue(pass.tick());
        pass.start(things(5));

        assertEquals(List.of(1, 2), pass.take());
        assertFalse(pass.finished());
        assertFalse(pass.tick());
        assertEquals(List.of(3, 4), pass.take());
        assertFalse(pass.tick());
        assertEquals(List.of(5), pass.take());
        assertTrue(pass.finished());
        assertFalse(pass.finished());
        assertFalse(pass.isRunning());
        assertEquals(List.of(), pass.take());
        // Three ticks since it started: the next is due at once
        assertTrue(pass.tick());
    }

    @Test
    void aShortPassWaitsForItsTimeAndAnEmptyOneEndsAtOnce() {
        ScanPass<Integer> pass = new ScanPass<>(3, 10);
        pass.start(things(0));
        assertTrue(pass.isRunning());
        assertEquals(List.of(), pass.take());
        assertTrue(pass.finished());

        assertFalse(pass.tick());
        assertFalse(pass.tick());
        assertTrue(pass.tick());
    }

    @Test
    void aCancelledPassTakesNothingMore() {
        ScanPass<Integer> pass = new ScanPass<>(1, 1);
        pass.start(things(3));
        assertEquals(List.of(1), pass.take());

        pass.cancel();

        assertFalse(pass.isRunning());
        assertEquals(List.of(), pass.take());
        assertFalse(pass.finished());
        assertTrue(pass.tick());
    }
}
