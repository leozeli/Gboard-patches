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
                case MotionEvent.ACTION_POINTER_DOWN:
                    tracker.cancel();
                    key = null;
                    return false;
                default:
                    return false;
            }
        }

        void abandon() {
            tracker.cancel();
            key = null;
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
                tracker.cancel();
                return false;
            }
            GboardKeySwipeKeyProbe resolved = probe(view);
            if (resolved == null) {
                tracker.cancel();
                return false;
            }
            View hit = resolved.hitKey(view, event.getX(), event.getY());
            GboardKeySwipePolicy.KeyInfo info = resolved.describe(hit);
            GboardKeySwipeTracker.Result result = tracker.down(
                    info, backspaceEnabled, flickEnabled, symbols);
            if (!result.tracking) {
                key = null;
                return false;
            }
            key = hit;
            downX = event.getX();
            downY = event.getY();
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
            GboardKeySwipeTracker.Result result = tracker.up();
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
            CharSequence selected = connection.getSelectedText(0);
            if (selected != null && selected.length() > 0) {
                if (connection.commitText("", 1)) {
                    pushUndo(selected.toString());
                }
                return;
            }
            CharSequence before = connection.getTextBeforeCursor(LOOKBEHIND, 0);
            String removed = GboardKeySwipePolicy.previousUnits(
                    before == null ? "" : before.toString(), units);
            if (removed.isEmpty()) {
                return;
            }
            connection.beginBatchEdit();
            try {
                if (connection.deleteSurroundingText(removed.length(), 0)) {
                    pushUndo(removed);
                }
            } finally {
                connection.endBatchEdit();
            }
        }

        private void undo(InputConnection connection) {
            String text = undo.pollLast();
            if (text == null || text.isEmpty()) {
                return;
            }
            connection.commitText(text, 1);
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
