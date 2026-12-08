package dev.jason.gboardpatches.patches.gboard.features.keyswipe

import app.morphe.patcher.patch.resourcePatch
import dev.jason.gboardpatches.patches.gboard.features.featureflags.applyFeatureMarker
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

internal val gboardKeySwipeFeatureMarkerPatch = resourcePatch(
    description = "標記 Key Swipe Gestures feature 已被打入 target APK，共用 settings UI 過濾。",
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    finalize {
        applyFeatureMarker(KEY_SWIPE_FEATURE_MARKER_NAME)
    }
}

internal const val KEY_SWIPE_FEATURE_MARKER_NAME =
    "dev.jason.gboardpatches.feature.key_swipe"
