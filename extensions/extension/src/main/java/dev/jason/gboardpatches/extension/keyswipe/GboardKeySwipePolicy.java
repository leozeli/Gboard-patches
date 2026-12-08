package dev.jason.gboardpatches.extension.keyswipe;

/**
 * Layout-agnostic WeChat-style key gestures. Keys are classified from the press
 * key code and the letter label, not from a SoftKey resource id, so the same
 * rules cover English QWERTY and any 26-key layout that exposes Latin letters.
 *
 * <p>Swipe-up is left to an existing slide-up action when one is already defined.
 * That keeps English up-flick uppercase and Zhuyin slide input in charge of keys
 * they have already patched.
 */
public final class GboardKeySwipePolicy {
    public static final int DELETE_KEY_CODE = 67;
    /** Distance that arms a left-swipe delete, in dp. */
    public static final float ARM_SLOP_DP = 36f;
    /**
     * Distance that arms a right-swipe undo when the finger has room, in dp.
     * Shorter than {@link #ARM_SLOP_DP} because Backspace sits on the right edge.
     */
    public static final float UNDO_ARM_SLOP_DP = 16f;
    /** Smallest right-swipe that still counts as undo when the edge cuts the gesture short, in dp. */
    public static final float MIN_UNDO_ARM_DP = 8f;
    /** Extra backspace distance that deletes one more unit, in dp. */
    public static final float DELETE_STEP_DP = 28f;
    /** Horizontal travel that abandons a letter flick so glide typing can continue, in dp. */
    public static final float FLICK_MAX_DX_DP = 48f;
    public static final int MAX_DELETE_UNITS = 24;

    public enum Kind {
        NONE,
        DELETE,
        LETTER
    }

    public static final class KeyInfo {
        public static final KeyInfo NONE = new KeyInfo(Kind.NONE, null, false);

        public final Kind kind;
        public final String letter;
        public final boolean slideUpAlreadyDefined;
        /** Press code read from key metadata, or 0 when the caller did not have one. */
        public final int pressCode;

        public KeyInfo(Kind kind, String letter, boolean slideUpAlreadyDefined) {
            this(kind, letter, slideUpAlreadyDefined, 0);
        }

        public KeyInfo(Kind kind, String letter, boolean slideUpAlreadyDefined, int pressCode) {
            this.kind = kind == null ? Kind.NONE : kind;
            this.letter = letter;
            this.slideUpAlreadyDefined = slideUpAlreadyDefined;
            this.pressCode = pressCode;
        }
    }

    /** Input-pipeline backspace. Shift-delete already sees this code on 18.5.4. */
    public static boolean isBackspaceEvent(String action, int code) {
        if (code != DELETE_KEY_CODE || action == null) {
            return false;
        }
        return "DOWN".equals(action) || "PRESS".equals(action) || "UP".equals(action);
    }

    private GboardKeySwipePolicy() {
    }

    public static KeyInfo classify(int pressKeyCode, String pressPayload, String primaryLabel,
            boolean slideUpAlreadyDefined) {
        if (pressKeyCode == DELETE_KEY_CODE) {
            return new KeyInfo(Kind.DELETE, null, slideUpAlreadyDefined, pressKeyCode);
        }
        String letter = singleLetter(pressPayload);
        if (letter == null) {
            letter = singleLetter(primaryLabel);
        }
        if (letter == null) {
            return new KeyInfo(Kind.NONE, null, slideUpAlreadyDefined, pressKeyCode);
        }
        return new KeyInfo(Kind.LETTER, letter, slideUpAlreadyDefined, pressKeyCode);
    }

