package dev.jason.gboardpatches.extension.keyswipe;

import android.content.Context;
import android.content.ContextWrapper;
import android.inputmethodservice.InputMethodService;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputConnection;

import java.util.ArrayDeque;

/**
 * Keyboard-holder touch entry for backspace swipes and letter flicks. The method
 * never throws: a metadata mismatch leaves the event with Gboard.
 */
public final class GboardKeySwipeRuntime {
    private static final String TAG = "GboardPatches";
    private static final int UNDO_LIMIT = 20;
    private static final int LOOKBEHIND = 512;

    private static final GestureSession SESSION = new GestureSession();
    private static volatile GboardKeySwipeKeyProbe probe;
    private static volatile ClassLoader probeLoader;
    private static volatile boolean loggedFailure;

    private GboardKeySwipeRuntime() {
    }

    public static boolean onTouch(View view, MotionEvent event) {
        if (view == null || event == null) {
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

    /** Visible for tests that need a fresh undo stack. */
    static void resetForTests() {
        SESSION.clear();
        probe = null;
        probeLoader = null;
    }

    private static final class GestureSession {
        private final GboardKeySwipeTracker tracker = new GboardKeySwipeTracker();
        private final ArrayDeque<String> undo = new ArrayDeque<>();
        private View key;
        private float downX;
        private float downY;
        private String textAtDown;
        private String selectedAtDown;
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
            key = null;
            textAtDown = null;
            selectedAtDown = null;
        }

        void clear() {
            abandon();
            undo.clear();
        }

        private boolean down(View view, MotionEvent event) throws ReflectiveOperationException {
            key = null;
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
            if (!result.tracking) {
                key = null;
                textAtDown = null;
                selectedAtDown = null;
                return false;
            }
            key = hit;
            downX = event.getX();
            downY = event.getY();
            if (info.kind == GboardKeySwipePolicy.Kind.DELETE) {
                captureEditor(view);
            } else {
                textAtDown = null;
                selectedAtDown = null;
            }
            return false;
        }

        private boolean move(View view, MotionEvent event) {
            if (key == null) {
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
                cancelKey(key, event);
            }
            if (!result.consume) {
                return false;
            }
            return true;
        }

        private boolean up(View view) {
            return finish(view, tracker.up());
        }

        private boolean finishCancelled(View view) {
            return finish(view, tracker.cancel());
        }

        private boolean finish(View view, GboardKeySwipeTracker.Result result) {
            View target = key;
            key = null;
            if (!result.consume) {
                return false;
            }
            apply(view, target, result);
            return true;
        }

        private void apply(View view, View target, GboardKeySwipeTracker.Result result) {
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
                case UNDO -> undo(connection);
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

        private void undo(InputConnection connection) {
            String text = undo.pollLast();
            if (text == null || text.isEmpty()) {
                return;
            }
            boolean reported = connection.commitText(text, 1);
            CharSequence before = connection.getTextBeforeCursor(
                    Math.min(LOOKBEHIND, Math.max(text.length(), 1)), 0);
            if (!GboardKeySwipeEdits.undoLanded(
                    text, before == null ? null : before.toString(), reported)) {
                undo.addLast(text);
            }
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
        }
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

    private static void cancelKey(View key, MotionEvent source) {
        MotionEvent cancel = MotionEvent.obtain(source);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        try {
            key.dispatchTouchEvent(cancel);
        } finally {
            cancel.recycle();
        }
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
