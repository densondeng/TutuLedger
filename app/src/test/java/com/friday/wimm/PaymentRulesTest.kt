package com.friday.wimm

import com.friday.wimm.service.PaymentRules
import com.friday.wimm.data.model.calendarAverages
import com.friday.wimm.data.model.toCents
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class PaymentRulesTest {
    private fun parse(text: String, origin: String = "accessibility") =
        PaymentRules.parse(text, "wechat", origin, 120000L, if (origin == "accessibility") "page_12" else null)

    @Test fun titleAndOffersAreInsufficient() {
        for (s in listOf("微信", "支付宝 | 20元红包待领取", "订单待支付 ¥23.00", "支付失败 ¥4.00", "消息内容已隐藏")) {
            assertNull(parse(s).bill)
        }
    }

    @Test fun useActualPaymentOverOtherPrices() {
        val row = parse("支付成功 | 原价 ¥45.00 | 优惠 5元 | 实付 ¥40.00 | 商户：面馆").bill!!
        assertEquals(4000L, row.amount.toCents())
        assertEquals("面馆", row.merchant)
        assertEquals("expense", row.type)
    }

    @Test fun pageWaitsForAmountAndIgnoresPaymentAlerts() {
        assertNull(parse("支付成功 | 点击查看详情").bill)
        assertNull(parse("支付成功 | 明细 | ¥30 | ¥25").bill)
        assertNull(parse("付款通知 | ¥30").bill)
        assertEquals(30.0, parse("支付成功 | ¥30").bill!!.amount, 0.0)
    }

    @Test fun differentMerchantsOrOppositeDirectionsRemainDistinct() {
        val a = parse("你已向咖啡店付款12.50元").bill!!.copy(dataSource = "file", transactionNo = null)
        val b = parse("付款成功 | 收款方：咖啡店 | ¥12.50", "accessibility").bill!!
        assertTrue(PaymentRules.samePayment(a, b))
        assertFalse(PaymentRules.samePayment(a, b.copy(merchant = "地铁")))
        assertFalse(PaymentRules.samePayment(a, b.copy(type = "income")))
        assertFalse(PaymentRules.samePayment(a, b.copy(source = "alipay")))
        assertFalse(PaymentRules.samePayment(a, b.copy(timestamp = 140000L)))
        assertFalse(PaymentRules.samePayment(a.copy(transactionNo = "12345678"), b.copy(transactionNo = "12345679")))
    }

    @Test fun incomeWithThousandsSeparator() {
        val row = parse("收款到账 ￥1,234.05").bill!!
        assertEquals(123405L, row.amount.toCents())
        assertEquals("income", row.type)
    }

    @Test fun noOriginalMessageInDiagnosticReason() {
        val result = parse("付款成功 88.88元 商户：小林的店")
        assertFalse(result.reason.contains("小林"))
        assertFalse(result.reason.contains("88.88"))
    }

    @Test fun calendarIncludesBothDaysAndZeroMonths() {
        val averages = calendarAverages(62.0, LocalDate.of(2025,12,31), LocalDate.of(2026,1,1))
        assertEquals(Triple(31.0, 31.0, 31.0), averages)
        assertEquals(101L, 1.005.toCents())
    }

    @Test fun oneYuanTransferIsOutgoingAndConfirmationIsNotIncome() {
        val payment = parse("你已向小陈转账1.00元").bill!!
        assertEquals("expense", payment.type)
        assertEquals(100L, payment.amount.toCents())
        assertEquals("小陈", payment.merchant)
        for (notice in listOf("对方已收款", "微信转账 | 对方已经确认收款 | ￥1.00", "对方已收取你的转账1.00元")) {
            assertNull(parse(notice).bill)
        }
        assertEquals("income", parse("小陈向你付款1.00元").bill!!.type)
        assertEquals("income", parse("你已收到转账 ￥1.00").bill!!.type)
    }

    @Test fun scanResultReadsSplitAmountAndRecipientWithoutLeakingFields() {
        val result = parse("支付成功 | ￥ | 1.00 | 收款方 | 南门餐厅 | 交易单号 | ABCD91234567 | 完成", "accessibility")
        val bill = result.bill!!
        assertEquals(100L, bill.amount.toCents())
        assertEquals("南门餐厅", bill.merchant)
        assertEquals("ABCD91234567", bill.transactionNo)
        val reasons = result.reason + parse("向南门餐厅付款1.00元").reason
        for (field in listOf("1.00", "南门餐厅", "ABCD91234567")) assertFalse(reasons.contains(field))
    }

    @Test fun paymentPageNeedsCompletionAndPrefersActualAmount() {
        assertNull(parse("付款给 | 早餐店 | ￥10.00 | 确认付款", "accessibility").bill)
        assertNull(parse("向早餐店付款 | 10元 | 输入密码", "accessibility").bill)
        val bill = parse("付款成功 | ￥10.00 | 优惠2元 | 实付金额 | ￥ | 8.00 | 商家名称 | 早餐店", "accessibility").bill!!
        assertEquals(800L, bill.amount.toCents())
        assertEquals("早餐店", bill.merchant)
    }

    @Test fun differentMerchantsAndDifferentOrdersRemainSeparate() {
        val payment = parse("付款成功 | 商户：小店 | 1元 | 交易单号：123456789").bill!!
        val page = parse("付款成功 | 商户：小店 | 1元").bill!!
        assertFalse(PaymentRules.compatible(payment, page.copy(merchant = "另一家店")))
        assertFalse(PaymentRules.compatible(payment, page.copy(transactionNo = "123456780")))
        assertTrue(PaymentRules.compatible(payment, page))
    }

    @Test fun twoPageEventsWithTheSameAmountCanBeSeparatePayments() {
        val page = parse("支付成功 | 向 | 南门餐厅 | 付款 | ￥1.00").bill!!
        assertEquals("南门餐厅", page.merchant)
        assertFalse(PaymentRules.samePayment(page, page.copy(transactionNo = "page_13")))
    }

    private val now = LocalDate.of(2026, 12, 30).atTime(12, 0, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun timedPage(field: String, at: Long = now) =
        PaymentRules.parse("支付成功 | ￥1.00 | 商户：便利店 | $field | 交易单号：ABCD12345678", "wechat", "accessibility", at, "page_1")

    @Test fun paymentTimeAtBoundaryAndJustOutside() {
        assertNotNull(timedPage("付款时间 | 2026年12月30日 | 11:58:00").bill)
        val old = timedPage("支付时间：2026-12-30 11:57:59")
        assertNull(old.bill)
        assertTrue(old.reason.contains("超过 2 分钟"))
        assertFalse(old.reason.contains("便利店"))
        assertFalse(old.reason.contains("ABCD12345678"))
        assertFalse(old.reason.contains("11:57"))
        assertNull(timedPage("交易时间 | 昨天 12:00").bill)
        assertNull(timedPage("付款时间 12月29日 12:00:00").bill)
        assertNotNull(timedPage("交易时间 | 今天 11:59").bill)
    }

    @Test fun malformedAndConflictingTimesFailClosed() {
        for (field in listOf("支付时间：", "交易时间 | 2026/02/30 11:59", "付款时间 | 25:00",
            "支付时间 | 12:03:01", "交易时间 | 11:59 | 支付时间 | 2026-12-29 11:59:59")) {
            assertNull(field, timedPage(field).bill)
        }
        assertNotNull(timedPage("优惠截止时间 2025-12-29 11:59").bill)
        assertNotNull(parse("支付成功 ￥1.00 | 交易时间 2020年12月1日 14:00", "ocr").bill)
    }

    @Test fun midnightAndNewYearRespectPaymentWindow() {
        val midnight = LocalDate.of(2027, 1, 1).atTime(0, 0, 40).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertNotNull(timedPage("支付时间 12月31日 23:59:00", midnight).bill)
        assertNotNull(timedPage("付款时间 23:59:55", midnight).bill)
        assertNull(timedPage("支付时间 昨天 23:57:10", midnight).bill)
    }
}
