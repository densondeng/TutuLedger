package com.friday.wimm

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.friday.wimm.data.model.CategoryRule
import com.friday.wimm.data.model.RuleKind
import com.friday.wimm.ui.settings.SettingsScreen
import com.friday.wimm.ui.theme.WhereIsMyMoneyTheme
import org.junit.Rule
import org.junit.Test

class CategoryRuleScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun addModifyAndRemoveKeywordFromSettings() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as MyApplication
        val db = app.databaseHelper
        val term = "样例" + java.util.UUID.randomUUID().toString().take(6)
        fun click(label: String) {
            compose.onNodeWithText(label).performScrollTo().performClick()
        }
        try {
            compose.setContent { WhereIsMyMoneyTheme { SettingsScreen() } }
            click("账单管理")
            click("自动分类规则")
            compose.waitUntil(8000) { compose.onAllNodes(hasText("新增") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("导入").assertIsDisplayed()
            compose.onNodeWithText("导出").assertIsDisplayed()
            compose.onNode(hasSetTextAction()).performTextInput(term)
            click("新增")
            compose.onNodeWithText("商户名包含的关键词").performTextInput(term)
            click("食品")
            compose.onNodeWithText("保存").assertIsDisplayed().performClick()
            compose.waitUntil(5000) { db.categoryRules().keywords[term] == "食品" }
            compose.waitUntil(5000) { compose.onAllNodesWithContentDescription("删除$term").fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(hasText(term) and hasClickAction() and !hasSetTextAction()).performClick()
            click("交通")
            compose.onNodeWithText("保存").assertIsDisplayed().performClick()
            compose.waitUntil(5000) { db.categoryRules().keywords[term] == "交通" }
            compose.onNodeWithContentDescription("删除$term").performClick()
            compose.onNodeWithText("删除").assertIsDisplayed().performClick()
            compose.waitUntil(5000) { term !in db.categoryRules().keywords }
        } finally {
            db.categoryRules().keywords[term]?.let { db.saveRules(emptyList(), CategoryRule(RuleKind.KEYWORD, term, it)) }
        }
    }
}
