package com.friday.wimm

import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.friday.wimm.data.database.DatabaseHelper
import com.friday.wimm.data.model.Card
import com.friday.wimm.data.model.CardCategory
import com.friday.wimm.data.model.Category
import com.friday.wimm.data.model.CategoryRule
import com.friday.wimm.data.model.RuleKind
import com.friday.wimm.data.model.Transaction
import com.friday.wimm.data.model.chainKeywords
import com.friday.wimm.data.model.defaultCategories
import com.friday.wimm.data.model.defaultKeywords
import com.friday.wimm.data.repository.CardRepository
import com.friday.wimm.data.model.manualTransaction
import com.friday.wimm.ui.stats.ReportPeriod
import com.friday.wimm.ui.stats.loadRangeReport
import com.friday.wimm.ui.stats.BillSource
import com.friday.wimm.ui.stats.loadAnnualReport
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CategoryIntegrationTest {
    private fun isolatedContext(file: java.io.File): ContextWrapper {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        return object : ContextWrapper(app) {
            override fun getDatabasePath(name: String) = file
            override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?,
                errorHandler: DatabaseErrorHandler?): SQLiteDatabase =
                SQLiteDatabase.openDatabase(file.path, factory, SQLiteDatabase.CREATE_IF_NECESSARY, errorHandler)
        }
    }

    @Test fun manualEntriesRefreshBothReportsAndUseLocalCalendarBoundaries() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val file = app.cacheDir.resolve("manual-${java.util.UUID.randomUUID()}.db")
        val zone = ZoneId.of("America/New_York")
        val day = LocalDate.of(2024, 3, 10)
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val next = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        try {
            DatabaseHelper(isolatedContext(file)).use { db ->
                val row = manualTransaction("1.23", "早餐", "expense", "cash", start, "两份")
                val before = db.changes.value
                db.addManual(row.copy(timestamp = start - 1), null)
                repeat(2) { db.addManual(row, "外食") }
                db.addManual(manualTransaction("8", "", "income", "bank", next - 1, ""), null)
                db.addManual(row.copy(timestamp = next), null)
                assertEquals(before + 5, db.changes.value)
                assertEquals(5, db.getAllTransactions().size)
                val report = loadRangeReport(db, ReportPeriod(day, day), zone).report(BillSource.MANUAL)
                assertEquals(246L, report.expense)
                assertEquals(800L, report.income)
                assertEquals("外食", report.categories.single().name)
                assertEquals("现金", report.channels.single().name)
                val month = loadAnnualReport(db, day.year, day, zone).report(YearMonth.from(day), BillSource.MANUAL)
                assertEquals(369L, month.expense)
                val home = CardRepository(db).home(Card(name = "当天", startTime = start, endTime = next - 1), day, zone)
                assertEquals(2.46, home.stats.totalExpense, 0.0)
                assertEquals(8.0, home.stats.totalIncome, 0.0)
            }
        } finally {
            SQLiteDatabase.deleteDatabase(file)
        }
    }

    @Test fun summariesUseLocalDatesAndExactCentsAfterIndexUpgrade() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val file = app.cacheDir.resolve("totals-${java.util.UUID.randomUUID()}.db")
        val context = isolatedContext(file)
        val date = LocalDate.of(2026, 2, 10)
        val zone = ZoneId.of("Asia/Shanghai")
        val start = date.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val tomorrow = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        try {
            DatabaseHelper(context).use { helper ->
                val db = helper.writableDatabase
                fun insert(time: Long, cents: Long, origin: String, type: String = "expense") {
                    db.execSQL("""INSERT INTO transactions(amountCents, merchant, source, timestamp, type, dataSource, note)
                        VALUES (?, '蜜雪冰城南门店', 'alipay', ?, ?, ?, '备注')""", arrayOf(cents, time, type, origin))
                }
                insert(start - 1, 500, "notification")
                insert(start, 10, "accessibility")
                insert(start + 1, 20, "file")
                insert(start + 2, 0, "accessibility")
                insert(tomorrow - 1, 1234, "ocr", "income")
                insert(tomorrow, 9000, "file")
                db.execSQL("DROP INDEX idx_transactions_pending")
                db.version = 11
            }
            DatabaseHelper(context).use { db ->
                val cards = CardRepository(db)
                val global = Card(name = "全局", isGlobal = true, startTime = tomorrow)
                val slice = Card(name = "区间", startTime = start, endTime = start + 1)
                val empty = Card(name = "明天", startTime = tomorrow)
                val visible = listOf(global, slice, empty)
                val summary = cards.home(global, date, zone, visible)
                assertEquals(0.30, summary.amounts.getValue(slice).expense, 0.0)
                assertEquals(0.0, summary.amounts.getValue(empty).expense, 0.0)
                assertEquals("食品", summary.stats.merchantSummaries.single().category(null))
                assertEquals("备注", summary.pending.single().note)
                assertEquals(listOf(500L, 30L), summary.stats.months)
                assertEquals(2, summary.stats.monthExpenseCount)
                assertEquals(1234L, summary.stats.monthIncome)
                assertEquals(5.30, summary.stats.totalExpense, 0.0)
                assertEquals(tomorrow - 1, summary.stats.merchantSummaries.single().lastTimestamp)
                val range = cards.home(slice, date, zone, visible, summary)
                assertEquals(12.34, range.amounts.getValue(global).income, 0.0)
                assertEquals(summary.overview, range.overview)
                val noTransactions = cards.home(empty, date, zone, listOf(empty))
                assertEquals(0.0, noTransactions.stats.totalExpense, 0.0)
                assertEquals(listOf(500L, 30L), noTransactions.overview.months)
                assertEquals(1234L, noTransactions.overview.income)
                assertEquals(2, noTransactions.overview.expenseCount)
                assertEquals(0.30, range.stats.totalExpense, 0.0)
                assertEquals(0, range.stats.incomeCount)
                assertTrue(range.pending.isEmpty())
                val annual = loadAnnualReport(db, date.year, date, zone)
                assertTrue(annual.hasLegacyBills)
                val month = YearMonth.from(date)
                val report = annual.report(month, BillSource.ALL)
                assertEquals(summary.stats.months, report.months)
                assertEquals(0L, report.previousExpense)
                assertEquals("食品", report.categories.single().name)
                assertEquals("支付宝", report.channels.single().name)
                assertEquals(20L, report.largest?.cents)
                assertEquals(1234L, report.income)
                assertEquals(10L, annual.report(month, BillSource.ACCESSIBILITY).expense)
                assertEquals(500L, annual.report(month.minusMonths(1), BillSource.NOTIFICATION).expense)
                assertEquals(report, annual.report(month, BillSource.ALL))
                db.readableDatabase.rawQuery("SELECT name FROM sqlite_master WHERE name='idx_transactions_pending'", null)
                    .use { assertTrue(it.moveToFirst()) }
            }
        } finally {
            SQLiteDatabase.deleteDatabase(file)
        }
    }

    @Test fun pageRereadsAndLateOcrOnlyEnrichTheOriginalTransaction() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val file = app.cacheDir.resolve("payments-${java.util.UUID.randomUUID()}.db")
        try {
            DatabaseHelper(isolatedContext(file)).use { db ->
                assertEquals(file.path, db.writableDatabase.path)
                val row = Transaction(amount = 2.90, merchant = "未知支出", source = "alipay",
                    timestamp = 1767225600000L, transactionNo = "page_a", dataSource = "accessibility")
                val first = db.insertTransactionDeduplicated(row, "page_a")
                val saved = row.copy(id = first.id)
                assertTrue(db.fillMissingMerchant(saved, "示例零食店"))
                assertFalse(db.fillMissingMerchant(saved, "第二个名字"))
                val click = row.copy(timestamp = row.timestamp + 7000, merchant = "示例零食店", transactionNo = "page_b")
                assertEquals(first.id, db.insertTransactionDeduplicated(click, "page_b", manual = true).id)
                assertEquals("示例零食店", db.getAllTransactions().single().merchant)
                assertTrue(db.insertTransactionDeduplicated(click.copy(transactionNo = "page_c"), "page_c").inserted)
                assertTrue(db.insertTransactionDeduplicated(click.copy(merchant = "另一家店", transactionNo = "page_d"),
                    "page_d", manual = true).inserted)
                db.deleteTransaction(first.id)
                assertFalse(db.fillMissingMerchant(saved, "示例零食店"))
                assertEquals(2, db.getAllTransactions().size)
            }
        } finally {
            SQLiteDatabase.deleteDatabase(file)
        }
    }

    @Test fun oldNotificationBillsStayEditableAndSeparateFromNewPayments() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val file = app.cacheDir.resolve("legacy-${java.util.UUID.randomUUID()}.db")
        try {
            DatabaseHelper(isolatedContext(file)).use { db ->
                val page = Transaction(amount = 12.0, merchant = "早市", source = "wechat",
                    timestamp = 1731111111000L, dataSource = "accessibility", transactionNo = "page_a")
                db.writableDatabase.execSQL("""INSERT INTO transactions
                    (amountCents, merchant, source, timestamp, type, dataSource, transactionNo)
                    VALUES (1200, '未知支出', 'wechat', 1731111110000, 'expense', 'notification', 'notify_old')""")
                val old = db.getAllTransactions().single()
                assertTrue(db.insertTransactionDeduplicated(page, "page_a").inserted)
                assertEquals(old, db.getAllTransactions().single { it.id == old.id })
                db.updateTransaction(old, old.copy(merchant = "便利店"), "日常用品")
                assertEquals("便利店", db.getAllTransactions().single { it.id == old.id }.merchant)
                assertEquals(2, db.getAllTransactions().size)
                assertFalse(db.insertTransactionDeduplicated(page, "page_a").inserted)
            }
        } finally {
            SQLiteDatabase.deleteDatabase(file)
        }
    }

    @Test fun manualChoicesPersistAcrossRestartsAndOnlySuccessfulSavesTeachRules() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val file = app.cacheDir.resolve("merchant-${java.util.UUID.randomUUID()}.db")
        val isolated = isolatedContext(file)
        val row = Transaction(amount = 2.9, merchant = "示例零食店", source = "alipay",
            timestamp = 1731111111000L, dataSource = "ocr")
        try {
            DatabaseHelper(isolated).use { db ->
                db.importReceipt(row, null)
                val first = db.getAllTransactions().single()
                assertTrue(db.merchantLabels().isEmpty())
                assertEquals("食品", db.categoryRules().categoryFor(first, emptyMap()))
                db.updateTransaction(first, first.copy(note = "礼物"), "送礼")
                assertThrows(IllegalArgumentException::class.java) { db.importReceipt(row, "交通") }
                assertThrows(IllegalStateException::class.java) { db.updateTransaction(first, first, "交通") }
                assertEquals("送礼", db.merchantLabels()[row.merchant])
                db.importReceipt(row.copy(merchant = "未知支出"), "食品")
                assertFalse("未知支出" in db.merchantLabels())
            }
            DatabaseHelper(isolated).use { db ->
                val next = row.copy(timestamp = row.timestamp + 60000, dataSource = "accessibility", source = "wechat")
                assertTrue(db.insertTransactionDeduplicated(next).inserted)
                val saved = db.getAllTransactions().single { it.source == "wechat" }
                assertEquals("送礼", db.categoryRules().categoryFor(saved, emptyMap()))
                db.updateTransaction(saved, saved.copy(merchant = "茶馆"), "娱乐")
                assertEquals("娱乐", db.merchantLabels()["茶馆"])
                assertEquals("送礼", db.merchantLabels()[row.merchant])
            }
        } finally {
            SQLiteDatabase.deleteDatabase(file)
        }
    }

    @Test fun chainUpgradeOnlyAddsNewKeywordsOnce() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val file = app.cacheDir.resolve("chains-${java.util.UUID.randomUUID()}.db")
        val isolated = isolatedContext(file)
        val ice = CategoryRule(RuleKind.KEYWORD, "蜜雪冰城", "饮料")
        val crab = CategoryRule(RuleKind.KEYWORD, "胖哥俩", "食品")
        try {
            DatabaseHelper(isolated).use { db ->
                assertEquals(defaultKeywords, db.categoryRules().keywords)
                val store = db.writableDatabase
                store.beginTransaction()
                try {
                    for (term in chainKeywords.keys + "茶") {
                        store.delete("keyword_categories", "keyword = ?", arrayOf(term))
                    }
                    store.version = 10
                    store.setTransactionSuccessful()
                } finally {
                    store.endTransaction()
                }
                db.saveRules(listOf(ice, ice.copy(term = "奶茶"), ice.copy(term = "mixue"),
                    CategoryRule(RuleKind.MERCHANT, "胖哥俩东门店", "聚餐")), merging = true)
                db.deleteCategory(db.getAllCategories().single { it.name == "服饰" })
            }
            DatabaseHelper(isolated).use { db ->
                val rules = db.categoryRules()
                assertEquals("食品", rules.keywordCategory("胖哥俩肉蟹煲"))
                assertEquals("聚餐", rules.merchants["胖哥俩东门店"])
                assertEquals("饮料", rules.keywordCategory("蜜雪冰城（东门）"))
                assertEquals("饮料", rules.keywordCategory("MIXUE"))
                assertEquals("饮料", rules.keywordCategory("奶茶"))
                assertFalse("茶" in rules.keywords)
                assertFalse("海澜之家" in rules.keywords)
                db.saveRules(emptyList(), crab)
            }
            DatabaseHelper(isolated).use { db ->
                assertFalse("胖哥俩" in db.categoryRules().keywords)
            }
        } finally {
            SQLiteDatabase.deleteDatabase(file)
        }
    }

    @Test fun upgradeEditMergeAndDeleteRulesWithoutRecreatingRemovedCategories() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val file = app.cacheDir.resolve("rules-${java.util.UUID.randomUUID()}.db")
        val isolated = isolatedContext(file)
        try {
            DatabaseHelper(isolated).use { db ->
                db.deleteCategory(db.getAllCategories().single { it.name == "购物" })
                db.writableDatabase.execSQL("DROP TABLE keyword_categories")
                db.writableDatabase.version = 9
            }
            val tea = CategoryRule(RuleKind.KEYWORD, "奶茶", "饮料")
            DatabaseHelper(isolated).use { db ->
                assertNull(db.categoryRules().keywordCategory("商场"))
                assertEquals("食品", db.categoryRules().keywordCategory("奶茶"))
                db.saveRules(listOf(tea, CategoryRule(RuleKind.MERCHANT, "茶店", "聚会")), merging = true)
                assertEquals("饮料", db.categoryRules().keywordCategory("奶茶"))
                assertEquals("聚会", db.merchantLabels()["茶店"])
                assertThrows(IllegalArgumentException::class.java) {
                    db.saveRules(listOf(tea.copy(term = "茶")), original = tea)
                }
                assertEquals("饮料", db.categoryRules().keywordCategory("奶茶"))
                val renamed = tea.copy(term = "鲜奶")
                db.saveRules(listOf(renamed), original = tea)
                assertEquals("食品", db.categoryRules().keywordCategory("奶茶"))
                assertEquals("饮料", db.categoryRules().keywordCategory("鲜奶"))
                db.saveRules(emptyList(), original = renamed)
            }
            DatabaseHelper(isolated).use { db ->
                assertNull(db.categoryRules().keywordCategory("鲜奶"))
                assertFalse("奶茶" in db.categoryRules().keywords)
                assertTrue(db.getAllCategories().none { it.name == "购物" })
            }
        } finally {
            SQLiteDatabase.deleteDatabase(file)
        }
    }

    @Test fun migratePreserveOverridesAndDeleteWithoutLosingBills() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val file = app.cacheDir.resolve("categories-${java.util.UUID.randomUUID()}.db")
        val isolated = isolatedContext(file)
        try {
            DatabaseHelper(isolated).use { helper ->
                assertEquals(file.path, helper.writableDatabase.path)
                assertEquals(defaultCategories.map { it.name }, helper.getAllCategories().map { it.name })
                val db = helper.writableDatabase
                db.delete("categories", null, null)
                val global = helper.insertCard(Card(name = "全局", startTime = 0, isGlobal = true))
                val legacy = helper.insertCardCategory(CardCategory(cardId = global, name = "旧分类"))
                helper.setCardMerchantCategory(global, "示例餐厅", legacy)
                helper.insertCategory(Category(name = "交通", color = "#222222"))
                db.execSQL("DROP TABLE keyword_categories")
                db.version = 8
            }
            DatabaseHelper(isolated).use { helper ->
                assertEquals(17, helper.getAllCategories().size)
                assertEquals("旧分类", helper.merchantLabels()["示例餐厅"])
                val food = helper.getAllCategories().single { it.name == "食品" }
                val original = Transaction(amount = 12.30, merchant = "示例餐厅", source = "wechat",
                    timestamp = 1731111111000L, dataSource = "ocr")
                helper.importReceipt(original, "食品")
                helper.importReceipt(original.copy(timestamp = original.timestamp + 60000), null)
                val cards = CardRepository(helper)
                val global = cards.getAllCards().single()
                val groups = cards.getCardStatistics(global).categoryStatistics
                assertEquals("食品", groups.single().category.name)
                assertEquals("食品", helper.merchantLabels()["示例餐厅"])
                assertEquals("食品", helper.categoryRules().keywordCategory("示例餐厅"))
                helper.setMerchantCategory("示例餐厅", helper.getAllCategories().single { it.name == "旧分类" }.id)
                assertEquals(setOf("食品", "旧分类"), cards.getCardStatistics(global).categoryStatistics.map { it.category.name }.toSet())
                helper.setMerchantCategory("示例餐厅", food.id)
                assertEquals(24.6, cards.getCardStatistics(global).categoryStatistics.single().expenseTotal, 0.0)
                assertThrows(IllegalArgumentException::class.java) { helper.insertCategory(food.copy(name = " 食品 ")) }
                helper.deleteCategory(food)
                assertTrue(helper.merchantLabels().isEmpty())
                assertNull(helper.categoryRules().keywordCategory("示例餐厅"))
                assertEquals("未分类", cards.getCardStatistics(global).categoryStatistics.single().category.name)
                assertEquals(2, helper.getAllTransactions().size)
                assertTrue(helper.getAllTransactions().all { it.categoryId == null })
                helper.insertCategory(food.copy(name = "宠物"))
            }
            DatabaseHelper(isolated).use { helper ->
                assertFalse(helper.getAllCategories().any { it.name == "食品" })
                assertTrue(helper.getAllCategories().any { it.name == "宠物" })
            }
        } finally {
            SQLiteDatabase.deleteDatabase(file)
        }
    }
}
