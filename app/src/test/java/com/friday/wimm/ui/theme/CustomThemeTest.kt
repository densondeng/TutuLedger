package com.friday.wimm.ui.theme

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.charset.CharacterCodingException

class CustomThemeTest {
    private val sample = File("../samples/sea-glass.wimm.txt").readText()

    @Test fun sampleRoundTripsAndUsesBothModes() {
        val theme = CustomTheme.read(("\uFEFF" + sample.replace("\n", "\r\n")).byteInputStream())
        assertEquals("海玻璃", theme.name)
        assertEquals(sample, theme.encode())
        assertEquals(theme, CustomTheme.read(theme.encode().byteInputStream()))
        assertEquals("#145D81".themeColor(), theme.previewColors(Skin.PINE, false).primary)
        assertEquals("#80D5FF".themeColor(), theme.previewColors(Skin.TICKET, true).primary)
    }

    @Test fun allBuiltInsAreEditableAndPreserveTheirColors() {
        for (skin in Skin.entries) {
            val theme = CustomTheme.fromSkin(skin)
            assertNull(theme.problem())
            assertEquals(theme, CustomTheme.read(theme.encode().byteInputStream()))
            for (dark in listOf(false, true)) {
                val actual = theme.previewColors(skin, dark)
                val expected = palette(skin, dark)
                assertEquals(expected.background, actual.background)
                assertEquals(expected.surface, actual.surface)
                assertEquals(expected.onSurface, actual.onSurface)
                assertEquals(expected.primary, actual.primary)
                assertEquals(expected.primaryContainer, actual.primaryContainer)
            }
        }
    }

    @Test fun rejectsInvalidFilesAndUnreadableColors() {
        for (bad in listOf("", "{}", sample.replace("THEME 1", "THEME 2"),
            sample.replace("海玻璃", " "), sample.replace("海玻璃", "长".repeat(25)),
            sample + "name=二\n", sample + "unknown=1", sample.substringBefore("dark.tint"),
            sample.replace("#FFFFFF", "#00FFFFFF"), sample.replace("#FFFFFF", "#gggggg"),
            sample.replace("#112E41", "#FFFFFF"), sample.replace("#80D5FF", "#102B3A"),
            sample.replace("#091924", "#FFFFFF"), sample + " ".repeat(8192))) {
            assertThrows(IllegalArgumentException::class.java) { CustomTheme.read(bad.byteInputStream()) }
        }
        assertThrows(CharacterCodingException::class.java) {
            CustomTheme.read(byteArrayOf(0xff.toByte()).inputStream())
        }
        val theme = CustomTheme.read(sample.byteInputStream())
        assertThrows(IllegalArgumentException::class.java) { theme.copy(name = "错\n误").encode() }
    }
}
