package dev.jason.gboardpatches.extension.keyswipe;

/**
 * Decides what a backspace swipe should remember, without trusting the boolean
 * an {@code InputConnection} returns. Several editors remove the text and still
 * report false.
 */
public final class GboardKeySwipeEdits {
    /**
     * 18.5.4 calls {@code LatinIme.resetInputContext} about 7–27ms after an undo
     * commit and clears the editor. The follow-up read has to wait that out.
     * An immediate {@code getExtractedText} still returns the committed length.
     */
    public static final int UNDO_VERIFY_DELAY_MS = 80;
    /** Commits to try before putting the word back on the undo stack. */
    public static final int UNDO_MAX_ATTEMPTS = 4;

    private GboardKeySwipeEdits() {
    }

    /**
     * Text to put back after a delete gesture. {@code atDown} is the text before
     * the cursor when the finger went down. {@code afterGesture} is that text
     * after the delete was attempted; null means the follow-up read failed.
     */
    public static String undoableDeletion(String atDown, String afterGesture) {
        if (atDown == null || atDown.isEmpty()) {
            return "";
        }
        if (afterGesture == null) {
            return atDown;
        }
        if (atDown.equals(afterGesture)) {
            return "";
        }
        if (atDown.startsWith(afterGesture)) {
            return atDown.substring(afterGesture.length());
        }
        return "";
    }

    /**
     * Selected text to put back when the gesture cleared a selection.
     * A null or empty follow-up selection counts as cleared.
     */
    public static String undoableSelection(String selectedAtDown, String selectedAfter) {
        if (selectedAtDown == null || selectedAtDown.isEmpty()) {
            return "";
        }
        if (selectedAfter == null || selectedAfter.isEmpty()) {
            return selectedAtDown;
        }
        if (selectedAfter.equals(selectedAtDown)) {
            return "";
        }
        return selectedAtDown;
    }

    /**
     * Whether undo text is now before the cursor. A false {@code reported}
     * result is ignored when the field can be read.
     */
    public static boolean undoLanded(String text, String beforeCursor, boolean reported) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        if (beforeCursor != null) {
            return beforeCursor.endsWith(text);
        }
        return reported;
    }

    /**
     * True when a follow-up read no longer shows {@code text} before the cursor.
     * A null read counts as missing so the caller tries again.
     */
    public static boolean needsReapply(String text, String beforeCursor) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        return beforeCursor == null || !beforeCursor.endsWith(text);
    }

    /**
     * Whether the visible editor still needs the undo text. {@code extracted} is
     * the editor's own text from {@code getExtractedText}. A null extract is not
     * proof the text is showing, and {@code getTextBeforeCursor} is not consulted:
     * that buffer stayed at the committed length after the view was cleared.
     */
    public static boolean needsEditorCommit(String text, String extracted) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        if (extracted == null) {
            return true;
        }
        return !extracted.contains(text);
    }

    /**
     * Whether to commit the undo word again. {@code completedAttempts} is how
     * many commits already ran. {@code extractedAfterDelay} is the editor text
     * after {@link #UNDO_VERIFY_DELAY_MS}, not the read taken inside commit.
     */
    public static boolean scheduleAnotherUndo(int completedAttempts, String text,
            String extractedAfterDelay) {
        if (completedAttempts >= UNDO_MAX_ATTEMPTS) {
            return false;
        }
        return needsEditorCommit(text, extractedAfterDelay);
    }
}
