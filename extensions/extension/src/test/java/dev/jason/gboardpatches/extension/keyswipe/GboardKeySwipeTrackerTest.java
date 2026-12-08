package dev.jason.gboardpatches.extension.keyswipe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class GboardKeySwipeTrackerTest {
    private static final float SLOP = 36f;
    private static final float STEP = 28f;
    private static final float MAX_DX = 48f;

    @Test
    public void backspaceSwipeLeftDeletesMoreAsTheFingerTravels() {
        GboardKeySwipeTracker tracker = new GboardKeySwipeTracker();
        assertTrue(tracker.down(deleteKey(), true, false, false).tracking);
        assertFalse(tracker.move(-10f, 0f, SLOP, SLOP, STEP, MAX_DX).consume);
        GboardKeySwipeTracker.Result armed = tracker.move(-SLOP, 2f, SLOP, SLOP, STEP, MAX_DX);
        assertTrue(armed.consume);
        assertTrue(armed.cancelKey);
        GboardKeySwipeTracker.Result further =
                tracker.move(-SLOP - STEP * 2f, 0f, SLOP, SLOP, STEP, MAX_DX);
        assertTrue(further.consume);
        assertFalse(further.cancelKey);
        GboardKeySwipeTracker.Result up = tracker.up();
        assertEquals(GboardKeySwipeTracker.Effect.DELETE, up.effect);
        assertEquals(3, up.deleteUnits);
        assertTrue(up.consume);
    }

    @Test
    public void backspaceSwipeRightAsksForUndoAndAVerticalMoveDoesNot() {
        GboardKeySwipeTracker right = new GboardKeySwipeTracker();
        right.down(deleteKey(), true, false, false);
        right.move(SLOP + 4f, 1f, SLOP, SLOP, STEP, MAX_DX);
        assertEquals(GboardKeySwipeTracker.Effect.UNDO, right.up().effect);

        GboardKeySwipeTracker vertical = new GboardKeySwipeTracker();
        vertical.down(deleteKey(), true, false, false);
        assertFalse(vertical.move(2f, SLOP + 8f, SLOP, SLOP, STEP, MAX_DX).consume);
        assertEquals(GboardKeySwipeTracker.Effect.NONE, vertical.up().effect);
        assertFalse(vertical.up().consume);
    }

    @Test
    public void letterFlickInsertsTheMappedCharacterUnlessSlideUpAlreadyExists() {
        GboardKeySwipeTracker tracker = new GboardKeySwipeTracker();
        assertTrue(tracker.down(letter("q", false), false, true, false).tracking);
        assertFalse(tracker.move(-4f, -10f, SLOP, SLOP, STEP, MAX_DX).consume);
        assertTrue(tracker.move(0f, -SLOP - 2f, SLOP, SLOP, STEP, MAX_DX).cancelKey);
        GboardKeySwipeTracker.Result up = tracker.up();
        assertEquals(GboardKeySwipeTracker.Effect.INSERT, up.effect);
        assertEquals("1", up.insertText);

        GboardKeySwipeTracker occupied = new GboardKeySwipeTracker();
        assertFalse(occupied.down(letter("q", true), false, true, true).tracking);

        GboardKeySwipeTracker glide = new GboardKeySwipeTracker();
        glide.down(letter("a", false), false, true, true);
        assertFalse(glide.move(MAX_DX + 8f, -4f, SLOP, SLOP, STEP, MAX_DX).consume);
        assertFalse(glide.up().consume);
    }

    @Test
    public void disabledGesturesAndSymbolModeAreIndependent() {
        GboardKeySwipeTracker backspace = new GboardKeySwipeTracker();
        assertFalse(backspace.down(deleteKey(), false, true, true).tracking);
        GboardKeySwipeTracker digitsOnly = new GboardKeySwipeTracker();
        assertFalse(digitsOnly.down(letter("a", false), true, true, false).tracking);
        GboardKeySwipeTracker withSymbols = new GboardKeySwipeTracker();
        assertTrue(withSymbols.down(letter("a", false), false, true, true).tracking);
    }

    @Test
    public void backspaceLearnedFromTheInputEventStillUndoesTheSameFinger() {
        GboardKeySwipeTracker tracker = new GboardKeySwipeTracker();
        GboardKeySwipePolicy.KeyInfo unknown = new GboardKeySwipePolicy.KeyInfo(
                GboardKeySwipePolicy.Kind.NONE, null, false, -10045);
        assertFalse(tracker.down(unknown, true, true, true).tracking);
        tracker.promoteToBackspace();
        assertTrue(tracker.isTrackingBackspace());
        assertTrue(tracker.move(20f, 1f, SLOP, 16f, STEP, MAX_DX).consume);
        assertEquals(GboardKeySwipeTracker.Effect.UNDO, tracker.up().effect);
    }

    @Test
    public void backspaceEventDoesNotStealALetterFlick() {
        GboardKeySwipeTracker tracker = new GboardKeySwipeTracker();
        assertTrue(tracker.down(letter("q", false), true, true, false).tracking);
        tracker.promoteToBackspace();
        assertFalse(tracker.isTrackingBackspace());
        tracker.move(0f, -SLOP - 2f, SLOP, 16f, STEP, MAX_DX);
        assertEquals(GboardKeySwipeTracker.Effect.INSERT, tracker.up().effect);
    }

    @Test
    public void shortRightSwipeUndoesWhenTheDeleteKeyIsAgainstTheEdge() {
        float deleteSlop = 36f;
        float undoSlop = 12f;
        GboardKeySwipeTracker blockedByOldSlop = new GboardKeySwipeTracker();
        blockedByOldSlop.down(deleteKey(), true, false, false);
        assertFalse(blockedByOldSlop.move(20f, 1f, deleteSlop, deleteSlop, STEP, MAX_DX).consume);
        assertEquals(GboardKeySwipeTracker.Effect.NONE, blockedByOldSlop.up().effect);

        GboardKeySwipeTracker edge = new GboardKeySwipeTracker();
        edge.down(deleteKey(), true, false, false);
        assertFalse(edge.move(undoSlop - 1f, 0f, deleteSlop, undoSlop, STEP, MAX_DX).consume);
        assertTrue(edge.move(undoSlop, 1f, deleteSlop, undoSlop, STEP, MAX_DX).cancelKey);
        assertEquals(GboardKeySwipeTracker.Effect.UNDO, edge.up().effect);
    }

    @Test
    public void cancelAfterAnArmedRightSwipeStillUndoes() {
        GboardKeySwipeTracker tracker = new GboardKeySwipeTracker();
        tracker.down(deleteKey(), true, false, false);
        tracker.move(12f, 0f, SLOP, 12f, STEP, MAX_DX);
        assertEquals(GboardKeySwipeTracker.Effect.UNDO, tracker.cancel().effect);
        assertEquals(GboardKeySwipeTracker.Effect.NONE, tracker.cancel().effect);
    }

    private static GboardKeySwipePolicy.KeyInfo deleteKey() {
        return new GboardKeySwipePolicy.KeyInfo(GboardKeySwipePolicy.Kind.DELETE, null, false);
    }

    private static GboardKeySwipePolicy.KeyInfo letter(String letter, boolean slideUp) {
        return new GboardKeySwipePolicy.KeyInfo(
                GboardKeySwipePolicy.Kind.LETTER, letter, slideUp);
    }
}
