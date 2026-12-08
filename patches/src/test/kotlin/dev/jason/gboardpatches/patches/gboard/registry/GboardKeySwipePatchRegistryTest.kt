package dev.jason.gboardpatches.patches.gboard.registry

import dev.jason.gboardpatches.patches.gboard.shared.generated.GboardTargetAdmission
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GboardKeySwipePatchRegistryTest {
    @Test
    fun keySwipeIsAnIndependentDefaultEnabledPublicPatch() {
        assertEquals("Key Swipe Gestures", gboardKeySwipeGesturesPatch.name)
        assertTrue(gboardKeySwipeGesturesPatch.default)
        assertTrue(
            gboardKeySwipeGesturesPatch.description.orEmpty().contains(
                "退格鍵左滑依距離刪除更多文字、右滑復原",
            ),
        )
        assertTrue(
            gboardKeySwipeGesturesPatch.description.orEmpty().contains(
                "Swipe left on Backspace to delete more text and swipe right to undo.",
            ),
        )
        assertEquals(
            setOf("key_swipe_gestures.dispatch"),
            GboardTargetAdmission.admittedContributionIdsByFeature["key_swipe_gestures"],
        )
    }
}
