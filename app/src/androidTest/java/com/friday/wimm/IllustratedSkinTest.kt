package com.friday.wimm

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.friday.wimm.ui.settings.SettingsScreen
import com.friday.wimm.ui.theme.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class IllustratedSkinTest {
    @get:Rule val compose = createComposeRule()

    @Test fun switchAndRestorePresetsWithoutChangingDetailLayout() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE)
        val previous = prefs.all
        val layout = Appearance(context).detailLayout
        fun click(title: String) = compose.onNodeWithText(title).performScrollTo().performClick()
        try {
            compose.setContent { WhereIsMyMoneyTheme { SettingsScreen() } }
            click("外观与主题")
            for (skin in listOf(Skin.PUPPIES, Skin.SPONGE)) {
                click(skin.title)
                for (mode in LedgerDisplayMode.entries) {
                    click(mode.title)
                    compose.onNodeWithText(skin.title).assertIsSelected()
                    val saved = Appearance(context)
                    assertEquals(skin, saved.skin)
                    assertEquals(mode, saved.mode)
                    assertEquals(layout, saved.detailLayout)
                    assertFalse(saved.useCustomTheme)
                }
            }
        } finally {
            prefs.edit().apply {
                for (key in listOf("skin", "mode", "detail_layout")) putString(key, previous[key] as? String)
                val enabled = previous["use_custom_theme"] as? Boolean
                if (enabled == null) remove("use_custom_theme") else putBoolean("use_custom_theme", enabled)
            }.apply()
        }
    }
}
