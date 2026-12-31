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

    fun getCardStatistics(card: Card): CardStatistics {
        val zone = ZoneId.systemDefault()
        val defaults = dbHelper.categoryRules()
        val categories = dbHelper.getAllCategories().associate { it.id to it.name }
        val labels = if (card.isGlobal) emptyMap() else dbHelper.cardMerchantLabels(card.id)
        val rules = if (labels.isEmpty()) defaults else CategoryRules(defaults.merchants + labels, defaults.keywords)
        return summarize(card, LocalDate.now(zone), zone, rules, categories)
    }

    internal fun home(card: Card, today: LocalDate, zone: ZoneId): HomeSummary {
        val stats = summarize(card, today, zone, null, emptyMap())
        return HomeSummary(card, stats, dbHelper.getPendingTransactionsByCard(card))
    }

    private fun summarize(card: Card, today: LocalDate, zone: ZoneId, rules: CategoryRules?,
        categories: Map<Long, String>): CardStatistics {
        val start = if (card.isGlobal) Long.MIN_VALUE else card.startTime
        val midnight = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = if (card.isGlobal || card.endTime == 0L) midnight - 1 else minOf(card.endTime, midnight - 1)
        val monthStarts = LongArray(today.monthValue) {
            today.withDayOfMonth(1).withMonth(it + 1).atStartOfDay(zone).toInstant().toEpochMilli()
        }
        val months = LongArray(monthStarts.size)
        var month = months.lastIndex
        var monthCount = 0
        var monthIncome = 0L
        val totals = Totals()
        val merchants = linkedMapOf<String, Totals>()
        val groups = linkedMapOf<String, Totals>()
        var first = 0L
        dbHelper.scanTotals(start, end, withCategory = rules != null, withSource = false) {
            time, cents, merchant, expense, categoryId, _, _ ->
            first = time
            totals.add(expense, cents)
            merchants.getOrPut(merchant) { Totals(time) }.add(expense, cents)
            if (rules != null) {
                val label = rules.categoryFor(merchant, categoryId, categories)
                groups.getOrPut(label) { Totals() }.add(expense, cents)
            }
            // 时间倒序，月份指针在整个查询中最多移动 12 次。
            while (month >= 0 && time < monthStarts[month]) month--
            if (month >= 0 && expense) months[month] += cents
            if (month == months.lastIndex) {
                if (expense) monthCount++ else monthIncome += cents
            }
        }
        val averages = if (merchants.isEmpty()) Triple(0.0, 0.0, 0.0) else {
            val from = Instant.ofEpochMilli(if (card.isGlobal) first else start).atZone(zone).toLocalDate()
            calendarAverages(totals.expense / 100.0, from, Instant.ofEpochMilli(end).atZone(zone).toLocalDate())
        }
        val summaries = merchants.map { (name, v) ->
            MerchantSummary(name, v.expense / 100.0, v.income / 100.0, v.expenseCount, v.incomeCount, v.last)
        }.sortedByDescending { it.expenseTotal }
        val categoryStats = groups.map { (name, v) ->
            CategoryStatistics(CardCategory(cardId = card.id, name = name), v.expense / 100.0,
                v.income / 100.0, v.expenseCount + v.incomeCount)
        }.sortedByDescending { it.expenseTotal }
        return CardStatistics(totals.expense / 100.0, totals.income / 100.0, totals.expenseCount,
            totals.incomeCount, summaries, categoryStats, averages.first, averages.second, averages.third,
            months.toList(), monthIncome, monthCount)
    }

    private class Totals(val last: Long = 0) {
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

internal class HomeSummary(val card: Card, val stats: CardStatistics, val pending: List<Transaction>)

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
    val lastTimestamp: Long = 0
)

data class CategoryStatistics(
    val category: CardCategory,
    val expenseTotal: Double,
    val incomeTotal: Double,
    val transactionCount: Int
)
