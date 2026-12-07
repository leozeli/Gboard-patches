package dev.jason.gboardpatches.extension.keyswipe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class GboardKeySwipePolicyTest {
    @Test
    public void deleteKeyIsRecognizedByKeyCodeNotByResourceId() {
        GboardKeySwipePolicy.KeyInfo delete = GboardKeySwipePolicy.classify(
                GboardKeySwipePolicy.DELETE_KEY_CODE, null, null, false);
        assertEquals(GboardKeySwipePolicy.Kind.DELETE, delete.kind);
        assertEquals(GboardKeySwipePolicy.Kind.NONE, GboardKeySwipePolicy.classify(
                0x7f0b28c5, "ㄥ", "ㄥ", false).kind);
    }

    @Test
    public void letterComesFromPayloadOrLabelAndDoesNotOverrideAnExistingSlideUp() {
        GboardKeySwipePolicy.KeyInfo fromPayload = GboardKeySwipePolicy.classify(
                0, "Q", "unused", true);
        assertEquals(GboardKeySwipePolicy.Kind.LETTER, fromPayload.kind);
        assertEquals("q", fromPayload.letter);
        assertTrue(fromPayload.slideUpAlreadyDefined);

        GboardKeySwipePolicy.KeyInfo fromLabel = GboardKeySwipePolicy.classify(
                0, "", "m", false);
        assertEquals("m", fromLabel.letter);
        assertFalse(fromLabel.slideUpAlreadyDefined);
        assertEquals(GboardKeySwipePolicy.Kind.NONE,
                GboardKeySwipePolicy.classify(0, "ㄅ", "ㄅ", false).kind);
    }

    @Test
    public void flickMapsTheTopRowToDigitsAndOtherLettersToSymbols() {
        assertEquals("1", GboardKeySwipePolicy.flickText("q", false));
        assertEquals("0", GboardKeySwipePolicy.flickText("p", false));
        assertNull(GboardKeySwipePolicy.flickText("a", false));
        assertEquals("@", GboardKeySwipePolicy.flickText("a", true));
        assertEquals("?", GboardKeySwipePolicy.flickText("m", true));
        assertNull(GboardKeySwipePolicy.flickText("ㄅ", true));
    }

    @Test
    public void previousUnitsDeleteAWordThenOneIdeographAtATime() {
        assertEquals("world", GboardKeySwipePolicy.previousUnits("hello world", 1));
        assertEquals(" world", GboardKeySwipePolicy.previousUnits("hello world", 2));
        assertEquals("好", GboardKeySwipePolicy.previousUnits("你好", 1));
        assertEquals("你好", GboardKeySwipePolicy.previousUnits("你好", 2));
        assertEquals("!", GboardKeySwipePolicy.previousUnits("wait!", 1));
        assertEquals("", GboardKeySwipePolicy.previousUnits("", 3));
    }
}