    /**
     * Top row is the digit row used by WeChat-style 26-key flicks. Other letters
     * insert a symbol only when {@code symbols} is true.
     */
    public static String flickText(String letter, boolean symbols) {
        if (letter == null || letter.length() != 1) {
            return null;
        }
        char value = letter.charAt(0);
        String digit = switch (value) {
            case 'q' -> "1";
            case 'w' -> "2";
            case 'e' -> "3";
            case 'r' -> "4";
            case 't' -> "5";
            case 'y' -> "6";
            case 'u' -> "7";
            case 'i' -> "8";
            case 'o' -> "9";
            case 'p' -> "0";
            default -> null;
        };
        if (digit != null) {
            return digit;
        }
        if (!symbols) {
            return null;
        }
        return switch (value) {
            case 'a' -> "@";
            case 's' -> "#";
            case 'd' -> "$";
            case 'f' -> "%";
            case 'g' -> "&";
            case 'h' -> "-";
            case 'j' -> "+";
            case 'k' -> "(";
            case 'l' -> ")";
            case 'z' -> "*";
            case 'x' -> "\"";
            case 'c' -> "'";
            case 'v' -> ":";
            case 'b' -> ";";
            case 'n' -> "!";
            case 'm' -> "?";
            default -> null;
        };
    }

    /**
     * Pixel distance required to arm swipe-right undo. When {@code downX} is near
     * {@code viewWidth}, the result shrinks so the gesture can finish before the
     * pointer is clamped at the right edge. It stays at most {@link #UNDO_ARM_SLOP_DP}
     * and is always strictly inside the remaining room when that room is known.
     */
    public static float undoArmDistance(float viewWidth, float downX, float density) {
        float scale = density > 0f ? density : 1f;
        float preferred = UNDO_ARM_SLOP_DP * scale;
        float minimum = MIN_UNDO_ARM_DP * scale;
        if (!(viewWidth > 0f) || downX < 0f || downX > viewWidth) {
            return preferred;
        }
        float room = viewWidth - downX;
        if (room > preferred) {
            return preferred;
        }
        float fitted = room * 0.5f;
        if (fitted >= minimum) {
            return fitted;
        }
        if (room > minimum) {
            return minimum;
        }
        return Math.max(1f, fitted);
    }

    /**
     * Text removed by deleting {@code units} chunks before the cursor. A Latin
     * word is one chunk, one CJK ideograph is one chunk, and a whitespace or
     * punctuation run is one chunk. This is not a dictionary segmenter.
     */
    public static String previousUnits(String beforeCursor, int units) {
        if (beforeCursor == null || beforeCursor.isEmpty() || units <= 0) {
            return "";
        }
        int remaining = Math.min(units, MAX_DELETE_UNITS);
        int end = beforeCursor.length();
        int start = end;
        while (remaining > 0 && start > 0) {
            int chunkStart = previousChunkStart(beforeCursor, start);
            if (chunkStart >= start) {
                break;
            }
            start = chunkStart;
            remaining--;
        }
        return start < end ? beforeCursor.substring(start, end) : "";
    }

    private static int previousChunkStart(String text, int end) {
        int index = end;
        int codePoint = Character.codePointBefore(text, index);
        index -= Character.charCount(codePoint);
        UnitKind kind = kind(codePoint);
        if (kind == UnitKind.CJK || kind == UnitKind.OTHER) {
            return index;
        }
        while (index > 0) {
            int previous = Character.codePointBefore(text, index);
            if (kind(previous) != kind) {
                break;
            }
            index -= Character.charCount(previous);
        }
        return index;
    }

    private static UnitKind kind(int codePoint) {
        if (Character.isWhitespace(codePoint)) {
            return UnitKind.WHITESPACE;
        }
        if (isCjkIdeograph(codePoint)) {
            return UnitKind.CJK;
        }
        if (Character.isLetterOrDigit(codePoint) || codePoint == '\'' || codePoint == '\u2019') {
            return UnitKind.WORD;
        }
        return UnitKind.OTHER;
    }

    private static boolean isCjkIdeograph(int codePoint) {
        Character.UnicodeBlock block = Character.UnicodeBlock.of(codePoint);
        return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                || block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
                || block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B
                || block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS
                || block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS_SUPPLEMENT;
    }

    private static String singleLetter(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() != 1) {
            return null;
        }
        char letter = trimmed.charAt(0);
        if (letter >= 'A' && letter <= 'Z') {
            letter = (char) (letter - 'A' + 'a');
        }
        if (letter < 'a' || letter > 'z') {
            return null;
        }
        return String.valueOf(letter);
    }

    private enum UnitKind {
        WHITESPACE,
        WORD,
        CJK,
        OTHER
    }
}
