package dev.jason.gboardpatches.extension.keyswipe;

import android.content.Context;
import android.content.ContextWrapper;
import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;

import java.lang.reflect.Array;
import java.util.ArrayDeque;

import dev.jason.gboardpatches.extension.shiftdelete.GboardShiftDeleteEventBinding;

/**
 * Keyboard-holder touch entry for backspace swipes and letter flicks. The method
 * never throws: a metadata mismatch leaves the event with Gboard.
 */
public final class GboardKeySwipeRuntime {
    private static final String TAG = "GboardPatches";
    private static final int UNDO_LIMIT = 20;
    private static final int LOOKBEHIND = 512;

    private static final GestureSession SESSION = new GestureSession();
    /**
     * Re-entry guard. Releasing a key calls back into this hook with
     * {@code ACTION_CANCEL}; that cancel must reach KeyboardViewHolder.
     */
    private static final ThreadLocal<Boolean> RELEASING =
            ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static volatile GboardKeySwipeKeyProbe probe;
    private static volatile ClassLoader probeLoader;
    private static volatile GboardShiftDeleteEventBinding inputBinding;
    private static volatile boolean loggedFailure;

    private GboardKeySwipeRuntime() {
    }

    public static boolean onTouch(View view, MotionEvent event) {
        if (view == null || event == null) {
            return false;
        }
        if (Boolean.TRUE.equals(RELEASING.get())) {
            return false;
        }
        try {
            return SESSION.onTouch(view, event);
        } catch (Throwable failure) {
            if (!loggedFailure) {
                loggedFailure = true;
                Log.w(TAG, "Key swipe gesture skipped", failure);
            }
            SESSION.abandon();
            return false;
        }
    }

    /**
     * Input-pipeline hook. Backspace is key code 67 there even when the soft-key
     * metadata press code is not 67, which is what shift-delete already consumes.
     */
    public static void noteInput(Object event) {
        if (event == null) {
            return;
        }
        try {
            SESSION.noteInput(event);
        } catch (Throwable failure) {
            debug("noteInput failed " + failure.getClass().getSimpleName());
        }
    }

    /** Visible for tests that need a fresh undo stack. */
    static void resetForTests() {
        SESSION.clear();
        probe = null;
        probeLoader = null;
        inputBinding = null;
    }

    private static void debug(String message) {
        Log.i(TAG, "keyswipe " + message);
    }

    private static final class GestureSession {
        private final GboardKeySwipeTracker tracker = new GboardKeySwipeTracker();
        private final ArrayDeque<String> undo = new ArrayDeque<>();
        private View host;
        private View key;
        private boolean fingerDown;
        private boolean released;
        private int undoGeneration;
        private float downX;
        private float downY;
        private String textAtDown;
        private String selectedAtDown;
        private boolean loggedForeignInput;
        private boolean backspaceEnabled;
        private boolean flickEnabled;
        private boolean symbols;

        boolean onTouch(View view, MotionEvent event) throws ReflectiveOperationException {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    return down(view, event);
                case MotionEvent.ACTION_MOVE:
                    return move(view, event);
                case MotionEvent.ACTION_UP:
                    return up(view);
                case MotionEvent.ACTION_CANCEL:
                    return finishCancelled(view);
                case MotionEvent.ACTION_POINTER_DOWN:
                    abandon();
                    return false;
                default:
                    return false;
            }
        }

        void abandon() {
            tracker.abandon();
            fingerDown = false;
            released = false;
            key = null;
            textAtDown = null;
            selectedAtDown = null;
        }

        void noteInput(Object event) throws ReflectiveOperationException {
            if (!fingerDown || !backspaceEnabled) {
                return;
            }
            GboardShiftDeleteEventBinding binding = inputBinding(event);
            Object type = binding.action.get(event);
            String action = type instanceof Enum<?> kind ? kind.name() : null;
            int code = firstCode(binding, event);
            boolean backspace = GboardKeySwipePolicy.isBackspaceEvent(action, code);
            if (!backspace && loggedForeignInput) {
                return;
            }
            if (!backspace) {
                loggedForeignInput = true;
            }
            debug("noteInput action=" + action + " code=" + code + " backspace=" + backspace);
            if (!backspace) {
                return;
            }
            boolean adopted = !tracker.isTrackingBackspace();
            tracker.promoteToBackspace();
            if (textAtDown == null && host != null) {
                captureEditor(host);
            }
            debug("adopted=" + adopted + " tracking=" + tracker.isTrackingBackspace()
                    + " snap=" + snap() + " undoSize=" + undo.size());
        }

