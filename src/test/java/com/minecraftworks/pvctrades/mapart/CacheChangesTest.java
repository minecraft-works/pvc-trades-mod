package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CacheChangesTest {
    private final CacheChanges changes = new CacheChanges();

    @Test
    void aChangeCountsForTheListAndForSending() {
        changes.changed(1_000);

        assertEquals(1, changes.revision());
        assertEquals(1, changes.sendRevision());
    }

    @Test
    void aSightingCountsForTheListOnly() {
        changes.sighted(1_000);

        assertEquals(1, changes.revision());
        assertEquals(0, changes.sendRevision());
        assertTrue(changes.isSaveDue(1_000, 0));
    }

    @Test
    void aFrameIsOnlySomethingToSave() {
        changes.unsaved(1_000);

        assertEquals(0, changes.revision());
        assertEquals(0, changes.sendRevision());
        assertTrue(changes.isSaveDue(1_000, 0));
    }

    @Test
    void aSaveIsDueTheDelayAfterTheFirstUnsavedChange() {
        assertFalse(changes.isSaveDue(10_000, 0), "nothing changed");

        changes.unsaved(1_000);
        changes.changed(5_000);

        assertFalse(changes.isSaveDue(1_999, 1_000));
        assertTrue(changes.isSaveDue(2_000, 1_000), "counted from the first change, not the last");
    }

    @Test
    void takingTheUnsavedChangesLeavesNothingToSave() {
        changes.changed(1_000);

        assertTrue(changes.takeUnsaved());
        assertFalse(changes.takeUnsaved());
        assertFalse(changes.isSaveDue(100_000, 0));

        changes.unsaved(50_000);
        assertFalse(changes.isSaveDue(50_999, 1_000), "a new change starts a new wait");
        assertTrue(changes.isSaveDue(51_000, 1_000));
    }
}
