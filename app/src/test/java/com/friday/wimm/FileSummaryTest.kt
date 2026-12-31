package com.friday.wimm

import com.friday.wimm.data.model.Transaction
import com.friday.wimm.ui.file_analysis.FileSummary
import org.junit.Assert.*
import org.junit.Test

class FileSummaryTest {
    @Test fun totalsAndRanksShareTheSameMerchants() {
        val row = Transaction(amount = 0.10, merchant = "早餐", source = "wechat", timestamp = 100)
        val report = FileSummary(listOf(row, row.copy(amount = 0.20),
            row.copy(merchant = "地铁", amount = 2.00, timestamp = 200),
            row.copy(type = "income", amount = 4.00, timestamp = 300)))
        assertEquals(2.30, report.totalExpense, 0.0)
        assertEquals(4.0, report.totalIncome, 0.0)
        assertEquals(3, report.expenseCount)
        assertEquals(1, report.incomeCount)
        assertEquals(listOf("地铁", "早餐"), report.expenses.map { it.merchant })
        assertEquals("早餐", report.ascending.first().merchant)
        assertEquals("早餐", report.recent.first().merchant)
        assertEquals(0.30, report.income.single().expenseTotal, 0.0)
        assertSame(report.recent.first(), report.income.single())
    }

    @Test fun emptyFileHasNoRankingsOrInvalidAverages() {
        val report = FileSummary(emptyList())
        assertTrue(report.expenses.isEmpty() && report.income.isEmpty())
        assertEquals(Triple(0.0, 0.0, 0.0), report.averages)
    }
}
