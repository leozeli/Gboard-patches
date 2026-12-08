package dev.jason.gboardpatches.extension.keyswipe;

import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Reads the key under a touch from the same 18.5.4 SoftKey metadata shape used
 * by Zhuyin slide input. A miss or a shape change returns {@link GboardKeySwipePolicy.KeyInfo#NONE}
 * and the gesture is left to Gboard.
 */
final class GboardKeySwipeKeyProbe {
    private static final String SOFT_KEY_VIEW_CLASS =
            "com.google.android.libraries.inputmethod.widgets.SoftKeyView";
    private static final String SOFT_KEY_DEF_CLASS =
            "com.google.android.libraries.inputmethod.metadata.SoftKeyDef";
    private static final String ACTION_TYPE_CLASS = "qae";
    private static final String ACTION_DEF_CLASS =
            "com.google.android.libraries.inputmethod.metadata.ActionDef";
    private static final String ACTION_ENTRY_CLASS = "qbc";

    private final Class<?> softKeyViewClass;
    private final Field metadataField;
    private final Field labelField;
    private final Method exactAction;
    private final Method fallbackAction;
    private final Field entriesField;
    private final Field keyCodeField;
    private final Field payloadField;
    private final Object pressAction;
    private final Object slideUpAction;

    private GboardKeySwipeKeyProbe(ClassLoader loader) throws ReflectiveOperationException {
        softKeyViewClass = Class.forName(SOFT_KEY_VIEW_CLASS, false, loader);
        Class<?> metadataClass = Class.forName(SOFT_KEY_DEF_CLASS, false, loader);
        Class<?> actionType = Class.forName(ACTION_TYPE_CLASS, false, loader);
        Class<?> actionDef = Class.forName(ACTION_DEF_CLASS, false, loader);
        Class<?> entry = Class.forName(ACTION_ENTRY_CLASS, false, loader);
        metadataField = softKeyViewClass.getDeclaredField("e");
        labelField = metadataClass.getDeclaredField("i");
        exactAction = metadataClass.getDeclaredMethod("g", actionType);
        Method fallback = null;
        try {
            fallback = metadataClass.getDeclaredMethod("h", actionType);
        } catch (NoSuchMethodException ignored) {
            fallback = null;
        }
        fallbackAction = fallback;
        entriesField = actionDef.getDeclaredField("f");
        keyCodeField = entry.getDeclaredField("c");
        payloadField = entry.getDeclaredField("e");
        pressAction = enumConstant(actionType, "PRESS");
        slideUpAction = enumConstant(actionType, "SLIDE_UP");
        metadataField.setAccessible(true);
        labelField.setAccessible(true);
        exactAction.setAccessible(true);
        if (fallbackAction != null) {
            fallbackAction.setAccessible(true);
        }
        entriesField.setAccessible(true);
        keyCodeField.setAccessible(true);
        payloadField.setAccessible(true);
    }

    static GboardKeySwipeKeyProbe resolve(ClassLoader loader) throws ReflectiveOperationException {
        return new GboardKeySwipeKeyProbe(loader);
    }

    View hitKey(View root, float x, float y) {
        View hit = deepest(root, x, y);
        while (hit != null) {
            if (softKeyViewClass.isInstance(hit)) {
                return hit;
            }
            Object parent = hit.getParent();
            hit = parent instanceof View ? (View) parent : null;
            if (hit == root) {
                break;
            }
        }
        return null;
    }

    GboardKeySwipePolicy.KeyInfo describe(View key) {
        if (key == null || !softKeyViewClass.isInstance(key)) {
            return GboardKeySwipePolicy.KeyInfo.NONE;
        }
        try {
            Object metadata = metadataField.get(key);
            if (metadata == null) {
                return GboardKeySwipePolicy.KeyInfo.NONE;
            }
            Object press = exactAction.invoke(metadata, pressAction);
            if (press == null && fallbackAction != null) {
                press = fallbackAction.invoke(metadata, pressAction);
            }
            Object slideUp = exactAction.invoke(metadata, slideUpAction);
            return GboardKeySwipePolicy.classify(
                    pressCode(press),
                    firstPayload(press),
                    primaryLabel(metadata),
                    slideUp != null);
        } catch (ReflectiveOperationException failure) {
            return GboardKeySwipePolicy.KeyInfo.NONE;
        }
    }

    private int pressCode(Object action) throws ReflectiveOperationException {
        Object entries = action == null ? null : entriesField.get(action);
        if (!(entries instanceof List<?> list) || list.isEmpty()) {
            return 0;
        }
        int first = 0;
        for (Object entry : list) {
            if (entry == null) {
                continue;
            }
            int code = keyCodeField.getInt(entry);
            if (code == GboardKeySwipePolicy.DELETE_KEY_CODE) {
                return code;
            }
            if (first == 0) {
                first = code;
            }
        }
        return first;
    }

    private String firstPayload(Object action) throws ReflectiveOperationException {
        Object entry = firstEntry(action);
        if (entry == null) {
            return null;
        }
        Object payload = payloadField.get(entry);
        return payload instanceof CharSequence ? payload.toString() : null;
    }

    private Object firstEntry(Object action) throws ReflectiveOperationException {
        if (action == null) {
            return null;
        }
        Object entries = entriesField.get(action);
        if (!(entries instanceof List<?> list) || list.isEmpty()) {
            return null;
        }
        return list.get(0);
    }

    private String primaryLabel(Object metadata) throws ReflectiveOperationException {
        Object labels = labelField.get(metadata);
        if (!(labels instanceof List<?> list)) {
            return null;
        }
        for (Object label : list) {
            if (label != null && !label.toString().trim().isEmpty()) {
                return label.toString();
            }
        }
        return null;
    }

    private static View deepest(View view, float x, float y) {
        if (!(view instanceof ViewGroup group)) {
            return view;
        }
        for (int index = group.getChildCount() - 1; index >= 0; index--) {
            View child = group.getChildAt(index);
            if (child == null || child.getVisibility() != View.VISIBLE) {
                continue;
            }
            float localX = x - child.getLeft() + child.getScrollX();
            float localY = y - child.getTop() + child.getScrollY();
            if (localX >= 0f && localY >= 0f
                    && localX < child.getWidth() && localY < child.getHeight()) {
                return deepest(child, localX, localY);
            }
        }
        return view;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Object enumConstant(Class<?> type, String name) {
        return Enum.valueOf((Class<? extends Enum>) type.asSubclass(Enum.class), name);
    }
}
