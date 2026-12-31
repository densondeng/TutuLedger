package com.friday.wimm

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.friday.wimm.data.model.Card
import com.friday.wimm.ui.navigation.AppNavigation
import com.friday.wimm.ui.theme.WhereIsMyMoneyTheme
import java.time.YearMonth
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun homeRecordsManualIncomeAndExpenseAndStatsRefreshes() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as MyApplication
        val prefs = app.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE)
        val permissionsDone = prefs.getBoolean("permissions_done", false)
        val selected = prefs.getLong("selected_card_id", -1)
        val merchant = "手动测试${System.nanoTime()}"
        try {
            prefs.edit().putBoolean("permissions_done", true).putLong("selected_card_id", -1).apply()
            compose.setContent { WhereIsMyMoneyTheme { AppNavigation() } }
            compose.waitUntil(10000) { compose.onAllNodesWithText("记一笔").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("统计").performClick()
            compose.onNodeWithText("手动记账").performClick()
            fun waitForReport() {
                compose.waitUntil(10000) {
                    compose.onAllNodesWithText("收入 · ", substring = true).fetchSemanticsNodes().isNotEmpty() &&
                        compose.onAllNodesWithContentDescription("正在刷新").fetchSemanticsNodes().isEmpty()
                }
            }
            waitForReport()
            compose.onNodeWithText("首页").performClick()
            for ((index, direction) in listOf("支出", "收入").withIndex()) {
                compose.onNodeWithText("记一笔").performClick()
                compose.onNode(hasText(direction) and hasAnyAncestor(isDialog())).performClick()
                compose.onNode(hasText("金额（元）") and hasSetTextAction()).performTextInput("12.34")
                compose.onNode(hasText("商户或对方（选填）") and hasSetTextAction()).performTextInput(merchant)
                compose.onNodeWithText("保存").performClick()
                compose.waitUntil(10000) {
                    compose.onAllNodesWithText("保存").fetchSemanticsNodes().isEmpty() &&
                        app.databaseHelper.getTransactionsByMerchant(merchant).size == index + 1
                }
            }
            val rows = app.databaseHelper.getTransactionsByMerchant(merchant)
            org.junit.Assert.assertEquals(setOf("expense", "income"), rows.map { it.type }.toSet())
            org.junit.Assert.assertTrue(rows.all { it.amount == 12.34 && it.dataSource == "manual" })
            compose.onNodeWithText("统计").performClick()
            val now = YearMonth.now()
            val expected = com.friday.wimm.ui.stats.loadAnnualReport(app.databaseHelper, now.year,
                java.time.LocalDate.now(), java.time.ZoneId.systemDefault()).report(now, com.friday.wimm.ui.stats.BillSource.MANUAL)
            compose.waitUntil(10000) {
                compose.onAllNodesWithText("收入 · ${expected.incomeCount} 笔").fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodesWithText("支出 · ${expected.expenseCount} 笔").fetchSemanticsNodes().isNotEmpty()
            }
        } finally {
            app.databaseHelper.getTransactionsByMerchant(merchant).forEach { app.databaseHelper.deleteTransaction(it.id) }
            prefs.edit().putBoolean("permissions_done", permissionsDone).putLong("selected_card_id", selected).apply()
        }
    }

    @Test fun tabsKeepTheSelectedMonthAcrossOtherTabsAndCardDetails() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as MyApplication
        val prefs = app.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE)
        val permissionsDone = prefs.getBoolean("permissions_done", false)
        val card = Card(name = "往返测试", startTime = System.currentTimeMillis())
        val id = app.cardRepository.insertCard(card)
        val previous = YearMonth.now().minusMonths(1)
        val label = "${previous.year} 年 ${previous.monthValue} 月"
        fun waitFor(matcher: SemanticsMatcher) {
            compose.waitUntil(10000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        }
        try {
            prefs.edit().putBoolean("permissions_done", true).apply()
            compose.setContent { WhereIsMyMoneyTheme { AppNavigation() } }
            waitFor(hasText("累计支出", substring = true))
            compose.onNodeWithText("统计").performClick()
            waitFor(hasContentDescription("上个月"))
            compose.onNodeWithContentDescription("上个月").performClick()
            waitFor(hasText(label))
            val initial = compose.onNodeWithText(label).assertIsDisplayed().fetchSemanticsNode().id
            compose.onNodeWithText("设置").performClick()
            compose.onNodeWithText("外观与主题").assertIsDisplayed()
            compose.onNodeWithText("首页").performClick()
            compose.onNodeWithText("统计").performClick()
            org.junit.Assert.assertEquals(initial, compose.onNodeWithText(label).assertIsDisplayed().fetchSemanticsNode().id)
            compose.onNodeWithText("首页").performClick()
            compose.onNodeWithContentDescription("选择账单范围").performClick()
            compose.onNodeWithText("卡片管理").performClick()
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(card.name))
            compose.onNodeWithText(card.name).performClick()
            waitFor(hasText("统计概览"))
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithText("卡片管理").assertIsDisplayed()
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithText("统计").performClick()
            waitFor(hasText(label))
            compose.onNodeWithText(label).assertIsDisplayed().performClick()
            compose.onNodeWithText("选择年月").assertIsDisplayed()
            compose.onNodeWithText("${previous.monthValue} 月").performClick()
            compose.onNodeWithText("自定义").performClick()
            compose.onNodeWithText("应用").performClick()
            val range = "${previous.atDay(1)} 至 ${previous.atEndOfMonth()} · ${previous.lengthOfMonth()} 天"
            compose.onNodeWithText(range).assertIsDisplayed()
            compose.onNodeWithText("首页").performClick()
            compose.onNodeWithText("统计").performClick()
            compose.onNodeWithText(range).assertIsDisplayed()
            compose.onNodeWithText("本月").performClick()
            compose.onNodeWithContentDescription("下个月").assertIsNotEnabled()
        } finally {
            app.cardRepository.deleteCard(id)
            prefs.edit().putBoolean("permissions_done", permissionsDone).apply()
        }
    }

    @Test fun homeStaysReadyOnStatsTabAndRefreshesWhenSelectedCardIsDeleted() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as MyApplication
        val prefs = app.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE)
        val permissionsDone = prefs.getBoolean("permissions_done", false)
        val selected = prefs.getLong("selected_card_id", -1)
        val card = Card(name = "切页测试", startTime = System.currentTimeMillis())
        val id = app.cardRepository.insertCard(card)
        val total = hasText("累计支出", substring = true)
        try {
            prefs.edit().putBoolean("permissions_done", true).putLong("selected_card_id", id).apply()
            compose.setContent { WhereIsMyMoneyTheme { AppNavigation() } }
            compose.waitUntil(10000) { compose.onAllNodes(total).fetchSemanticsNodes().isNotEmpty() }
            val home = compose.onNode(total).assertIsDisplayed().fetchSemanticsNode().id
            compose.onNodeWithText("统计").performClick()
            compose.onNodeWithText("消费统计").assertIsDisplayed()
            compose.onNode(total).assertExists()
            compose.onNodeWithText("首页").performClick()
            compose.onNode(total).assertIsDisplayed()
            org.junit.Assert.assertEquals(home, compose.onNode(total).fetchSemanticsNode().id)

            compose.onNodeWithText("统计").performClick()
            app.cardRepository.deleteCard(id)
            compose.waitUntil(10000) {
                compose.onAllNodesWithText(card.name).fetchSemanticsNodes().isEmpty() &&
                    compose.onAllNodes(total).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("首页").performClick()
            compose.onNode(total).assertIsDisplayed()
            compose.onNodeWithText(card.name).assertDoesNotExist()
        } finally {
            if (app.cardRepository.getCard(id) != null) app.cardRepository.deleteCard(id)
            prefs.edit().putBoolean("permissions_done", permissionsDone).putLong("selected_card_id", selected).apply()
        }
    }
}
