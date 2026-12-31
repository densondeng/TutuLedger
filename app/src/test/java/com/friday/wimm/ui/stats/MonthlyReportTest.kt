package com.friday.wimm.ui.stats

import com.friday.wimm.data.model.Transaction
import com.friday.wimm.data.model.CategoryRules
import org.junit.Assert.*
import org.junit.Test
import com.friday.wimm.data.model.toCents
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class MonthlyReportTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    private fun bill(date: String, amount: Double, type: String = "expense", origin: String = "notification",
                     merchant: String = "早餐铺", channel: String = "wechat") =
        Transaction(amount = amount, merchant = merchant, source = channel,
            timestamp = LocalDate.parse(date).atStartOfDay(zone).toInstant().toEpochMilli(),
            type = type, dataSource = origin)

    private fun report(rows: List<Transaction>, month: String = "2026-01", source: BillSource = BillSource.ALL): MonthlyReport {
        val selected = YearMonth.parse(month)
        val annual = AnnualReport(selected.year, LocalDate.of(2026, 1, 10))
        val rules = CategoryRules(mapOf("早餐铺" to "餐饮"), mapOf("茶" to "食品"))
        rows.forEach {
            annual.add(Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate(), it.amount.toCents(),
                it.type == "expense", it.merchant, rules.categoryFor(it.merchant, it.categoryId, mapOf(7L to "交通")),
                it.source, it.dataSource)
        }
        return annual.report(selected, source)
    }

    @Test fun samePeriodCrossesYearAndExcludesFutureAndPending() {
        val data = report(listOf(
            bill("2025-12-10", 3.0), bill("2025-12-11", 90.0),
            bill("2026-01-01", 0.1), bill("2026-01-01", 0.2), bill("2026-01-10", 4.2),
            bill("2026-01-10", 0.0), bill("2026-01-11", 51.0), bill("2026-01-05", 6.0, "income")))
        assertEquals(listOf(450L), data.months)
        assertEquals(10, data.days.size)
        assertEquals(30L, data.days.first())
        assertEquals(3, data.expenseCount)
        assertEquals(150L, data.balance)
        assertEquals(45.0, data.dailyAverage, 0.001)
        assertEquals(50.0, data.changePercent!!, 0.001)
    }

    @Test fun leapDayUsesLocalMidnightAndEmptyMonthsStayVisible() {
        val rows = listOf(bill("2024-01-31", 11.0), bill("2024-02-29", 2.5), bill("2024-03-01", 9.0))
        val data = report(rows, "2024-02")
        assertEquals(29, data.days.size)
        assertEquals(250L, data.days.last())
        assertEquals(1100L, data.previousExpense)
        assertEquals(12, data.months.size)
        assertEquals(listOf(1100L, 250L, 900L, 0L), data.months.take(4))
    }

    @Test fun eachSourceAndGroupingBalancesToExpenses() {
        val rows = listOf(bill("2026-01-02", 12.0),
            bill("2026-01-03", 22.0, origin = "accessibility", merchant = "车站", channel = "alipay").copy(categoryId = 7),
            bill("2026-01-05", 8.2, origin = "file", merchant = "小店", channel = "csv"))
        val data = report(rows)
        assertEquals(listOf("交通", "餐饮", "未分类"), data.categories.map { it.name })
        for (ranking in listOf(data.categories, data.merchants, data.channels)) {
            assertEquals(4220L, ranking.sumOf { it.cents })
        }
        assertEquals(1200L, report(rows, source = BillSource.NOTIFICATION).expense)
        assertEquals(820L, report(rows, source = BillSource.FILE).expense)
        assertEquals(1200L, report(rows, source = BillSource.NOTIFICATION).expense)
        assertEquals(2200L, report(rows, source = BillSource.ACCESSIBILITY).expense)
    }

    @Test fun keywordGroupsApplyToFileAndAutomaticPayments() {
        val data = report(listOf(bill("2026-01-02", 1.5, merchant = "红茶店"),
            bill("2026-01-04", 5.0, origin = "file", merchant = "奶茶屋")))
        assertEquals(listOf(ExpenseGroup("食品", 650L, 2)), data.categories)
    }

    @Test fun emptyReportHasNoUndefinedChangeOrAverage() {
        val data = report(emptyList())
        assertNull(data.changePercent)
        assertNull(data.largest)
        assertEquals(0.0, data.averagePurchase, 0.0)
        assertTrue(data.categories.isEmpty())
    }

    @Test fun singleCategoryOverrideOnlyAffectsOnePayment() {
        val row = bill("2026-01-02", 9.0)
        val data = report(listOf(row, row.copy(amount = 12.0, categoryId = 7)))
        assertEquals(listOf("交通", "餐饮"), data.categories.map { it.name })
        assertEquals(2100L, data.expense)
    }

    @Test fun customPeriodIncludesBothEndsAcrossYearsAndBalancesBySource() {
        val start = LocalDate.of(2025, 12, 31)
        val end = start.plusDays(2)
        val range = RangeReport(ReportPeriod(start, end))
        for (offset in -1L..3L) {
            range.add(start.plusDays(offset), 100, true, "早餐铺", "餐饮", "现金", "manual")
        }
        range.add(start, 250, true, "车站", "交通", "银行卡", "file")
        range.add(end, 1000, false, "工资", "", "银行卡", "manual")
        range.add(end, 0, true, "待补录", "", "微信支付", "notification")
        val all = range.report(BillSource.ALL)
        assertEquals(listOf(350L, 100L, 100L), all.days)
        assertEquals(450L, all.balance)
        assertEquals(4, all.expenseCount)
        assertEquals(1, all.incomeCount)
        assertEquals("车站", all.largest?.name)
        assertFalse(range.hasLegacyBills)
        for (ranking in listOf(all.categories, all.merchants, all.channels)) {
            assertEquals(all.expense, ranking.sumOf { it.cents })
        }
        val manual = range.report(BillSource.MANUAL)
        assertEquals(300L, manual.expense)
        assertEquals(700L, manual.balance)
        assertEquals(100.0, manual.dailyAverage, 0.0)
        assertEquals("1/2", manual.period.label(2))
        assertEquals(0L, range.report(BillSource.FILE).income)
        assertEquals(100L, report(listOf(bill("2026-01-01", 1.0, origin = "manual")),
            source = BillSource.MANUAL).expense)
    }

    @Test fun emptySingleDayAndReversedRanges() {
        val date = LocalDate.of(2024, 2, 29)
        val range = RangeReport(ReportPeriod(date, date))
        assertEquals(listOf(0L), range.report(BillSource.ALL).days)
        range.add(date, 150, true, "小店", "食品", "微信支付", "notification")
        assertTrue(range.hasLegacyBills)
        assertEquals(150.0, range.report(BillSource.ALL).dailyAverage, 0.0)
        assertTrue(runCatching { ReportPeriod(date, date.minusDays(1)) }.isFailure)
    }

    @Test fun aggregatedTrendsUseCalendarBoundariesAndActualDayCount() {
        val start = LocalDate.of(2023, 12, 31)
        val end = LocalDate.of(2024, 3, 2)
        val range = RangeReport(ReportPeriod(start, end))
        range.add(start, 300, true, "商户", "", "", "manual")
        range.add(end.minusDays(2), 320, true, "商户", "", "", "manual")
        range.add(end, 10, true, "商户", "", "", "manual")
        val data = range.report(BillSource.ALL)
        assertEquals(listOf(300L, 0L, 320L, 10L), data.days)
        assertEquals(10.0, data.dailyAverage, 0.0)
        assertEquals("2024/3", data.period.label(3))
        val longRange = RangeReport(ReportPeriod(start, start.plusYears(6)))
        longRange.add(start.plusDays(1), 10, true, "商户", "", "", "manual")
        assertEquals(listOf(0L, 10L, 0L, 0L, 0L, 0L, 0L), longRange.report(BillSource.ALL).days)
    }
}
