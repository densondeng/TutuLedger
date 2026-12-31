package com.friday.wimm

import com.friday.wimm.service.PaymentRules
import com.friday.wimm.service.ReceiptParser
import com.friday.wimm.service.ReceiptParser.Line
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ReceiptParserTest {
    private val now = LocalDateTime.of(2026, 12, 30, 12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val details = listOf("账单详情", "东门便利店", "− 12.30", "当前状态", "支付成功",
        "支付时间", "2025年12月9日 18：05：01", "交易单号", "4200123456789012345678", "商户单号", "00009999")

    @Test fun originalDateIsUsedOnlyForReviewedImports() {
        val row = ReceiptParser.draft(details, "wechat", now)!!
        assertEquals(12.30, row.amount, 0.0)
        assertEquals("东门便利店", row.merchant)
        assertEquals("expense", row.type)
        assertEquals("4200123456789012345678", row.transactionNo)
        assertEquals(LocalDateTime.of(2025,12,9,18,5,1).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), row.timestamp)
        assertNull(PaymentRules.parse(details.joinToString(" | "), "wechat", "accessibility", now, "page_test").bill)
    }

    @Test fun missingFieldsNeverDefaultToCurrentTimeOrExpense() {
        val partial = ReceiptParser.draft(listOf("账单详情", "交易单号", "1234567890", "付款时间 12:30"), null, now)!!
        assertEquals(0L, partial.timestamp)
        assertEquals("", partial.type)
        assertEquals("", partial.source)
        assertEquals(0.0, partial.amount, 0.0)
        assertEquals(0L, ReceiptParser.draft(details + listOf("交易时间", "2026-12-29 08:00:00"), "wechat", now)!!.timestamp)
    }

    @Test fun rejectUnrelatedFailedOrMultipleBills() {
        for (rows in listOf(listOf("聊天", "余额", "¥23.00"), details + "已取消", details + "支付密码验证码",
            details + "+23.00", details + "交易单号 420000009999", emptyList())) {
            assertNull(ReceiptParser.draft(rows, "wechat", now))
        }
    }

    @Test fun incomeAndSplitFields() {
        val bill = ReceiptParser.draft(listOf("支付宝", "交易详情", "＋", "1,234.56", "交易对方", "小李",
            "交易时间：2026-12-20", "12:33:44"), null, now)!!
        assertEquals(1234.56, bill.amount, 0.0)
        assertEquals("income", bill.type)
        assertEquals("alipay", bill.source)
        assertEquals("小李", bill.merchant)
        assertTrue(bill.timestamp > 0)
    }

    @Test fun labelsComeBeforeValuesOnSameLine() {
        val lines = ReceiptParser.readingOrder(listOf(Line("12.34元", 400, 101, 40),
            Line("实付金额", 50, 105, 35), Line("付款成功", 30, 50, 40)))
        assertEquals(listOf("付款成功", "实付金额", "12.34元"), lines)
        assertEquals(12.34, ReceiptParser.draft(lines, "wechat", now)!!.amount, 0.0)
    }

    @Test fun currentAppIsNotNecessarilyThePaymentChannel() {
        val imageInChat = ReceiptParser.draft(details + "支付宝", "wechat", now)!!
        assertEquals("alipay", imageInChat.source)
        assertEquals("wechat", ReceiptParser.draft(details + "微信支付", null, now)!!.source)
        val other = ReceiptParser.draft(listOf("扣款成功", "实付金额 24.70", "商户名称", "小吃店"), null, now)!!
        assertEquals("", other.source)
        assertEquals("expense", other.type)
        assertEquals("小吃店", other.merchant)
        assertEquals(24.70, other.amount, 0.0)
        assertNull(ReceiptParser.draft(details + "验证码", null, now))
    }

    @Test fun screenshotOnlyFillsGapsForTheSameBill() {
        val image = ReceiptParser.draft(details, "wechat", now)!!
        val text = image.copy(merchant = "", timestamp = 0L)
        assertEquals(image, ReceiptParser.combine(text, image))
        assertEquals(image, ReceiptParser.combine(null, image))
        assertEquals(text, ReceiptParser.combine(text, null))
        for (other in listOf(image.copy(transactionNo = "another"), image.copy(amount = 99.0),
            image.copy(source = "alipay"), image.copy(type = "income"))) {
            assertEquals(text, ReceiptParser.combine(text, other))
        }
    }

    @Test fun duplicateChecksCoverMultipleSourcesAndMissingOrder() {
        val bill = ReceiptParser.draft(details, "wechat", now)!!
        val existing = bill.copy(dataSource = "notification", timestamp = bill.timestamp + 2000)
        assertTrue(ReceiptParser.duplicate(existing, bill.copy(timestamp = now)))
        assertTrue(ReceiptParser.duplicate(existing.copy(transactionNo = "notify_x", merchant = "未知支出"), bill))
        assertFalse(ReceiptParser.duplicate(existing, bill.copy(transactionNo = "different-order")))
        assertFalse(ReceiptParser.duplicate(existing, bill.copy(source = "alipay")))
        assertFalse(ReceiptParser.duplicate(existing, bill.copy(transactionNo = null, timestamp = now)))
    }

    @Test fun wechatDetailExcludesMiniProgramAndJoinsWrappedCompany() {
        val rows = listOf("全部账单", "示例科料技有限公司", "-13.20", "当前状态", "支付成功",
            "商戶全称", "示例利技有限公", "司", "收单机构", "某支付公司",
            "交易单号", "1234567890123", "商户单号", "9876543210", "商家小程序")
        val bill = ReceiptParser.draft(rows, null, now, fromImage = true)!!
        assertEquals("示例科技有限公司", bill.merchant)
        assertEquals("wechat", bill.source)
        assertEquals("1234567890123", bill.transactionNo)
        assertEquals("示例利技有限公司", ReceiptParser.draft(rows, null, now)!!.merchant)
    }

    @Test fun miniProgramLinkNeverBecomesMerchant() {
        val rows = listOf("账单详情", "支付成功", "¥1.00", "商家小程序", "某品牌")
        assertEquals("", ReceiptParser.draft(rows, "wechat", now)!!.merchant)
    }
}
