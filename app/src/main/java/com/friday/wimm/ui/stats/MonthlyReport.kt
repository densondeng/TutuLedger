package com.friday.wimm.ui.stats

import com.friday.wimm.data.database.DatabaseHelper
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal enum class BillSource(val title: String) {
    ALL("全部"), MANUAL("手动记账"), NOTIFICATION("旧版通知"), ACCESSIBILITY("支付页面"), FILE("导入"), RECEIPT("账单识别");

    companion object {
        fun from(origin: String): BillSource = when (origin) {
            "manual" -> MANUAL
            "notification" -> NOTIFICATION
            "accessibility" -> ACCESSIBILITY
            "file" -> FILE
            "ocr" -> RECEIPT
            else -> ALL
        }
    }
}

internal data class ExpenseGroup(val name: String, val cents: Long, val count: Int)

internal data class MonthlyReport(
    val period: ReportPeriod,
    val months: List<Long>,
    val days: List<Long>,
    val previousExpense: Long,
    val income: Long,
    val incomeCount: Int,
    val expenseCount: Int,
    val largest: ExpenseGroup?,
    val categories: List<ExpenseGroup>,
    val merchants: List<ExpenseGroup>,
    val channels: List<ExpenseGroup>
) {
    val expense = days.sum()
    val balance = income - expense
    val dailyAverage = expense.toDouble() / period.dayCount
    val averagePurchase = if (expenseCount > 0) expense.toDouble() / expenseCount else 0.0
    val changePercent = if (previousExpense > 0) (expense - previousExpense) * 100.0 / previousExpense else null
}

private class Ranking {
    private class Total(var cents: Long = 0, var count: Int = 0)
    private val values = linkedMapOf<String, Total>()

    fun add(name: String, cents: Long) {
        val total = values.getOrPut(name) { Total() }
        total.cents += cents
        total.count++
    }

    fun ranked() = values.map { (name, v) -> ExpenseGroup(name, v.cents, v.count) }
        .sortedByDescending { it.cents }
}

private class PeriodTotals(size: Int = 31) {
    val days = LongArray(size)
    var expense = 0L
    var income = 0L
    var expenseCount = 0
    var incomeCount = 0
    var largest: ExpenseGroup? = null
    val categories = Ranking()
    val merchants = Ranking()
    val channels = Ranking()

    fun add(day: Int, cents: Long, isExpense: Boolean, merchant: String, category: String, channel: String) {
        if (isExpense) {
            expense += cents
            expenseCount++
            days[day - 1] += cents
            if (cents > (largest?.cents ?: 0L)) largest = ExpenseGroup(merchant, cents, 1)
            categories.add(category, cents)
            merchants.add(merchant.ifBlank { "未知商户" }, cents)
            channels.add(channel, cents)
        } else {
            income += cents
            incomeCount++
        }
    }
}

// 下标 0 是上一年 12 月，仅用于 1 月同期对比。只保留分组汇总，不缓存交易明细。
internal class AnnualReport(val year: Int, private val today: LocalDate) {
    private val totals = mutableMapOf<BillSource, Array<PeriodTotals>>()
    val hasLegacyBills get() = BillSource.NOTIFICATION in totals

    fun add(date: LocalDate, cents: Long, expense: Boolean, merchant: String, category: String,
        channel: String, origin: String) {
        if (date > today || cents <= 0) return
        val index = when {
            date.year == year -> date.monthValue
            date.year == year - 1 && date.monthValue == 12 -> 0
            else -> return
        }
        val source = BillSource.from(origin)
        fun accumulate(key: BillSource) {
            val month = totals.getOrPut(key) { Array(13) { PeriodTotals() } }[index]
            if (index == 0) {
                if (expense) {
                    month.days[date.dayOfMonth - 1] += cents
                    month.expense += cents
                }
            } else month.add(date.dayOfMonth, cents, expense, merchant, category, channel)
        }
        accumulate(BillSource.ALL)
        if (source != BillSource.ALL) accumulate(source)
    }

    fun report(month: YearMonth, source: BillSource): MonthlyReport {
        val current = YearMonth.from(today)
        require(month.year == year && month <= current)
        val buckets = totals[source]
        val data = buckets?.get(month.monthValue) ?: PeriodTotals()
        val previous = buckets?.get(month.monthValue - 1)
        val limit = if (month == current) today.dayOfMonth else month.lengthOfMonth()
        val length = if (year == today.year) today.monthValue else 12
        val previousExpense = if (month == current) previous?.days?.take(limit)?.sum() else previous?.expense
        return MonthlyReport(ReportPeriod(month.atDay(1), month.atDay(limit)), List(length) { buckets?.get(it + 1)?.expense ?: 0L },
            data.days.take(limit), previousExpense ?: 0L, data.income, data.incomeCount, data.expenseCount,
            data.largest, data.categories.ranked(), data.merchants.ranked(), data.channels.ranked())
    }
}

