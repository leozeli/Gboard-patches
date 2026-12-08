package dev.jason.gboardpatches.extension.keyswipe;

import android.content.Context;
import android.util.Log;

import java.util.Arrays;
import java.util.Collections;

import dev.jason.gboardpatches.extension.R;
import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;
import dev.jason.gboardpatches.extension.settings.GboardSettingsText;

public final class GboardKeySwipeSettingsFeature
        implements GboardPatchesSettingsContract.Feature {
    private static final String TAG = "GboardPatches";

    private final String title;
    private final String summary;
    private final String badge;
    private final String section;
    private final String backspaceTitle;
    private final String backspaceSummary;
    private final String flickTitle;
    private final String flickSummary;
    private final String symbolsTitle;
    private final String symbolsSummary;

    public GboardKeySwipeSettingsFeature(Context context) {
        title = text(context, R.string.gboard_patches_key_swipe_title);
        summary = text(context, R.string.gboard_patches_key_swipe_summary);
        badge = text(context, R.string.gboard_patches_header_badge);
        section = text(context, R.string.gboard_patches_key_swipe_section);
        backspaceTitle = text(context, R.string.gboard_patches_key_swipe_backspace_title);
        backspaceSummary = text(context, R.string.gboard_patches_key_swipe_backspace_summary);
        flickTitle = text(context, R.string.gboard_patches_key_swipe_flick_title);
        flickSummary = text(context, R.string.gboard_patches_key_swipe_flick_summary);
        symbolsTitle = text(context, R.string.gboard_patches_key_swipe_symbols_title);
        symbolsSummary = text(context, R.string.gboard_patches_key_swipe_symbols_summary);
    }

    @Override
    public String getEntryTitle() {
        return title;
    }

    @Override
    public String getEntrySummary() {
        return summary;
    }

    @Override
    public boolean isAvailable(Context context) {
        return GboardPatchesFeatureAvailability.hasFeature(
                context, GboardPatchesFeatureAvailability.FEATURE_KEY_SWIPE);
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        try {
            if (host == null || host.getContext() == null) {
                return errorScreen();
            }
            Context context = host.getContext();
            GboardKeySwipeSettings.ensureDefaults(GboardPatchesSettings.preferencesOrNull(context));
            return new GboardPatchesSettingsContract.Screen(
                    title,
                    badge,
                    title,
                    summary,
                    Collections.emptyList(),
                    Collections.singletonList(new GboardPatchesSettingsContract.Section(
                            section,
                            Arrays.asList(
                                    new GboardPatchesSettingsContract.ToggleRow(
                                            backspaceTitle,
                                            backspaceSummary,
                                            true,
                                            GboardKeySwipeSettings.readBackspaceEnabled(context),
                                            value -> GboardKeySwipeSettings.writeBackspaceEnabled(
                                                    context, value)),
                                    new GboardPatchesSettingsContract.ToggleRow(
                                            flickTitle,
                                            flickSummary,
                                            true,
                                            GboardKeySwipeSettings.readFlickEnabled(context),
                                            value -> GboardKeySwipeSettings.writeFlickEnabled(
                                                    context, value)),
                                    new GboardPatchesSettingsContract.ToggleRow(
                                            symbolsTitle,
                                            symbolsSummary,
                                            true,
                                            GboardKeySwipeSettings.readFlickSymbols(context),
                                            value -> GboardKeySwipeSettings.writeFlickSymbols(
                                                    context, value))))));
        } catch (Throwable failure) {
            Log.w(TAG, "Failed to render key swipe settings", failure);
            return errorScreen();
        }
    }

    private GboardPatchesSettingsContract.Screen errorScreen() {
        return new GboardPatchesSettingsContract.Screen(
                title,
                badge,
                title,
                summary,
                Collections.singletonList(new GboardPatchesSettingsContract.StatusBlock(
                        title,
                        summary,
                        GboardPatchesSettingsContract.StatusTone.WARNING)),
                Collections.emptyList());
    }

    private static String text(Context context, int resourceId) {
        return GboardSettingsText.get(context, resourceId);
    }
}
