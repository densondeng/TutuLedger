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

    @Test fun roundIconBeforeSuccessKeepsTheStoreAndPrice() {
        val rows = listOf("21:44 支", "o支付成功", "零食有鸣", "¥4.90", "完成")
        for (title in listOf("o支付成功", "O支付成功", "o 支付成功", "0支付成功", "支付成功",
            "oo支付成功", "◎ 支付成功！", "【支付成功】", "✅支付成功 ✓", "。○支付成功。", "★0 支付成功 ★")) {
            val page = rows.map { if (it == "o支付成功") title else it }
            val lines = ReceiptParser.correctImageLines(image(page))
            val draft = requireNotNull(ReceiptParser.imageDraft(lines, "wechat", now))
            val auto = requireNotNull(PaymentCapture.parse(lines, "wechat", now, "page_store").bill)
            assertEquals(title, "零食有鸣", com.friday.wimm.service.PaymentLayout.analyze(lines).merchant)
            assertEquals(4.90, draft.amount, 0.0)
            assertEquals(4.90, auto.amount, 0.0)
            assertEquals("expense", auto.type)
            assertEquals("expense", draft.type)
            assertEquals(0L, draft.timestamp)
            assertEquals("零食有鸣", draft.merchant)
            assertEquals("零食有鸣", auto.merchant)
            assertEquals("零食有鸣" to 4.90, PaymentPageRules.compactPayment(page.joinToString(" | ")))
            assertEquals("零食有鸣", ReceiptParser.imageDraft(lines, null, now)!!.merchant)
        }
        for (title in listOf("o支付失败", "o支付中", "o待支付", "o确认支付")) {
            val invalid = rows.map { if (it == "o支付成功") title else it }
            assertNull(PaymentCapture.parse(image(invalid), "wechat", now, "page_store").bill)
        }
        for (text in listOf("未支付成功", "尚未支付成功", "支付成功后领取奖励", "支付成功了吗", "¥3.00支付成功")) {
            assertNull(text, PaymentPageRules.compactPayment("$text | 零食有鸣 | ¥4.90 | 完成"))
        }
        for (title in listOf("未支付成功", "尚未支付成功", "没有支付成功", "支付成功后", "是否支付成功", "支付成功了吗")) {
            val invalid = image(rows.map { if (it == "o支付成功") title else it })
            assertNull(title, PaymentCapture.parse(invalid, "wechat", now, "page_store").bill)
            assertNull(title, ReceiptParser.imageDraft(invalid, "wechat", now))
        }
        assertNull(PaymentCapture.parse(image(rows + "¥6.00"), "wechat", now, "page_store").bill)
    }

    @Test fun shortMerchantOnCompactWechatReceipt() {
        val lines = image(listOf("支付成功", "粮帮主", "¥7.50", "完成"))
        val draft = requireNotNull(ReceiptParser.imageDraft(lines, "wechat", now))
        assertEquals("粮帮主", draft.merchant)
        assertEquals(7.50, draft.amount, 0.0)
        assertEquals("expense", draft.type)
        assertEquals(0L, draft.timestamp)
        val bill = requireNotNull(PaymentCapture.parse(lines, "wechat", now, "page_one").bill)
        assertEquals(draft.merchant, bill.merchant)
        assertEquals(draft.amount, bill.amount, 0.0)
        assertEquals(draft.type, bill.type)
    }

    @Test fun misreadSuccessRequiresACompleteUnambiguousImage() {
        val rows = listOf("支付或功", "粮帮主", "¥7.50", "完成")
        val corrected = ReceiptParser.correctImageLines(image(rows))
        val bill = requireNotNull(PaymentCapture.parse(corrected, "wechat", now, "page_one").bill)
        assertEquals("粮帮主", bill.merchant)
        assertEquals(7.50, bill.amount, 0.0)
        assertNull(ReceiptParser.draft(rows, "wechat", now))
        for (invalid in listOf(rows.dropLast(1), rows + "¥2.00", listOf("¥2.00") + rows,
            listOf("当前状态") + rows, listOf("待支付") + rows, listOf("支付失败") + rows,
            listOf("支付中") + rows.drop(1), listOf("支付或功", "领取优惠", "¥7.50", "完成"))) {
            val lines = image(invalid)
            assertEquals(lines, ReceiptParser.correctImageLines(lines))
            assertNull(PaymentCapture.parse(lines, "wechat", now, "page_one").bill)
        }
    }

    @Test fun compactWechatReceiptWithSplitImageText() {
        val lines = listOf(
            ReceiptParser.Line("支付", 440, 200, 48, 536), ReceiptParser.Line("成功", 540, 201, 48, 636),
            ReceiptParser.Line("粮", 480, 400, 40, 520), ReceiptParser.Line("帮主", 522, 400, 40, 602),
            ReceiptParser.Line("¥7", 380, 600, 100, 490), ReceiptParser.Line(".50", 492, 603, 100, 690),
            ReceiptParser.Line("完成", 480, 1800, 46, 575)
        ).reversed()
        val corrected = ReceiptParser.correctImageLines(lines)
        val draft = requireNotNull(ReceiptParser.imageDraft(corrected, "wechat", now))
        assertEquals("粮帮主", draft.merchant)
        assertEquals(7.50, draft.amount, 0.0)
        val bill = requireNotNull(PaymentCapture.parse(corrected, "wechat", now, "page_one").bill)
        assertEquals(draft.merchant, bill.merchant)
        assertEquals(draft.amount, bill.amount, 0.0)
        val extra = ReceiptParser.Line("1", 340, 600, 100, 379)
        val numbers = lines.map { if (it.text == "¥7") it.copy(text = "7") else it } + extra
        assertEquals(numbers, ReceiptParser.correctImageLines(numbers))
    }

    @Test fun onlyKnownPaymentWindowsTriggerCapture() {
        assertTrue(PaymentCapture.eligible("wechat", "WalletBrandUI"))
        assertTrue(PaymentCapture.eligible("wechat", "WalletMerchantPayUI"))
        assertFalse(PaymentCapture.eligible("alipay", "WalletMerchantPayUI"))
        assertFalse(PaymentCapture.eligible("wechat", "WalletMerchantPayPasswordUI"))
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