// 首尾均包含。长区间按月或年画图，日均仍按实际自然日数计算。
internal data class ReportPeriod(val start: LocalDate, val end: LocalDate) {
    init { require(start <= end) }
    val dayCount = ChronoUnit.DAYS.between(start, end) + 1
    val unit = when {
        dayCount <= 62 -> ChronoUnit.DAYS
        ChronoUnit.MONTHS.between(YearMonth.from(start), YearMonth.from(end)) < 60 -> ChronoUnit.MONTHS
        else -> ChronoUnit.YEARS
    }
    val first = when (unit) {
        ChronoUnit.MONTHS -> start.withDayOfMonth(1)
        ChronoUnit.YEARS -> start.withDayOfYear(1)
        else -> start
    }
    val size = unit.between(first, end).toInt() + 1

    fun label(index: Int): String {
        val date = first.plus(index.toLong(), unit)
        return when (unit) {
            ChronoUnit.MONTHS -> "${date.year}/${date.monthValue}"
            ChronoUnit.YEARS -> date.year.toString()
            else -> "${date.monthValue}/${date.dayOfMonth}"
        }
    }
}

internal class RangeReport(val period: ReportPeriod) {
    private val totals = mutableMapOf<BillSource, PeriodTotals>()
    val hasLegacyBills get() = BillSource.NOTIFICATION in totals

    fun add(date: LocalDate, cents: Long, expense: Boolean, merchant: String, category: String,
        channel: String, origin: String) {
        if (date !in period.start..period.end || cents <= 0) return
        val index = period.unit.between(period.first, date).toInt() + 1
        fun accumulate(source: BillSource) {
            totals.getOrPut(source) { PeriodTotals(period.size) }
                .add(index, cents, expense, merchant, category, channel)
        }
        accumulate(BillSource.ALL)
        val source = BillSource.from(origin)
        if (source != BillSource.ALL) accumulate(source)
    }

    fun report(source: BillSource): MonthlyReport {
        val data = totals[source] ?: PeriodTotals(period.size)
        return MonthlyReport(period, emptyList(), data.days.toList(), 0L, data.income, data.incomeCount,
            data.expenseCount, data.largest, data.categories.ranked(), data.merchants.ranked(), data.channels.ranked())
    }
}

internal fun loadRangeReport(db: DatabaseHelper, period: ReportPeriod, zone: ZoneId): RangeReport {
    val result = RangeReport(period)
    scanReport(db, period.start, period.end, zone, period.start, result::add)
    return result
}

internal fun loadAnnualReport(db: DatabaseHelper, year: Int, today: LocalDate, zone: ZoneId): AnnualReport {
    val start = LocalDate.of(year - 1, 12, 1)
    val end = minOf(LocalDate.of(year, 12, 31), today)
    val result = AnnualReport(year, today)
    scanReport(db, start, end, zone, LocalDate.of(year, 1, 1), result::add)
    return result
}

private fun scanReport(db: DatabaseHelper, from: LocalDate, through: LocalDate, zone: ZoneId,
    classifyFrom: LocalDate, add: (LocalDate, Long, Boolean, String, String, String, String) -> Unit) {
    val rules = db.categoryRules()
    val categories = db.getAllCategories().associate { it.id to it.name }
    val start = from.atStartOfDay(zone).toInstant().toEpochMilli()
    val end = through.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
    // 同一天共用本地日期，同名商户只匹配一次关键词。单笔指定分类始终优先。
    var date = through
    var dayStart = Long.MAX_VALUE
    val merchantLabels = mutableMapOf<String, String>()
    db.scanTotals(start, end, withCategory = true, withSource = true) {
        time, cents, merchant, expense, categoryId, source, origin ->
        if (time < dayStart) {
            date = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
            dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
        }
        val category = if (expense && date >= classifyFrom) {
            categories[categoryId] ?: merchantLabels.getOrPut(merchant) {
                rules.categoryFor(merchant, null, categories)
            }
        } else ""
        val channel = when (source.lowercase()) {
            "wechat" -> "微信支付"
            "alipay" -> "支付宝"
            "cash" -> "现金"
            "bank" -> "银行卡"
            "other" -> "其他渠道"
            else -> if (origin == "file") "导入账单 · 渠道未知" else "其他渠道"
        }
        add(date, cents, expense, merchant, category, channel, origin)
    }
}
