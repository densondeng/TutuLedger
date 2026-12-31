package com.friday.wimm

import com.friday.wimm.service.PaymentPageFields
import com.friday.wimm.service.PaymentPageRules
import com.friday.wimm.service.PaymentRules
import com.friday.wimm.service.ReceiptParser
import com.friday.wimm.service.ReceiptParser.Line
import org.junit.Assert.*
import org.junit.Test

class PaymentResultTest {
    private val now = 1767225600000L
    private val lines = listOf(
        Line("回首页", 940, 258, 40), Line("支付成功", 490, 350, 42), Line("¥2.90", 410, 500, 100),
        Line("获得森林能量", 440, 620, 36), Line("¥ 2.90", 967, 720, 36), Line("示例零食店", 74, 723, 39),
        Line("交易方式", 73, 794, 38), Line("示例银行信用购", 785, 795, 38), Line("完成", 528, 2252, 48)
    )

    @Test fun alipayWindowStillRequiresCompletedPaymentAndSafeControls() {
        assertTrue(PaymentPageRules.isAlipayResult("alipay", "NResPageActivity"))
        assertFalse(PaymentPageRules.isAlipayResult("wechat", "NResPageActivity"))
        assertFalse(PaymentPageRules.isAlipayResult("alipay", "SchemeLauncherActivity"))
        val fields = PaymentPageFields()
        val success = "支付成功 | ¥ | 2.90 | 完成"
        assertTrue(PaymentPageRules.allowsCapture(success, fields))
        for (other in listOf("付款码 ¥2.90", "确认支付", "账单详情 | $success", "验证码 | $success",
            "$success | 已取消", "交易记录 | $success", "$success | 退款中", "支付密码 | $success")) {
            assertFalse(other, PaymentPageRules.allowsCapture(other, fields))
        }
        fields.add("测试".repeat(2100))
        assertFalse(PaymentPageRules.allowsCapture(success, fields))
        val password = PaymentPageFields().apply { skippedInputs++ }
        assertFalse(PaymentPageRules.allowsCapture(success, password))
    }

    @Test fun splitTextAndRepeatedPriceIdentifyUnlabelledMerchant() {
        for (detail in listOf("示例零食店 | ¥2.90", "示例零食店 | ￥ | 2.90", "示例零食店 | 2.90", "示例零食店 ¥ 2.90", "示例零食店\n¥2.90")) {
            val text = "支付成功 | ¥ | 2.90 | 获得森林能量 | $detail | 交易方式 | 示例银行信用购 | 完成"
            val decision = PaymentRules.parse(text, "alipay", "accessibility", now, "page_one")
            val bill = requireNotNull(decision.bill)
            assertEquals(2.90, bill.amount, 0.0)
            assertEquals("expense", bill.type)
            assertEquals("示例零食店", bill.merchant)
            assertFalse(decision.reason.contains(bill.merchant))
            assertEquals("示例零食店", ReceiptParser.draft(text.split(" | "), "alipay", now)!!.merchant)
        }
    }

    @Test fun bankOffersAndOtherAmountsDoNotBecomeMerchants() {
        for (detail in listOf("获得森林能量 | ¥2.90", "示例银行信用购 | ¥2.90", "去领取 | ¥2.90",
            "示例零食店 | ¥12.90", "优惠 | ¥2.90", "1000 | ¥2.90")) {
            assertNull(PaymentPageRules.merchantFromText("支付成功 | ¥2.90 | $detail | 交易方式", 2.9))
        }
    }

    @Test fun imageRequiresAlignedUniqueAmountAndDoesNotUseStatusBarTime() {
        val bill = requireNotNull(ReceiptParser.imageDraft(lines, null, now))
        assertEquals("示例零食店", bill.merchant)
        assertEquals("alipay", bill.source)
        assertEquals(2.9, bill.amount, 0.0)
        assertEquals(0L, bill.timestamp)
        val apart = lines.map { if (it.text == "示例零食店") it.copy(center = 672) else it }
        assertEquals("", ReceiptParser.imageDraft(apart, "alipay", now)!!.merchant)
        assertNull(PaymentPageRules.merchantFromImage(lines + Line("其他店", 50, 720, 35), 2.9))
        assertNull(PaymentPageRules.merchantFromImage(lines, 3.0))
        assertNull(ReceiptParser.imageDraft(lines + Line("账单详情", 12, 80, 30), "alipay", now, liveOnly = true))
        assertNull(ReceiptParser.imageDraft(lines + Line("支付时间 2025-01-01 12:30", 12, 875, 30), "alipay", now, liveOnly = true))
    }

    @Test fun supplementChecksOriginalPaymentBeforeFillingMerchant() {
        val original = PaymentRules.parse("支付成功 | ￥2.90", "alipay", "accessibility", now, "page_1").bill!!
        val image = requireNotNull(ReceiptParser.imageDraft(lines, "alipay", now, liveOnly = true))
        assertEquals("示例零食店", PaymentPageRules.confirmedMerchant(original, image))
        for (other in listOf(image.copy(amount = 5.0), image.copy(source = "wechat"), image.copy(type = "income"),
            image.copy(timestamp = now - 120001L), image.copy(merchant = ""))) {
            assertNull(PaymentPageRules.confirmedMerchant(original, other))
        }
        assertNull(PaymentPageRules.confirmedMerchant(original.copy(transactionNo = "11111111"), image.copy(transactionNo = "22222222")))
    }
}
