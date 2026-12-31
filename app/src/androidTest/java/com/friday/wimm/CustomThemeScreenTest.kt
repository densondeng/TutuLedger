package com.friday.wimm

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.File
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.friday.wimm.ui.settings.SettingsScreen
import com.friday.wimm.ui.theme.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class CustomThemeScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun editPreviewApplyAndRestore() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = app.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE)
        val themes = prefs.getStringSet("theme_library", null)
        val previous = prefs.getString("custom_theme", null)
        val enabled = prefs.all["use_custom_theme"] as? Boolean
        fun click(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()
        try {
            prefs.edit().remove("theme_library").putString("custom_theme", "bad").putBoolean("use_custom_theme", true).apply()
            val before = Appearance(app)
            assertFalse(before.useCustomTheme)
            compose.setContent { WhereIsMyMoneyTheme { SettingsScreen() } }
            click("外观与主题")
            click("自定义主题")
            compose.waitUntil(5000) { compose.onAllNodes(hasText("主题库") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            click("黑夜预览")
            compose.onNodeWithText("主色 · 色值").performScrollTo().performTextReplacement("#000000")
            compose.onNodeWithText("保存并应用").assertIsNotEnabled()
            compose.onNodeWithText("导出主题").assertIsNotEnabled()
            compose.onNodeWithText("主色 · 色值").performTextReplacement("#AAF0FF")
            click("布局与素材")
            val layout = DetailLayout.entries.first { it != before.detailLayout }
            click(layout.title)
            compose.onNodeWithText(layout.title).assertIsSelected()
            compose.onAllNodesWithText("金额字体").onFirst().performScrollTo()
            click("居中")
            compose.onNodeWithText("居中").assertIsSelected()
            click("撤销")
            compose.onNodeWithText("皮肤插画").assertIsSelected()
            click("重做")
            compose.onNodeWithText("居中").assertIsSelected()
            click("全页预览")
            compose.onNodeWithText("街角咖啡").assertExists()
            compose.onNodeWithText("返回编辑").performClick()
            assertFalse(Appearance(app).useCustomTheme)
            assertEquals(before.detailLayout, Appearance(app).detailLayout)
            compose.onNodeWithText("保存并应用").performClick()
            val saved = Appearance(app)
            assertTrue(saved.useCustomTheme)
            assertEquals(BannerLayout.CENTER, saved.design!!.home.layout)
            assertEquals(1, saved.library().size)
            assertEquals("#AAF0FF", saved.customTheme!!.dark[ThemeRole.PRIMARY])
            assertEquals(before.mode, saved.mode)
            assertEquals(before.skin, saved.skin)
            assertEquals(layout, saved.detailLayout)
            click("恢复默认配色")
            assertFalse(Appearance(app).useCustomTheme)
            assertEquals(before.detailLayout, Appearance(app).detailLayout)
            assertEquals(saved.customTheme, Appearance(app).customTheme)
        } finally {
            val edit = prefs.edit().putString("custom_theme", previous).putStringSet("theme_library", themes)
            if (enabled == null) edit.remove("use_custom_theme") else edit.putBoolean("use_custom_theme", enabled)
            edit.apply()
        }
    }

    @Test fun sharedImagesSurviveLibraryCleanupAndRemainBounded() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(app.cacheDir, "theme-test-" + java.util.UUID.randomUUID())
        val context = object : ContextWrapper(app) {
            override fun getFilesDir() = File(dir, "saved")
            override fun getCacheDir() = File(dir, "drafts")
        }
        try {
            val assets = ThemeAssets(context)
            val bitmap = Bitmap.createBitmap(1600, 800, Bitmap.Config.ARGB_8888)
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            val id = assets.prepare(Artwork.LIGHT_CARD, out.toByteArray())
            assertEquals(id, assets.prepare(Artwork.DARK_CARD, out.toByteArray()))
            assets.install(HomeStyle(assets = mapOf(Artwork.LIGHT_CARD to id)))
            context.cacheDir.deleteRecursively()
            assets.prune(setOf(id))
            assertTrue(assets.bytes(id).isNotEmpty())
            val decoded = requireNotNull(assets.bitmap(id))
            assertTrue(decoded.width <= 1080 && decoded.height <= 600)
            assertSame(decoded, assets.bitmap(id))
            assertTrue(runCatching { assets.prepare(Artwork.DARK_PAGE, byteArrayOf(1, 2)) }.isFailure)
            assets.prune(emptySet())
            assertTrue(runCatching { assets.bytes(id) }.isFailure)
        } finally {
            dir.deleteRecursively()
        }
    }
}
