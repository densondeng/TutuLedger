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

    @Test fun homeCardsCanBeSelectedAndHiddenWithoutDeletingThem() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as MyApplication
        val prefs = app.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE)
        val done = prefs.getBoolean("permissions_done", false)
        val selected = prefs.getLong("selected_card_id", -1)
        val hidden = prefs.getStringSet("hidden_home_cards", null)
        val cards = app.cardRepository
        val existing = cards.getAllCards()
        val first = cards.insertCard(Card(name = "测试日常", startTime = 0))
        val second = cards.insertCard(Card(name = "测试出差", startTime = System.currentTimeMillis()))
        fun waitFor(matcher: SemanticsMatcher) {
            compose.waitUntil(10000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        }
        try {
            prefs.edit().putBoolean("permissions_done", true).putLong("selected_card_id", first)
                .putStringSet("hidden_home_cards", existing.map { it.id.toString() }.toSet()).apply()
            compose.setContent { WhereIsMyMoneyTheme { AppNavigation() } }
            waitFor(hasText("测试日常") and isSelected())
            val month = hasText("月支出 · ", substring = true)
            val banner = compose.onNode(month).getUnclippedBoundsInRoot()
            val record = compose.onNodeWithText("记一笔").getUnclippedBoundsInRoot()
            val card = compose.onNode(hasText("测试日常") and isSelected()).getUnclippedBoundsInRoot()
            org.junit.Assert.assertTrue(banner.bottom < record.top && record.bottom < card.top)
            compose.onNodeWithText("累计支出", substring = true).assertDoesNotExist()
            compose.onNode(hasText("测试出差") and isNotSelected()).performClick()
            waitFor(hasText("测试出差") and isSelected())
            compose.onNode(hasText("测试出差") and isSelected()).assertIsDisplayed()
            compose.onNodeWithText("卡片管理").performClick()
            val toggle = hasContentDescription("测试出差首页显示")
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(toggle)
            compose.onNode(toggle).assertIsOn().performClick()
            compose.onNode(toggle).assertIsOff()
            compose.onNodeWithContentDescription("返回").performClick()
            waitFor(hasText("我的卡片"))
            compose.onNodeWithText("测试出差", substring = true).assertDoesNotExist()
            compose.onNodeWithContentDescription("选择账单范围").performClick()
            compose.onNode(hasText("测试日常") and hasAnyAncestor(isDialog())).assertIsDisplayed()
            org.junit.Assert.assertNotNull(cards.getCard(second))
            org.junit.Assert.assertTrue(second.toString() in prefs.getStringSet("hidden_home_cards", null).orEmpty())
        } finally {
            cards.deleteCard(second)
            cards.deleteCard(first)
            prefs.edit().putBoolean("permissions_done", done).putLong("selected_card_id", selected)
                .putStringSet("hidden_home_cards", hidden).apply()
        }
    }

    @Test fun allCardsCanBeHiddenAndRestoredFromHome() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as MyApplication
        val prefs = app.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE)
        val done = prefs.getBoolean("permissions_done", false)
        val selected = prefs.getLong("selected_card_id", -1)
        val hidden = prefs.getStringSet("hidden_home_cards", null)
        val cards = app.cardRepository
        val id = cards.insertCard(Card(name = "最后一张测试", startTime = System.currentTimeMillis()))
        val merchant = "早餐测试${System.nanoTime()}"
        val toggle = hasContentDescription("最后一张测试首页显示")
        fun openCards() {
            compose.waitUntil(10000) { compose.onAllNodesWithText("卡片管理").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("卡片管理").performClick()
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(toggle)
        }
        try {
            if (cards.getAllCards().none { it.isGlobal }) {
                cards.insertCard(Card(name = "全局统计", startTime = 0, isGlobal = true))
            }
            val others = cards.getAllCards().filter { it.id != id }.map { it.id.toString() }.toSet()
            prefs.edit().putBoolean("permissions_done", true).putLong("selected_card_id", id)
                .putStringSet("hidden_home_cards", others).apply()
            app.databaseHelper.addManual(com.friday.wimm.data.model.manualTransaction("8", merchant, "expense",
                "cash", System.currentTimeMillis() - 86400000L, ""), null)
            compose.setContent { WhereIsMyMoneyTheme { AppNavigation() } }
            openCards()
            compose.onNode(toggle).assertIsOn().performClick()
            compose.onNode(toggle).assertIsOff()
            compose.onNodeWithContentDescription("返回").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("最近交易").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("我的卡片").assertDoesNotExist()
            compose.onNodeWithText("记一笔").assertIsDisplayed()
            compose.onNodeWithText("月支出 · ", substring = true).assertIsDisplayed()
            compose.onNode(hasText(merchant) and hasText("食品")).assertExists()
            compose.onNodeWithText("1 笔").assertDoesNotExist()
            openCards()
            compose.onNode(toggle).assertIsOff().performClick()
            compose.onNodeWithContentDescription("返回").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("我的卡片").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("最后一张测试").assertIsSelected()
            compose.onNodeWithText(merchant).assertDoesNotExist()
        } finally {
            cards.deleteCard(id)
            app.databaseHelper.getTransactionsByMerchant(merchant).forEach { app.databaseHelper.deleteTransaction(it.id) }
            prefs.edit().putBoolean("permissions_done", done).putLong("selected_card_id", selected)
                .putStringSet("hidden_home_cards", hidden).apply()
        }
    }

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
            waitFor(hasText("我的卡片"))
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
        val total = hasText("我的卡片")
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
