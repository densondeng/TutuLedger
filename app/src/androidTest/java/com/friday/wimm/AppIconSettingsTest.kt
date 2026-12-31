package com.friday.wimm

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.friday.wimm.ui.settings.AppIcon
import com.friday.wimm.ui.settings.AppIconManager
import com.friday.wimm.ui.settings.SettingsScreen
import com.friday.wimm.ui.theme.WhereIsMyMoneyTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AppIconSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun allSixIconsCanBecomeTheOnlyLauncherAndSurviveManagerRecreation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = AppIconManager(context)
        val previous = manager.currentIcon()
        try {
            for (icon in AppIcon.entries) {
                manager.select(icon)
                assertEquals(icon, AppIconManager(context).currentIcon())
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setPackage(context.packageName)
                val launchers = context.packageManager.queryIntentActivities(intent, 0)
                assertEquals(1, launchers.size)
                assertEquals("${MainActivity::class.java.name}Icon${icon.name}", launchers.single().activityInfo.name)
                assertEquals(MainActivity::class.java.name, launchers.single().activityInfo.targetActivity)
                assertEquals(context.getString(R.string.app_name),
                    launchers.single().loadLabel(context.packageManager).toString())
            }
        } finally {
            manager.select(previous)
        }
    }

    @Test fun settingsPreviewsSixOptionsAndAppliesOnlyAfterConfirmation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = AppIconManager(context)
        val previous = manager.currentIcon()
        try {
            manager.select(AppIcon.E)
            compose.setContent { WhereIsMyMoneyTheme { SettingsScreen() } }
            compose.onNodeWithText("应用图标").performScrollTo().performClick()
            AppIcon.entries.forEach { compose.onNodeWithText("${it.name} · ${it.title}").assertExists() }
            compose.onNodeWithText("正在使用此图标").performScrollTo().assertIsNotEnabled()
            compose.onNodeWithText("D · 小狗厨师").performScrollTo().performClick()
            assertEquals(AppIcon.E, manager.currentIcon())
            compose.onNodeWithText("使用 D · 小狗厨师").performScrollTo().performClick()
            compose.runOnIdle { assertEquals(AppIcon.D, manager.currentIcon()) }
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithText("应用图标").performScrollTo().performClick()
            compose.onNodeWithText("当前使用 D · 小狗厨师").assertIsDisplayed()
            compose.onNodeWithText("E · 兔耳小狗").performScrollTo().performClick()
            compose.onNodeWithText("使用 E · 兔耳小狗").performScrollTo().performClick()
            compose.runOnIdle { assertEquals(AppIcon.E, manager.currentIcon()) }
        } finally {
            manager.select(previous)
        }
    }
}