        void clear() {
            abandon();
            undo.clear();
        }

        private boolean down(View view, MotionEvent event) throws ReflectiveOperationException {
            host = view;
            key = null;
            fingerDown = false;
            released = false;
            undoGeneration++;
            Context context = view.getContext();
            backspaceEnabled = GboardKeySwipeSettings.readBackspaceEnabled(context);
            flickEnabled = GboardKeySwipeSettings.readFlickEnabled(context);
            symbols = GboardKeySwipeSettings.readFlickSymbols(context);
            if (!backspaceEnabled && !flickEnabled) {
                abandon();
                return false;
            }
            GboardKeySwipeKeyProbe resolved = probe(view);
            if (resolved == null) {
                abandon();
                return false;
            }
            View hit = resolved.hitKey(view, event.getX(), event.getY());
            GboardKeySwipePolicy.KeyInfo info = resolved.describe(hit);
            GboardKeySwipeTracker.Result result = tracker.down(
                    info, backspaceEnabled, flickEnabled, symbols);
            fingerDown = true;
            loggedForeignInput = false;
            key = hit;
            downX = event.getX();
            downY = event.getY();
            if (info.kind == GboardKeySwipePolicy.Kind.DELETE
                    || (!result.tracking && backspaceEnabled)) {
                captureEditor(view);
            } else {
                textAtDown = null;
                selectedAtDown = null;
            }
            debug("down kind=" + info.kind + " code=" + info.pressCode
                    + " letter=" + info.letter + " tracking=" + result.tracking
                    + " x=" + (int) downX + " snap=" + snap());
            return false;
        }

        private boolean move(View view, MotionEvent event) {
            if (!fingerDown) {
                return false;
            }
            float density = density(view);
            GboardKeySwipeTracker.Result result = tracker.move(
                    event.getX() - downX,
                    event.getY() - downY,
                    GboardKeySwipePolicy.ARM_SLOP_DP * density,
                    GboardKeySwipePolicy.undoArmDistance(view.getWidth(), downX, density),
                    GboardKeySwipePolicy.DELETE_STEP_DP * density,
                    GboardKeySwipePolicy.FLICK_MAX_DX_DP * density);
            if (result.cancelKey) {
                releaseHolder(view, event);
                debug("arm dx=" + (int) (event.getX() - downX)
                        + " dy=" + (int) (event.getY() - downY)
                        + " deleteSlop=" + (int) (GboardKeySwipePolicy.ARM_SLOP_DP * density)
                        + " undoSlop=" + (int) GboardKeySwipePolicy.undoArmDistance(
                                view.getWidth(), downX, density)
                        + " undoSize=" + undo.size());
            }
            return result.consume;
        }

        private boolean up(View view) {
            fingerDown = false;
            return finish(view, tracker.up());
        }

        private boolean finishCancelled(View view) {
            fingerDown = false;
            return finish(view, tracker.cancel());
        }

        private boolean finish(View view, GboardKeySwipeTracker.Result result) {
            View target = key;
            key = null;
            debug("finish effect=" + result.effect + " units=" + result.deleteUnits
                    + " undoSize=" + undo.size() + " snap=" + snap()
                    + " consume=" + result.consume);
            if (!result.consume) {
                return false;
            }
            releaseHolder(view, null);
            apply(view, target, result);
            return true;
        }

        /**
         * KeyboardViewHolder already received the key-down, because the gesture
         * returns false until it arms. Eating the rest of the stream leaves
         * Backspace logically held, and the hold deletes whatever undo inserts.
         * A letter flick does not, which is why that commit stays on screen.
         * Forward a cancel into the holder so its pointer tracker releases the key
         * before any undo commit.
         */
        private void releaseHolder(View holder, MotionEvent source) {
            if (released || holder == null) {
                return;
            }
            released = true;
            long now = SystemClock.uptimeMillis();
            MotionEvent cancel = source != null
                    ? MotionEvent.obtain(source)
                    : MotionEvent.obtain(
                            now, now, MotionEvent.ACTION_CANCEL, downX, downY, 0);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            RELEASING.set(Boolean.TRUE);
            try {
                holder.dispatchTouchEvent(cancel);
                debug("release holder");
            } catch (Throwable failure) {
                debug("release failed " + failure.getClass().getSimpleName());
            } finally {
                RELEASING.remove();
                cancel.recycle();
            }
        }

