package dev.jason.gboardpatches.extension.keyswipe;

/**
 * One finger gesture on the key that received the down event. Events stay with
 * the keyboard until the gesture is clearly a backspace swipe or a letter flick.
 */
public final class GboardKeySwipeTracker {
    public enum Effect {
        NONE,
        DELETE,
        UNDO,
        INSERT
    }

    public static final class Result {
        public final boolean tracking;
        public final boolean consume;
        public final boolean cancelKey;
        public final Effect effect;
        public final int deleteUnits;
        public final String insertText;

        Result(boolean tracking, boolean consume, boolean cancelKey, Effect effect,
                int deleteUnits, String insertText) {
            this.tracking = tracking;
            this.consume = consume;
            this.cancelKey = cancelKey;
            this.effect = effect == null ? Effect.NONE : effect;
            this.deleteUnits = deleteUnits;
            this.insertText = insertText;
        }
    }

    private enum Direction {
        NONE,
        LEFT,
        RIGHT,
        UP
    }

    private boolean tracking;
    private boolean armed;
    private boolean abandoned;
    private GboardKeySwipePolicy.Kind kind = GboardKeySwipePolicy.Kind.NONE;
    private Direction direction = Direction.NONE;
    private String insertText;
    private int deleteUnits;

    public Result down(GboardKeySwipePolicy.KeyInfo info, boolean backspaceEnabled,
            boolean flickEnabled, boolean symbols) {
        reset();
        if (info == null || info.kind == GboardKeySwipePolicy.Kind.NONE) {
            return idle();
        }
        if (info.kind == GboardKeySwipePolicy.Kind.DELETE) {
            if (!backspaceEnabled) {
                return idle();
            }
            tracking = true;
            kind = GboardKeySwipePolicy.Kind.DELETE;
            return started();
        }
        if (!flickEnabled || info.slideUpAlreadyDefined) {
            return idle();
        }
        String text = GboardKeySwipePolicy.flickText(info.letter, symbols);
        if (text == null) {
            return idle();
        }
        tracking = true;
        kind = GboardKeySwipePolicy.Kind.LETTER;
        insertText = text;
        return started();
    }

    public Result move(float dx, float dy, float deleteSlop, float undoSlop, float step,
            float maxFlickDx) {
        if (!tracking || abandoned) {
            return idle();
        }
        if (armed) {
            if (direction == Direction.LEFT) {
                deleteUnits = deleteUnits(dx, deleteSlop, step);
            }
            return owned(false, Effect.NONE);
        }
        if (kind == GboardKeySwipePolicy.Kind.DELETE) {
            return moveDelete(dx, dy, deleteSlop, undoSlop, step);
        }
        return moveFlick(dx, dy, deleteSlop, maxFlickDx);
    }

    public Result up() {
        if (!tracking || !armed) {
            reset();
            return idle();
        }
        Effect effect = switch (direction) {
            case LEFT -> Effect.DELETE;
            case RIGHT -> Effect.UNDO;
            case UP -> Effect.INSERT;
            case NONE -> Effect.NONE;
        };
        int units = effect == Effect.DELETE ? deleteUnits : 0;
        String text = effect == Effect.INSERT ? insertText : null;
        reset();
        return new Result(false, true, false, effect, units, text);
    }

    /**
     * Finger-up, or a cancel after the gesture already armed. An armed right
     * swipe still undoes when the stream is cancelled at the screen edge.
     */
    public Result cancel() {
        if (tracking && armed) {
            return up();
        }
        reset();
        return idle();
    }

    /**
     * The finger is already down, but key metadata did not say "delete".
     * A later input event with the backspace key code can still adopt it.
     * Keeps the original down point so the whole swipe counts.
     */
    public boolean isTrackingBackspace() {
        return tracking && kind == GboardKeySwipePolicy.Kind.DELETE;
    }

    public void promoteToBackspace() {
        if (tracking && kind == GboardKeySwipePolicy.Kind.LETTER) {
            return;
        }
        if (tracking && kind == GboardKeySwipePolicy.Kind.DELETE) {
            return;
        }
        tracking = true;
        kind = GboardKeySwipePolicy.Kind.DELETE;
        abandoned = false;
        armed = false;
        direction = Direction.NONE;
        deleteUnits = 0;
    }

    /** Drops the gesture without deleting or undoing. */
    public void abandon() {
        reset();
    }

    private Result moveDelete(float dx, float dy, float deleteSlop, float undoSlop, float step) {
        if (Math.abs(dy) > deleteSlop && Math.abs(dy) > Math.abs(dx)) {
            abandoned = true;
            return idle();
        }
        if (dx <= -deleteSlop && Math.abs(dx) >= Math.abs(dy)) {
            armed = true;
            direction = Direction.LEFT;
            deleteUnits = deleteUnits(dx, deleteSlop, step);
            return owned(true, Effect.NONE);
        }
        if (undoSlop > 0f && dx >= undoSlop && dx >= Math.abs(dy)) {
            armed = true;
            direction = Direction.RIGHT;
            return owned(true, Effect.NONE);
        }
        return idle();
    }

    private Result moveFlick(float dx, float dy, float slop, float maxFlickDx) {
        if (Math.abs(dx) > maxFlickDx && -dy < slop) {
            abandoned = true;
            return idle();
        }
        if (dy > slop && dy > Math.abs(dx)) {
            abandoned = true;
            return idle();
        }
        if (-dy >= slop && -dy >= Math.abs(dx) * 1.25f && Math.abs(dx) <= maxFlickDx) {
            armed = true;
            direction = Direction.UP;
            return owned(true, Effect.NONE);
        }
        return idle();
    }

    private static int deleteUnits(float dx, float slop, float step) {
        float travel = Math.max(0f, -dx - slop);
        int extra = step > 0f ? (int) (travel / step) : 0;
        int units = 1 + Math.max(0, extra);
        return Math.min(units, GboardKeySwipePolicy.MAX_DELETE_UNITS);
    }

    private void reset() {
        tracking = false;
        armed = false;
        abandoned = false;
        kind = GboardKeySwipePolicy.Kind.NONE;
        direction = Direction.NONE;
        insertText = null;
        deleteUnits = 0;
    }

    private static Result idle() {
        return new Result(false, false, false, Effect.NONE, 0, null);
    }

    private static Result started() {
        return new Result(true, false, false, Effect.NONE, 0, null);
    }

    private Result owned(boolean cancelKey, Effect effect) {
        return new Result(true, true, cancelKey, effect, deleteUnits, insertText);
    }
}
