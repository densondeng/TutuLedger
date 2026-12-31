package com.friday.wimm

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.friday.wimm.data.model.Transaction
import com.friday.wimm.ui.settings.SettingsScreen
import com.friday.wimm.ui.theme.*
import com.friday.wimm.ui.transaction.TransactionEditor
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DetailLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun preferencesAndEditingAcrossLayouts() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as MyApplication
        val prefs = app.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE)
        val previous = prefs.all
        val editing = mutableStateOf(false)
        val tx = Transaction(id = Long.MAX_VALUE, amount = 21.9, merchant = "南街小馆 · 科技园店", source = "wechat",
            categoryId = app.databaseHelper.getAllCategories().first { it.name == "食品" }.id,
            timestamp = 1767225600000L, transactionNo = "4200123456789012345678901234", note = "工作日午餐")
        fun click(text: String) {
            compose.onNodeWithText(text).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        }
        try {
            prefs.edit().putString("skin", "ORBIT").putBoolean("use_custom_theme", false).apply()
            assertEquals(Skin.PINE, Appearance(app).skin)
            compose.setContent {
                WhereIsMyMoneyTheme {
                    if (editing.value) TransactionEditor(tx, onDismiss = { editing.value = false }, onChanged = { error("意外保存") })
                    else SettingsScreen()
                }
            }
            click("外观与主题")
            compose.onNodeWithText("星轨").assertDoesNotExist()
            val combinations = listOf("白天", "黑夜").flatMap { mode -> Skin.entries.map { mode to it } }
            for ((mode, skin) in combinations) {
                val layout = skin.detailLayout
                click(skin.title)
                click(mode)
                compose.onNodeWithText(skin.title).assertIsSelected()
                val saved = Appearance(app)
                assertEquals(layout, saved.detailLayout)
                assertEquals(skin, saved.skin)
                assertEquals(mode, saved.mode.title)
                compose.runOnIdle { editing.value = true }
                compose.onNodeWithText("交易详情").assertExists()
                compose.waitUntil(10000) { compose.onAllNodesWithText("食品").fetchSemanticsNodes().isNotEmpty() }
                if (layout == DetailLayout.QUICK) {
                    click("交通")
                    compose.onNode(hasText("交通") and isSelected()).assertExists()
                    click("全部")
                } else {
                    if (layout == DetailLayout.RECEIPT) compose.onNodeWithText("交易凭证").assertExists()
                    click("单笔分类")
                }
                click("医疗")
                compose.onNodeWithText("医疗").assertExists()
                click("支出")
                click("收入")
                click("+¥21.90")
                compose.onNode(hasSetTextAction()).performTextReplacement("32.20")
                compose.onNodeWithText("确定").performSemanticsAction(SemanticsActions.OnClick)
                compose.onNodeWithText("+¥32.20").assertExists()
                compose.onNodeWithText("取消").performSemanticsAction(SemanticsActions.OnClick)
                compose.onNodeWithText("交易详情").assertDoesNotExist()
                click("外观与主题")
                compose.onNodeWithText(skin.title).assertIsSelected()
            }
        } finally {
            prefs.edit().apply {
                for (key in listOf("skin", "mode")) putString(key, previous[key] as? String)
                val enabled = previous["use_custom_theme"] as? Boolean
                if (enabled == null) remove("use_custom_theme") else putBoolean("use_custom_theme", enabled)
            }.apply()
        }
    }
}
