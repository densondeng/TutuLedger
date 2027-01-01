package com.friday.wimm

import com.friday.wimm.service.*
import com.friday.wimm.service.ReceiptParser.Line
import org.junit.Assert.*
import org.junit.Test

class PaymentScoringTest {
    private val header = Line("支付成功", 440, 200, 50, 640)
    private val amount = Line("¥7.50", 390, 600, 100, 690)
    private val shop = Line("粮帮主", 480, 450, 40, 600)
    private val done = Line("完成", 480, 1200, 40, 600)
    private val now = 1767225600000L

    @Test fun nameOnEitherSideOrAdjacentRow() {
        for (body in listOf(listOf(shop, amount), listOf(amount, shop.copy(center = 760)),
            listOf(amount.copy(text = "粮帮主 ¥7.50")), listOf(amount.copy(text = "¥7.50 粮帮主")),
            listOf(shop.copy(center = 599, left = 50, right = 200), amount),
            listOf(shop.copy(center = 600, left = 735, right = 880), amount))) {
            val lines = listOf(header) + body + done
            val draft = requireNotNull(ReceiptParser.imageDraft(lines, "wechat", now))
            val bill = requireNotNull(PaymentCapture.parse(lines, "wechat", now, "page_one").bill)
            assertEquals("粮帮主", bill.merchant)
            assertEquals(7.50, bill.amount, 0.0)
            assertEquals(draft.merchant, bill.merchant)
        }
    }

    @Test fun numericStoreSuffixDoesNotChangeTheAmount() {
        val store = shop.copy(text = "便利店24", center = 600, left = 50, right = 270)
        val lines = listOf(header, store, amount.copy(text = "7.50"), done)
        val bill = requireNotNull(PaymentCapture.parse(lines, "wechat", now, "page").bill)
        assertEquals(7.50, bill.amount, 0.0)
        assertEquals("便利店24", bill.merchant)
        assertNull(PaymentCapture.parse(listOf(header, amount.copy(text = "便利店247.50")), "wechat", now, "page").bill)
    }

    @Test fun previewAndAutoUseSameScoresEvenOnCompactPages() {
        val lines = listOf(header, shop, amount, done)
        val layout = PaymentLayout.analyze(lines, mapOf(ScoreRule.ABOVE to 0))
        assertEquals(35, layout.candidates.single { it.value == "粮帮主" }.score)
        assertEquals("", ReceiptParser.imageDraft(lines, "wechat", now, layout = layout)!!.merchant)
        assertEquals("未知支出", PaymentCapture.parse(lines, "wechat", now, "page", layout).bill!!.merchant)
        val strict = PaymentLayout.analyze(lines, mapOf(ScoreRule.AMOUNT_MIN to 100, ScoreRule.LARGE to 0))
        assertNull(PaymentCapture.parse(lines, "wechat", now, "page", strict).bill)
        assertNull(ReceiptParser.imageDraft(lines, null, now, layout = strict))
    }

    @Test fun closeNamesNeedClearLeadAndPricesNeedConfirmation() {
        val lines = listOf(header, shop, amount, shop.copy(text = "另一家", center = 755))
        assertNull(PaymentLayout.analyze(lines).merchant)
        assertEquals("另一家", PaymentLayout.analyze(lines, mapOf(ScoreRule.BELOW to 60)).merchant)
        val competing = lines + amount.copy(text = "¥9.50", center = 900)
        assertTrue(PaymentLayout.analyze(competing, mapOf(ScoreRule.AMOUNT_MIN to 0)).ambiguous)
        val paid = lines + amount.copy(text = "实付 ¥6.50", center = 900)
        assertEquals(6.5, PaymentCapture.parse(paid, "wechat", now, "page").bill!!.amount, 0.0)
        for (label in listOf("已优惠", "红包", "原价", "余额", "优惠金额")) {
            val promo = listOf(header, shop.copy(text = label), amount)
            assertNull(PaymentCapture.parse(promo, "wechat", now, "page").bill)
        }
    }
}
