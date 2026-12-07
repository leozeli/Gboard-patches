package dev.jason.gboardpatches.extension.secondtoolbar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.util.List;

import org.junit.Test;

public final class GboardSecondToolbarConvenienceTest {
    @Test
    public void convenienceRowReusesTranslateAndSnippetsAndPinsOnlyACatalogVoiceToken() {
        assertEquals(
                List.of("translate", GboardSecondToolbarConfig.SNIPPETS_TOKEN),
                GboardSecondToolbarConfig.convenienceSelection(List.of("clipboard", "settings")));
        assertEquals(
                List.of("voice", "translate", GboardSecondToolbarConfig.SNIPPETS_TOKEN),
                GboardSecondToolbarConfig.convenienceSelection(
                        List.of("settings", "voice", "microphone")));
        assertEquals(
                List.of("voice_typing", "translate", GboardSecondToolbarConfig.SNIPPETS_TOKEN),
                GboardSecondToolbarConfig.convenienceSelection(List.of("voice_typing")));
        assertFalse(GboardSecondToolbarConfig.convenienceSelection(List.of())
                .contains("voice"));
    }
}
