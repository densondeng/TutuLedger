package com.friday.wimm.ui.theme

import com.friday.wimm.ui.settings.ThemeHistory
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ThemePackageTest {
    private val legacy = File("../samples/sea-glass.wimm.txt").readText()
    private val id = "a".repeat(64)

    @Test fun importSampleExportAndRestart() {
        val assets = mutableListOf<Artwork>()
        val design = File("../samples/tidal.wimmtheme").inputStream().use {
            ThemePackage.read(it) { slot, data ->
                assertEquals("RIFF", data.take(4).toByteArray().decodeToString())
                assets.add(slot)
                id
            }
        }
        assertEquals(4, assets.size)
        assertEquals(BannerLayout.BALANCE, design.home.layout)
        assertEquals(AmountFont.SERIF, design.home.font)
        assertTrue(design.home.compact)
        assertEquals(design, ThemeDesign.restore(design.localText()))
        val out = ByteArrayOutputStream()
        ThemePackage.write(out, design) { byteArrayOf(42) }
        assertEquals(design, ThemePackage.read(out.toByteArray().inputStream()) { _, data ->
            assertEquals(42, data.single().toInt())
            id
        })
    }

    @Test fun legacyAndPartialSettingsWorkWithoutAssets() {
        val design = ThemePackage.read(legacy.byteInputStream()) { _, _ -> error("unexpected") }
        assertEquals(HomeStyle(), design.home)
        assertEquals(design, ThemeDesign.restore(legacy))
        assertEquals(HomeStyle(radius = 0), HomeStyle.parse("WIMM-STYLE 2\nradius=0", false))
    }

    @Test fun presetLayoutsAndLegacyBackup() {
        assertEquals(Skin.PINE, Skin.fromBackup("ORBIT"))
        assertThrows(IllegalArgumentException::class.java) { Skin.fromBackup("INVALID") }
        assertEquals(DetailLayout.LIST, Skin.PINE.detailLayout)
        assertEquals(DetailLayout.RECEIPT, Skin.TICKET.detailLayout)
        assertEquals(DetailLayout.RECEIPT, Skin.PUPPIES.detailLayout)
        assertEquals(DetailLayout.RECEIPT, Skin.SPONGE.detailLayout)
    }

    @Test fun transactionLayoutSurvivesExportAndRestart() {
        val base = ThemeDesign.restore(legacy)
        for (layout in DetailLayout.entries) {
            val design = base.copy(home = HomeStyle(detailLayout = layout))
            val out = ByteArrayOutputStream()
            ThemePackage.write(out, design) { error("unexpected") }
            val imported = ThemePackage.read(out.toByteArray().inputStream()) { _, _ -> error("unexpected") }
            assertEquals(design, ThemeDesign.restore(imported.localText()))
        }
    }

    @Test fun invalidLayoutAndFileEntriesAreRejected() {
        for (line in listOf("unknown=x", "opacity=49", "shadow=13", "radius=-1", "spacing=25",
            "compact=yes", "font=missing", "layout=none", "detailLayout=none", "radius=2\nradius=5", "light-page.webp=$id")) {
            assertThrows(IllegalArgumentException::class.java) { HomeStyle.parse("WIMM-STYLE 2\n$line", false) }
        }
        for ((name, content) in mapOf("../bad" to "x", "style.txt" to "WIMM-STYLE 2\nfont=CUSTOM",
            "other.txt" to "bad", "light-card.webp" to "x".repeat(ThemePackage.MAX_ASSET + 1))) {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                for ((key, text) in listOf("colors.txt" to legacy, name to content)) {
                    zip.putNextEntry(ZipEntry(key))
                    zip.write(text.toByteArray())
                    zip.closeEntry()
                }
            }
            assertThrows(IllegalArgumentException::class.java) {
                ThemePackage.read(out.toByteArray().inputStream()) { _, _ -> error("unexpected") }
            }
        }
    }

    @Test fun sliderChangesUndoTogetherAndNewEditClearsRedo() {
        val history = ThemeHistory()
        val base = ThemeDesign.restore(legacy)
        val end = base.copy(home = HomeStyle(radius = 30))
        history.record(base, "radius")
        history.record(base.copy(home = HomeStyle(radius = 22)), "radius")
        assertEquals(base, history.move(end, false))
        assertFalse(history.canUndo)
        assertEquals(end, history.move(base, true))
        assertEquals(base, history.move(end, false))
        history.record(base, null)
        assertFalse(history.canRedo)
    }
}