        private void apply(View view, View target, GboardKeySwipeTracker.Result result) {
            if (result.effect == GboardKeySwipeTracker.Effect.UNDO) {
                undo();
                return;
            }
            InputMethodService service = findService(target != null ? target : view);
            if (service == null) {
                return;
            }
            InputConnection connection = service.getCurrentInputConnection();
            if (connection == null) {
                return;
            }
            switch (result.effect) {
                case DELETE -> delete(connection, result.deleteUnits);
                case INSERT -> {
                    if (result.insertText != null && !result.insertText.isEmpty()) {
                        connection.commitText(result.insertText, 1);
                    }
                }
                case NONE -> {
                }
            }
        }

        private void delete(InputConnection connection, int units) {
            String selectedSnapshot = selectedAtDown;
            String textSnapshot = textAtDown;
            String beforeAttempt = null;
            CharSequence selectedNow = connection.getSelectedText(0);
            if (selectedNow != null && selectedNow.length() > 0) {
                connection.commitText("", 1);
            } else if (units > 0) {
                CharSequence before = connection.getTextBeforeCursor(LOOKBEHIND, 0);
                beforeAttempt = before == null ? null : before.toString();
                String requested = GboardKeySwipePolicy.previousUnits(
                        beforeAttempt == null ? "" : beforeAttempt, units);
                if (!requested.isEmpty()) {
                    connection.beginBatchEdit();
                    try {
                        connection.deleteSurroundingText(requested.length(), 0);
                    } finally {
                        connection.endBatchEdit();
                    }
                }
            }
            if (selectedSnapshot != null && !selectedSnapshot.isEmpty()) {
                CharSequence selectedAfter = connection.getSelectedText(0);
                String restored = GboardKeySwipeEdits.undoableSelection(
                        selectedSnapshot,
                        selectedAfter == null ? null : selectedAfter.toString());
                if (!restored.isEmpty()) {
                    pushUndo(restored);
                    return;
                }
            } else if (selectedNow != null && selectedNow.length() > 0) {
                CharSequence selectedAfter = connection.getSelectedText(0);
                String restored = GboardKeySwipeEdits.undoableSelection(
                        selectedNow.toString(),
                        selectedAfter == null ? null : selectedAfter.toString());
                if (!restored.isEmpty()) {
                    pushUndo(restored);
                    return;
                }
            }
            CharSequence after = connection.getTextBeforeCursor(LOOKBEHIND, 0);
            String baseline = textSnapshot != null ? textSnapshot : beforeAttempt;
            String remembered = GboardKeySwipeEdits.undoableDeletion(
                    baseline, after == null ? null : after.toString());
            pushUndo(remembered);
        }

        private void undo() {
            String text = undo.pollLast();
            if (text == null || text.isEmpty()) {
                return;
            }
            View target = host;
            if (target == null) {
                undo.addLast(text);
                debug("undo schedule len=" + text.length() + " host=false");
                return;
            }
            int generation = undoGeneration;
            debug("undo schedule len=" + text.length() + " generation=" + generation);
            target.post(() -> verifyUndo(text, generation, 0));
        }

        /**
         * Commits only when a delayed editor read is still missing the word.
         * The read taken inside {@code commitText} reports the word before
         * {@code resetInputContext} clears it, so it is not used here.
         */
        private void verifyUndo(String text, int generation, int completedAttempts) {
            if (generation != undoGeneration) {
                debug("undo stale generation=" + generation
                        + " completed=" + completedAttempts);
                if (completedAttempts == 0) {
                    undo.addLast(text);
                }
                return;
            }
            try {
                InputMethodService service = findService(host);
                InputConnection connection = service == null
                        ? null : service.getCurrentInputConnection();
                if (connection == null) {
                    debug("undo verify completed=" + completedAttempts + " connection=false");
                    undo.addLast(text);
                    return;
                }
                String cursor = cursorText(connection);
                String extracted = extractedText(connection);
                boolean again = GboardKeySwipeEdits.scheduleAnotherUndo(
                        completedAttempts, text, extracted);
                debug("undo verify completed=" + completedAttempts
                        + " conn=" + System.identityHashCode(connection)
                        + " cursor=" + lengthOf(cursor)
                        + " extracted=" + lengthOf(extracted)
                        + " again=" + again);
                if (!again) {
                    if (GboardKeySwipeEdits.needsEditorCommit(text, extracted)) {
                        debug("undo giveup len=" + text.length()
                                + " extracted=" + lengthOf(extracted));
                        undo.addLast(text);
                    } else {
                        debug("undo stuck len=" + text.length()
                                + " extracted=" + lengthOf(extracted));
                    }
                    return;
                }
                boolean reported = connection.commitText(text, 1);
                debug("undo commit attempt=" + (completedAttempts + 1)
                        + " reported=" + reported
                        + " conn=" + System.identityHashCode(connection));
                View target = host;
                if (target == null) {
                    undo.addLast(text);
                    return;
                }
                target.postDelayed(
                        () -> verifyUndo(text, generation, completedAttempts + 1),
                        GboardKeySwipeEdits.UNDO_VERIFY_DELAY_MS);
            } catch (Throwable failure) {
                debug("undo verify failed " + failure.getClass().getSimpleName());
                undo.addLast(text);
            }
        }

