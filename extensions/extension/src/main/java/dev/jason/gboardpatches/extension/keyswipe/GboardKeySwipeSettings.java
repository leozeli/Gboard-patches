package dev.jason.gboardpatches.extension.keyswipe;

import android.content.Context;
import android.content.SharedPreferences;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

public final class GboardKeySwipeSettings {
    public static final String PREF_BACKSPACE = "pref_key_swipe_backspace_enabled";
    public static final String PREF_FLICK = "pref_key_swipe_flick_enabled";
    public static final String PREF_FLICK_SYMBOLS = "pref_key_swipe_flick_symbols";
    public static final boolean DEFAULT_BACKSPACE = false;
    public static final boolean DEFAULT_FLICK = false;
    public static final boolean DEFAULT_FLICK_SYMBOLS = true;

    private GboardKeySwipeSettings() {
    }

    public static boolean readBackspaceEnabled(Context context) {
        return read(context, PREF_BACKSPACE, DEFAULT_BACKSPACE);
    }

    public static boolean readFlickEnabled(Context context) {
        return read(context, PREF_FLICK, DEFAULT_FLICK);
    }

    public static boolean readFlickSymbols(Context context) {
        return read(context, PREF_FLICK_SYMBOLS, DEFAULT_FLICK_SYMBOLS);
    }

    public static boolean readBackspaceEnabled(SharedPreferences preferences) {
        return read(preferences, PREF_BACKSPACE, DEFAULT_BACKSPACE);
    }

    public static boolean readFlickEnabled(SharedPreferences preferences) {
        return read(preferences, PREF_FLICK, DEFAULT_FLICK);
    }

    public static boolean readFlickSymbols(SharedPreferences preferences) {
        return read(preferences, PREF_FLICK_SYMBOLS, DEFAULT_FLICK_SYMBOLS);
    }

    public static void ensureDefaults(SharedPreferences preferences) {
        if (preferences == null) {
            return;
        }
        SharedPreferences.Editor editor = preferences.edit();
        boolean changed = false;
        if (!preferences.contains(PREF_BACKSPACE)) {
            editor.putBoolean(PREF_BACKSPACE, DEFAULT_BACKSPACE);
            changed = true;
        }
        if (!preferences.contains(PREF_FLICK)) {
            editor.putBoolean(PREF_FLICK, DEFAULT_FLICK);
            changed = true;
        }
        if (!preferences.contains(PREF_FLICK_SYMBOLS)) {
            editor.putBoolean(PREF_FLICK_SYMBOLS, DEFAULT_FLICK_SYMBOLS);
            changed = true;
        }
        if (changed) {
            editor.commit();
        }
    }

    public static boolean writeBackspaceEnabled(Context context, boolean enabled) {
        return write(context, PREF_BACKSPACE, enabled);
    }

    public static boolean writeFlickEnabled(Context context, boolean enabled) {
        return write(context, PREF_FLICK, enabled);
    }

    public static boolean writeFlickSymbols(Context context, boolean enabled) {
        return write(context, PREF_FLICK_SYMBOLS, enabled);
    }

    private static boolean read(Context context, String key, boolean fallback) {
        return GboardPatchesSettings.readRuntimeSetting(
                context, preferences -> read(preferences, key, fallback), fallback);
    }

    private static boolean read(SharedPreferences preferences, String key, boolean fallback) {
        if (preferences == null || !preferences.contains(key)) {
            return fallback;
        }
        Object raw = preferences.getAll().get(key);
        if (raw instanceof Boolean value) {
            return value;
        }
        if (raw instanceof String value) {
            if ("true".equalsIgnoreCase(value)) {
                return true;
            }
            if ("false".equalsIgnoreCase(value)) {
                return false;
            }
        }
        return fallback;
    }

    private static boolean write(Context context, String key, boolean enabled) {
        if (context == null) {
            return false;
        }
        SharedPreferences preferences = GboardPatchesSettings.preferencesOrNull(context);
        if (preferences == null) {
            return false;
        }
        try {
            return preferences.edit().putBoolean(key, enabled).commit();
        } catch (RuntimeException unavailable) {
            return false;
        }
    }
}
