package com.friday.wimm.data.repository

import com.friday.wimm.data.database.DatabaseHelper
import com.friday.wimm.data.model.Card
import com.friday.wimm.data.model.CardCategory
import com.friday.wimm.data.model.CategoryRules
import com.friday.wimm.data.model.Transaction
import com.friday.wimm.data.model.calendarAverages
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class CardRepository(private val dbHelper: DatabaseHelper) {

    // 卡片操作
    fun insertCard(card: Card): Long = dbHelper.insertCard(card)

    fun getAllCards(): List<Card> = dbHelper.getAllCards()

    fun getCard(cardId: Long): Card? = dbHelper.getCard(cardId)

    fun updateCard(card: Card) = dbHelper.updateCard(card)

    fun deleteCard(cardId: Long) = dbHelper.deleteCard(cardId)

    // 卡片分类操作
    fun insertCardCategory(cardCategory: CardCategory): Long = dbHelper.insertCardCategory(cardCategory)

    fun getCardCategories(cardId: Long): List<CardCategory> = dbHelper.getCardCategories(cardId)

    fun deleteCardCategory(categoryId: Long) = dbHelper.deleteCardCategory(categoryId)

    // 卡片收款方分类映射
    fun setCardMerchantCategory(cardId: Long, merchant: String, categoryId: Long) =
        dbHelper.setCardMerchantCategory(cardId, merchant, categoryId)

    fun getCardMerchantCategory(cardId: Long, merchant: String): Long? =
        dbHelper.getCardMerchantCategory(cardId, merchant)

    private fun Card.bookedRange(today: LocalDate, zone: ZoneId): LongRange {
        val start = if (isGlobal) Long.MIN_VALUE else startTime
        val last = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
        return start..if (isGlobal || endTime == 0L) last else minOf(endTime, last)
    }

    fun getCardStatistics(card: Card): CardStatistics {
        val zone = ZoneId.systemDefault()
        return summarize(card, LocalDate.now(zone), zone)
    }

    internal fun home(card: Card, today: LocalDate, zone: ZoneId, visible: List<Card> = listOf(card),
        previous: HomeSummary? = null): HomeSummary {
        val stats = summarize(card, today, zone)
        // 其他卡片只读取收支合计。同一版账本切换卡片时直接复用。
        val amounts = visible.associateWith { item ->
            previous?.amounts?.get(item) ?: if (item == card) {
                CardAmounts(stats.totalExpense, stats.totalIncome)
            } else {
                val range = item.bookedRange(today, zone)
                val (expense, income) = dbHelper.cardAmounts(range.first, range.last)
                CardAmounts(expense / 100.0, income / 100.0)
            }
        }
        // 顶部始终显示整本账的本月收支和今年走势，切换卡片时复用同一版数据。
        val overview = previous?.overview ?: if (card.isGlobal) {
            LedgerOverview(stats.months, stats.monthIncome, stats.monthExpenseCount)
        } else {
            val monthly = MonthlyTotals(today, zone)
            val end = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
            dbHelper.scanTotals(monthly.starts.first(), end, withCategory = false, withSource = false) {
                time, cents, _, expense, _, _, _ -> monthly.add(time, expense, cents)
            }
            LedgerOverview(monthly.months.toList(), monthly.income, monthly.expenseCount)
        }
        return HomeSummary(card, stats, dbHelper.getPendingTransactionsByCard(card), amounts, overview)
    }

    private fun summarize(card: Card, today: LocalDate, zone: ZoneId): CardStatistics {
        val defaults = dbHelper.categoryRules()
        val categories = dbHelper.getAllCategories().associate { it.id to it.name }
        val labels = if (card.isGlobal) emptyMap() else dbHelper.cardMerchantLabels(card.id)
        val rules = if (labels.isEmpty()) defaults else CategoryRules(defaults.merchants + labels, defaults.keywords)
        val range = card.bookedRange(today, zone)
        val start = range.first
        val end = range.last
        val monthly = MonthlyTotals(today, zone)
        val totals = Totals()
        val merchants = linkedMapOf<String, Totals>()
        val groups = linkedMapOf<String, Totals>()
        var first = 0L
        dbHelper.scanTotals(start, end, withCategory = true, withSource = false) {
            time, cents, merchant, expense, categoryId, _, _ ->
            first = time
            totals.add(expense, cents)
            val store = merchants.getOrPut(merchant) { Totals(time) }
            val label = categories[categoryId] ?: store.defaultCategory ?: rules.categoryFor(merchant, null, categories)
                .also { store.defaultCategory = it }
            store.add(expense, cents)
            if (expense) store.expenseCategory = mergeCategory(store.expenseCategory, label)
            else store.incomeCategory = mergeCategory(store.incomeCategory, label)
            groups.getOrPut(label) { Totals() }.add(expense, cents)
            monthly.add(time, expense, cents)
        }
        val averages = if (merchants.isEmpty()) Triple(0.0, 0.0, 0.0) else {
            val from = Instant.ofEpochMilli(if (card.isGlobal) first else start).atZone(zone).toLocalDate()
            calendarAverages(totals.expense / 100.0, from, Instant.ofEpochMilli(end).atZone(zone).toLocalDate())
        }
        val summaries = merchants.map { (name, v) ->
            MerchantSummary(name, v.expense / 100.0, v.income / 100.0, v.expenseCount, v.incomeCount, v.last,
                v.expenseCategory, v.incomeCategory)
        }.sortedByDescending { it.expenseTotal }
        val categoryStats = groups.map { (name, v) ->
            CategoryStatistics(CardCategory(cardId = card.id, name = name), v.expense / 100.0,
                v.income / 100.0, v.expenseCount + v.incomeCount)
        }.sortedByDescending { it.expenseTotal }
        return CardStatistics(totals.expense / 100.0, totals.income / 100.0, totals.expenseCount,
            totals.incomeCount, summaries, categoryStats, averages.first, averages.second, averages.third,
            monthly.months.toList(), monthly.income, monthly.expenseCount)
    }

    private class MonthlyTotals(today: LocalDate, zone: ZoneId) {
        val starts = LongArray(today.monthValue) {
            today.withDayOfMonth(1).withMonth(it + 1).atStartOfDay(zone).toInstant().toEpochMilli()
        }
        val months = LongArray(starts.size)
        private var month = months.lastIndex
        var expenseCount = 0
        var income = 0L

        fun add(time: Long, expense: Boolean, cents: Long) {
            // 时间倒序，月份指针在整个查询中最多移动 12 次。
            while (month >= 0 && time < starts[month]) month--
            if (month >= 0 && expense) months[month] += cents
            if (month == months.lastIndex) {
                if (expense) expenseCount++ else income += cents
            }
        }
    }

    private class Totals(val last: Long = 0) {
        var defaultCategory: String? = null
        var expenseCategory: String? = null
        var incomeCategory: String? = null
        var expense = 0L
        var income = 0L
        var expenseCount = 0
        var incomeCount = 0

        fun add(isExpense: Boolean, cents: Long) {
            if (isExpense) {
                expense += cents
                expenseCount++
            } else {
                income += cents
                incomeCount++
            }
        }
    }
}

