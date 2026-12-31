package com.friday.wimm

import com.friday.wimm.service.PaymentCapture
import com.friday.wimm.service.PaymentPageRules
import com.friday.wimm.service.ReceiptParser
import org.junit.Assert.*
import org.junit.Test

class PaymentCaptureTest {
    private val now = 1767225600000L
    private val name = "示例城市餐饮科技有限公司新街口分公司"
    private val success = listOf("10:15", "支付成功", name, "¥16.80")
    private val promo = listOf("摇一摇，有优惠", "返回商家")

    private fun image(rows: List<String>) = rows.mapIndexed { i, text ->
        ReceiptParser.Line(text, 120, i * 100, 45)
    }.reversed()

    @Test fun wechatBrandSuccessWorksWithoutPageText() {
        for (tail in listOf(promo, listOf("返回商家"), listOf("摇一摇", "有优惠", "完成"), listOf("完成"))) {
            val lines = image(success + tail)
            val result = PaymentCapture.parse(lines, "wechat", now, "page_one")
            val bill = requireNotNull(result.bill)
            assertFalse(result.retry)
            assertEquals(name, bill.merchant)
            assertEquals(16.80, bill.amount, 0.0)
            assertEquals("expense", bill.type)
            assertEquals("page_one", bill.transactionNo)
            assertEquals(now, bill.timestamp)
            assertEquals("accessibility", bill.dataSource)
            assertEquals(name, ReceiptParser.imageDraft(lines, "wechat", now)!!.merchant)
            assertFalse(result.reason.contains(name))
        }
        assertNull(PaymentPageRules.compactPayment((success + "优惠价 ¥1.00" + "返回商家").joinToString(" | ")))
    }

    @Test fun iconAndSpacedOcrTextRemainReadable() {
        val lines = image(listOf("✓ 支付成功", name, "￥", "16 ． 80", "摇一摇, 有优惠", "返回商家"))
        val bill = requireNotNull(PaymentCapture.parse(lines, "wechat", now, "page_one").bill)
        assertEquals(16.8, bill.amount, 0.0)
        assertEquals(name, bill.merchant)
    }

    @Test fun onlyKnownPaymentWindowsTriggerCapture() {
        assertTrue(PaymentCapture.eligible("wechat", "WalletBrandUI"))
        assertTrue(PaymentCapture.eligible("alipay", "NResPageActivity"))
        assertTrue(PaymentCapture.eligible("wechat", "WalletPayResultUI"))
        for (other in listOf("WalletPasswordUI", "PayResultLogin", "ChattingUI", "WalletCollectQrCodeUI",
            "WxaLiteAppTransparentLiteUI", "WalletOfflineEntranceUI", "LauncherUI")) {
            assertFalse(other, PaymentCapture.eligible("wechat", other))
        }
        assertFalse(PaymentCapture.eligible("alipay", "WalletBrandUI"))
    }

    @Test fun boundedBackoffAndOnlyIncompleteResultsRetry() {
        assertEquals(listOf(450L, 800L, 1400L, 2400L, 3800L, null), (1..6).map(PaymentCapture::delayFor))
        for (rows in listOf(emptyList(), listOf("载入中"), listOf("支付中"), listOf("支付成功"), listOf("支付成功", "商户名称", "餐厅"))) {
            val result = PaymentCapture.parse(image(rows), "wechat", now, "page_one")
            assertTrue(result.reason, result.retry)
            assertNull(result.bill)
        }
        for (blocked in listOf("账单详情", "交易记录", "支付密码", "支付中 | 请输入密码", "验证码", "确认付款", "已取消", "支付失败",
            "支付时间 2020-01-01 10:15", "支付时间 未知")) {
            val result = PaymentCapture.parse(image(listOf(blocked) + success + promo), "wechat", now, "page_one")
            assertNull(blocked, result.bill)
            assertFalse(blocked, result.retry)
        }
    }

    @Test fun keepsRealOrderAndRejectsConflictingChannelsAndAmounts() {
        val rows = listOf("支付成功", "¥16.80", "商户名称", name, "交易单号", "ORDER123456")
        val bill = PaymentCapture.parse(image(rows), "wechat", now, "page_one").bill!!
        assertEquals("ORDER123456", bill.transactionNo)
        assertNull(PaymentCapture.parse(image(rows + "支付宝"), "wechat", now, "page_one").bill)
        assertNull(PaymentCapture.parse(image(rows + "-12.00"), "wechat", now, "page_one").bill)
    }
}
