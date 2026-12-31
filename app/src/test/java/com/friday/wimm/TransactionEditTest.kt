package com.friday.wimm

import com.friday.wimm.data.model.Transaction
import com.friday.wimm.data.model.displayOrder
import com.friday.wimm.data.model.edited
import com.friday.wimm.data.model.manualTransaction
import org.junit.Assert.*
import org.junit.Test

class TransactionEditTest {
    private val original = Transaction(41, 0.0, "未知收入", source = "wechat", timestamp = 100L,
        type = "income", dataSource = "notification", transactionNo = "notify_abc")

    @Test fun pendingCorrectionPreservesHiddenIdentity() {
        assertEquals("", original.displayOrder)
        val row = original.edited("1.00", original.merchant, "expense", "wechat", 300L, "", "午饭")
        assertEquals(original.copy(amount = 1.0, merchant = "未知支出", type = "expense", timestamp = 300L, note = "午饭"), row)
    }

    @Test fun editOneImportedRowPreservesItsFileLink() {
        val imported = original.copy(fileId = 7, dataSource = "file", transactionNo = "A12345678")
        val row = imported.edited("0.01", " 南门店 ", "expense", "alipay", 500L, " B12345678 ", "早餐")
        assertEquals(imported.copy(amount = 0.01, merchant = "南门店", type = "expense", source = "alipay",
            timestamp = 500L, transactionNo = "B12345678", note = "早餐"), row)
        assertNull(row.edited("1", "店", "expense", "alipay", 500L, "", "").transactionNo)
    }

    @Test fun invalidInputsCannotSilentlyChangeMoneyOrInternalKeys() {
        for (amount in listOf("0", "-1", "NaN", "Infinity", "1.001", "1e50", "")) {
            assertTrue(runCatching { original.edited(amount, "店", "expense", "wechat", 1L, "", "") }.isFailure)
        }
        assertTrue(runCatching { original.edited("1", " ", "expense", "wechat", 1L, "", "") }.isFailure)
        assertTrue(runCatching { original.edited("1", "店", "expense", "wechat", 1L, "page_other", "") }.isFailure)
    }

    @Test fun manualEntryCanBeBookedWithOnlyAnAmountAndDoesNotBelongToAnImport() {
        val cash = manualTransaction("10.50", " ", "expense", "cash", 100L, "午餐", 100L)
        assertEquals(Transaction(amount = 10.5, merchant = "未知支出", source = "cash", timestamp = 100L,
            note = "午餐", type = "expense", dataSource = "manual"), cash)
        val income = manualTransaction("0.01", "", "income", "bank", 50L, "", 100L)
        assertEquals("未知收入", income.merchant)
        assertEquals("income", income.type)
        assertEquals("工资", manualTransaction("200", " 工资 ", "income", "bank", 50L, "", 100L).merchant)
    }

    @Test fun manualEntryRejectsFutureOrMissingTimeAndInvalidAmounts() {
        for (time in listOf(0L, -1L, 101L)) {
            assertTrue(runCatching { manualTransaction("1", "", "expense", "cash", time, "", 100L) }.isFailure)
        }
        for (amount in listOf("0", "-1", "1.001", "1e2", "NaN", "")) {
            assertTrue(runCatching { manualTransaction(amount, "", "income", "cash", 1L, "", 100L) }.isFailure)
        }
    }
}