internal data class CardAmounts(val expense: Double, val income: Double)

internal data class LedgerOverview(val months: List<Long>, val income: Long, val expenseCount: Int)

internal class HomeSummary(val card: Card, val stats: CardStatistics, val pending: List<Transaction>,
    val amounts: Map<Card, CardAmounts>, val overview: LedgerOverview)

private fun mergeCategory(first: String?, second: String?): String = when {
    first == null -> second ?: "未分类"
    second == null || first == second -> first
    else -> "多种分类"
}

data class CardStatistics(
    val totalExpense: Double,
    val totalIncome: Double,
    val expenseCount: Int,
    val incomeCount: Int,
    val merchantSummaries: List<MerchantSummary>,
    val categoryStatistics: List<CategoryStatistics>,
    val dailyAverage: Double,
    val monthlyAverage: Double,
    val yearlyAverage: Double,
    val months: List<Long>,
    val monthIncome: Long,
    val monthExpenseCount: Int
)

data class MerchantSummary(
    val merchant: String,
    val expenseTotal: Double,
    val incomeTotal: Double,
    val expenseCount: Int,
    val incomeCount: Int,
    val lastTimestamp: Long = 0,
    val expenseCategory: String? = null,
    val incomeCategory: String? = null
) {
    fun category(type: String?) = when (type) {
        "expense" -> expenseCategory
        "income" -> incomeCategory
        else -> mergeCategory(expenseCategory, incomeCategory)
    }
}

data class CategoryStatistics(
    val category: CardCategory,
    val expenseTotal: Double,
    val incomeTotal: Double,
    val transactionCount: Int
)
