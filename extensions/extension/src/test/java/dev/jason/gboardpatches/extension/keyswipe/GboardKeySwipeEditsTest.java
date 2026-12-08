package dev.jason.gboardpatches.extension.keyswipe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class GboardKeySwipeEditsTest {
    @Test
    public void deletionIsRememberedWhenTheFieldChangedEvenIfTheConnectionReportedFailure() {
        assertEquals("hello", GboardKeySwipeEdits.undoableDeletion("hello", ""));
        assertEquals("world", GboardKeySwipeEdits.undoableDeletion("hello world", "hello "));
        assertEquals("", GboardKeySwipeEdits.undoableDeletion("hello", "hello"));
    }

    @Test
    public void unreadableFieldAfterADeleteStillRemembersTheDownSnapshot() {
        assertEquals("hello", GboardKeySwipeEdits.undoableDeletion("hello", null));
        assertEquals("", GboardKeySwipeEdits.undoableDeletion(null, null));
        assertEquals("", GboardKeySwipeEdits.undoableDeletion("", ""));
    }

    @Test
    public void clearedSelectionIsRememberedWithoutATrueReturn() {
        assertEquals("hello", GboardKeySwipeEdits.undoableSelection("hello", null));
        assertEquals("hello", GboardKeySwipeEdits.undoableSelection("hello", ""));
        assertEquals("", GboardKeySwipeEdits.undoableSelection("hello", "hello"));
        assertEquals("", GboardKeySwipeEdits.undoableSelection("", null));
    }

    @Test
    public void undoCountsAsLandedWhenTheTextIsVisibleEvenIfCommitReportedFalse() {
        assertTrue(GboardKeySwipeEdits.undoLanded("hello", "hello", false));
        assertFalse(GboardKeySwipeEdits.undoLanded("hello", "", false));
        assertTrue(GboardKeySwipeEdits.undoLanded("hello", null, true));
        assertFalse(GboardKeySwipeEdits.undoLanded("hello", null, false));
    }

    @Test
    public void textThatDisappearsAfterASuccessfulCommitNeedsAnotherApply() {
        assertFalse(GboardKeySwipeEdits.needsReapply("hello", "hello"));
        assertFalse(GboardKeySwipeEdits.needsReapply("hello", "say hello"));
        assertTrue(GboardKeySwipeEdits.needsReapply("hello", ""));
        assertTrue(GboardKeySwipeEdits.needsReapply("hello", null));
        assertFalse(GboardKeySwipeEdits.needsReapply("", ""));
    }

    @Test
    public void cursorCacheDoesNotHideAnEmptyEditor() {
        assertTrue(GboardKeySwipeEdits.needsEditorCommit("hello", ""));
        assertTrue(GboardKeySwipeEdits.needsEditorCommit("hello", null));
        assertFalse(GboardKeySwipeEdits.needsEditorCommit("hello", "hello"));
        assertFalse(GboardKeySwipeEdits.needsEditorCommit("hello", "say hello"));
        assertFalse(GboardKeySwipeEdits.needsEditorCommit("", ""));
    }

    @Test
    public void emptyExtractAfterTheResetWindowSchedulesAnotherUndo() {
        assertTrue(GboardKeySwipeEdits.scheduleAnotherUndo(1, "hello", ""));
        assertTrue(GboardKeySwipeEdits.scheduleAnotherUndo(1, "hello", null));
        assertFalse(GboardKeySwipeEdits.scheduleAnotherUndo(1, "hello", "hello"));
        assertFalse(GboardKeySwipeEdits.scheduleAnotherUndo(
                GboardKeySwipeEdits.UNDO_MAX_ATTEMPTS, "hello", ""));
        assertTrue(GboardKeySwipeEdits.UNDO_VERIFY_DELAY_MS >= 50);
    }
}