        private static String cursorText(InputConnection connection) {
            CharSequence before = connection.getTextBeforeCursor(LOOKBEHIND, 0);
            return before == null ? null : before.toString();
        }

        private static String extractedText(InputConnection connection) {
            ExtractedTextRequest request = new ExtractedTextRequest();
            request.token = 1;
            request.flags = 0;
            request.hintMaxLines = 4;
            request.hintMaxChars = LOOKBEHIND;
            ExtractedText extracted = connection.getExtractedText(request, 0);
            if (extracted == null || extracted.text == null) {
                return null;
            }
            return extracted.text.toString();
        }

        private static String lengthOf(String value) {
            return value == null ? "null" : Integer.toString(value.length());
        }

        private void captureEditor(View view) {
            textAtDown = null;
            selectedAtDown = null;
            try {
                InputMethodService service = findService(view);
                if (service == null) {
                    return;
                }
                InputConnection connection = service.getCurrentInputConnection();
                if (connection == null) {
                    return;
                }
                CharSequence selected = connection.getSelectedText(0);
                if (selected != null && selected.length() > 0) {
                    selectedAtDown = selected.toString();
                }
                CharSequence before = connection.getTextBeforeCursor(LOOKBEHIND, 0);
                textAtDown = before == null ? null : before.toString();
            } catch (Throwable ignored) {
                textAtDown = null;
                selectedAtDown = null;
            }
        }

        private void pushUndo(String text) {
            if (text == null || text.isEmpty()) {
                return;
            }
            undo.addLast(text);
            while (undo.size() > UNDO_LIMIT) {
                undo.removeFirst();
            }
            debug("pushUndo len=" + text.length() + " undoSize=" + undo.size());
        }

        private String snap() {
            return textAtDown == null ? "null" : Integer.toString(textAtDown.length());
        }

        private static int firstCode(GboardShiftDeleteEventBinding binding, Object event)
                throws ReflectiveOperationException {
            Object data = binding.entries.get(event);
            if (data == null || Array.getLength(data) == 0) {
                return 0;
            }
            Object entry = Array.get(data, 0);
            return entry == null ? 0 : binding.code.getInt(entry);
        }
    }

    private static GboardShiftDeleteEventBinding inputBinding(Object event)
            throws ReflectiveOperationException {
        GboardShiftDeleteEventBinding cached = inputBinding;
        if (cached != null && cached.eventType == event.getClass()) {
            return cached;
        }
        cached = GboardShiftDeleteEventBinding.resolve(event.getClass());
        inputBinding = cached;
        return cached;
    }

    private static GboardKeySwipeKeyProbe probe(View view) throws ReflectiveOperationException {
        ClassLoader loader = view.getClass().getClassLoader();
        GboardKeySwipeKeyProbe cached = probe;
        if (cached != null && probeLoader == loader) {
            return cached;
        }
        cached = GboardKeySwipeKeyProbe.resolve(loader);
        probe = cached;
        probeLoader = loader;
        return cached;
    }

    private static float density(View view) {
        float value = view.getResources().getDisplayMetrics().density;
        return value > 0f ? value : 1f;
    }

    private static InputMethodService findService(View view) {
        Context context = view == null ? null : view.getContext();
        while (context instanceof ContextWrapper wrapper) {
            if (context instanceof InputMethodService service) {
                return service;
            }
            Context base = wrapper.getBaseContext();
            if (base == null || base == context) {
                break;
            }
            context = base;
        }
        return null;
    }
}
