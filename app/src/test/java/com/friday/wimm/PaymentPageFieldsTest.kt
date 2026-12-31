package com.friday.wimm

import com.friday.wimm.service.PaymentPageFields
import com.friday.wimm.service.PaymentRules
import com.friday.wimm.service.PaymentScanSchedule
import org.junit.Assert.*
import org.junit.Test

class PaymentPageFieldsTest {
    @Test fun repeatedEventsShareTheReadIntervalButNewPaymentsStartImmediately() {
        val scans = PaymentScanSchedule()
        assertTrue(scans.shouldRead("first", 100))
        assertFalse(scans.shouldRead("first", 200))
        assertFalse(scans.shouldRead("first", 449))
        assertTrue(scans.shouldRead("first", 450))
        assertTrue(scans.shouldRead("second", 451))
        assertFalse(scans.shouldRead("second", 500))
        assertTrue(scans.shouldRead("second", 811))
    }

    @Test fun emptyReadRetriesTwiceAndStopsWhenTextAppears() {
        val fields = PaymentPageFields()
        fields.add(null)
        fields.add("  ")
        assertEquals(300L, fields.retryDelay(1))
        assertEquals(700L, fields.retryDelay(2))
        assertNull(fields.retryDelay(3))
        fields.add("支付成功")
        assertNull(fields.retryDelay(1))
    }

    @Test fun largeCombinedReceiptCanBeReadWithoutLoggingItsContents() {
        val fields = PaymentPageFields()
        val receipt = "支付成功 | ￥1.00 | 收款方 | 南门餐厅 | 交易单号 | ABCD91234567 | " + "说明".repeat(120)
        fields.add(receipt)
        fields.add(receipt)
        assertEquals(receipt, fields.text)
        val result = PaymentRules.parse(fields.text, "wechat", "accessibility", 100L, "page_1")
        assertEquals("南门餐厅", result.bill!!.merchant)
        assertEquals(1.0, result.bill!!.amount, 0.0)
        for (field in listOf("1.00", "南门餐厅", "ABCD91234567")) {
            assertFalse((fields.summary() + result.reason).contains(field))
        }
    }

    @Test fun emptyReasonsDistinguishMissingControlsFromFilteredValues() {
        val fields = PaymentPageFields()
        assertTrue(fields.emptyReason().contains("可见控件"))
        fields.skippedInputs++
        assertTrue(fields.emptyReason().contains("输入框"))
        fields.visible++
        assertTrue(fields.emptyReason().contains("未提供"))
        fields.limited = true
        assertTrue(fields.emptyReason().contains("上限"))
        fields.add("支付成功 1.00元" + "字".repeat(4096))
        assertTrue(fields.text.isEmpty())
        assertTrue(fields.emptyReason().contains("过长"))
    }

    @Test fun largerFieldDoesNotBypassTimeProtection() {
        val fields = PaymentPageFields()
        fields.add("支付成功 | 实付 ￥22.00 | " + "附加".repeat(120) + " | 付款时间 | 2020-01-01 11:00:00")
        val decision = PaymentRules.parse(fields.text, "wechat", "accessibility", 1767225600000L, "page_2")
        assertNull(decision.bill)
        assertTrue(decision.reason.contains("超过 2 分钟"))
    }
}
