package com.friday.wimm

import com.friday.wimm.service.PaymentCapture
import com.friday.wimm.service.ReceiptParser
import com.friday.wimm.service.ReceiptParser.Line
import org.junit.Assert.*
import org.junit.Test

class PaymentLayoutTest {
    private val now = 1767225600000L
    private val header = Line("支付成功", 520, 225, 48, 715)
    private val name = Line("示例城市餐饮科技有限公司新街口分公司", 140, 490, 46, 1016)
    private val price = Line("¥16.80", 380, 640, 100, 770)
    private val layout = listOf(header, name, price)

    @Test fun screenshotIconAndCompanySuffixDoNotRequireCurrency() {
        val lines = ReceiptParser.correctImageLines(listOf(header.copy(text = "。支付成功"),
            name.copy(text = "示例餐饮料技有限公司分公司"), price.copy(text = "16.80"),
            Line("A摇一摇,有优惠", 355, 980, 50, 798)))
        val bill = requireNotNull(PaymentCapture.parse(lines, "wechat", now, "page_one").bill)
        assertEquals(16.80, bill.amount, 0.0)
        assertEquals("示例餐饮科技有限公司分公司", bill.merchant)
        assertEquals(bill.merchant, ReceiptParser.imageDraft(lines, null, now)!!.merchant)
    }

    @Test fun correctsMisreadMinusOnlyInPaidDetails() {
        val rows = listOf("全部账单", "示例餐饮科料技有限公司", "一23.40", "当前状态", "支付成功",
            "商戶至称", "示例餐饮料技有限公", "司", "交易单号", "ABCDE123456", "申请电子凭证")
        val lines = rows.mapIndexed { i, value -> Line(value, 50, 100 * i, 42) }
        val corrected = ReceiptParser.correctImageLines(lines)
        val bill = requireNotNull(ReceiptParser.imageDraft(corrected, null, now))
        assertEquals("示例餐饮科技有限公司", bill.merchant)
        val wrapped = corrected.filter { it.text != "司" }.map {
            if (it.text == "示例餐饮料技有限公") it.copy(text = "示例餐饮科技有限公") else it
        }
        assertEquals(bill.merchant, ReceiptParser.imageDraft(wrapped, null, now)!!.merchant)
        assertEquals("expense", bill.type)
        assertEquals(23.40, bill.amount, 0.0)
        assertNull(PaymentCapture.parse(corrected, "wechat", now, "p").bill)
        assertEquals("一23.40", ReceiptParser.correctImageLines(lines.drop(1))[1].text)
    }

    @Test fun changedButtonsAndBannersDoNotControlTheName() {
        for (channel in listOf("wechat", "alipay")) {
            for (footer in listOf("去看我的积分", "领取福利", "退出小程序", "关闭", "摇一摇，有优惠")) {
                val lines = (layout + Line(footer, 365, 1000, 43, 791)).reversed()
                val auto = requireNotNull(PaymentCapture.parse(lines, channel, now, "page_test").bill)
                assertEquals(name.text, auto.merchant)
                assertEquals(16.8, auto.amount, 0.0)
                assertEquals(name.text, ReceiptParser.imageDraft(lines, channel, now)!!.merchant)
            }
        }
    }

    @Test fun usesPlacementAndSizeEvenWithoutCurrencyOrCompanySuffix() {
        val lines = listOf(header, name.copy(text = "小鹿食堂", left = 480, right = 676),
            price.copy(text = "16.80"), Line("原价 ¥20.00", 390, 795, 33, 760),
            Line("已优惠 ¥3.20", 380, 855, 34, 771))
        val auto = requireNotNull(PaymentCapture.parse(lines, "wechat", now, "page_one").bill)
        assertEquals(16.8, auto.amount, 0.0)
        assertEquals("小鹿食堂", auto.merchant)
        assertEquals(16.8, ReceiptParser.imageDraft(lines, "wechat", now)!!.amount, 0.0)
        assertNull(PaymentCapture.parse(listOf(header, price.copy(text = "16.80", height = 35)), "wechat", now, "p").bill)
    }

    @Test fun competingValuesAndPromotionsCannotBecomeThePayment() {
        val other = Line("¥19.00", 420, 905, 90, 732)
        assertNull(PaymentCapture.parse(layout + other, "wechat", now, "p").bill)
        assertNull(ReceiptParser.imageDraft(layout + other, "wechat", now))
        assertNull(PaymentCapture.parse(listOf(header, other.copy(text = "优惠 ¥19.00")), "wechat", now, "p").bill)
        val actual = Line("实付 ¥15.00", 380, 748, 47, 759)
        val bill = requireNotNull(PaymentCapture.parse(layout + actual, "wechat", now, "p").bill)
        assertEquals(15.0, bill.amount, 0.0)
        assertTrue(bill.merchant.startsWith("未知"))
    }

    @Test fun rejectsAmbiguousOrUnrelatedNamesButKeepsTheAmount() {
        val second = name.copy(text = "街角便利店", center = 355)
        for (rows in listOf(layout + second, listOf(header, price, name.copy(text = "领取优惠")),
            listOf(header, price, name.copy(left = 0, right = 100)), listOf(header, price, name.copy(center = 1790)))) {
            val bill = requireNotNull(PaymentCapture.parse(rows, "wechat", now, "p").bill)
            assertEquals(16.8, bill.amount, 0.0)
            assertTrue(bill.merchant.startsWith("未知"))
        }
    }

    @Test fun refusesTwoReceiptsOrIndependentNumbersOnOneLine() {
        val repeated = layout + header.copy(center = 880) + price.copy(center = 995)
        assertNull(PaymentCapture.parse(repeated, "wechat", now, "p").bill)
        val split = layout + price.copy(text = "1", left = 250, right = 290)
        assertNull(PaymentCapture.parse(split, "wechat", now, "p").bill)
    }

    @Test fun acceptsNameBelowAndSameRowFragments() {
        val below = listOf(header, price, name.copy(center = 785))
        assertEquals(name.text, ReceiptParser.imageDraft(below, "wechat", now)!!.merchant)
        val fragments = listOf(header, name.copy(text = "示例城市餐饮科技", right = 513),
            name.copy(text = "有限公司新街口分公司", left = 515, center = 488),
            price.copy(text = "¥", right = 431, height = 70), price.copy(text = "16.80", left = 445))
        val bill = requireNotNull(PaymentCapture.parse(fragments, "wechat", now, "p").bill)
        assertEquals(name.text, bill.merchant)
        assertEquals(16.8, bill.amount, 0.0)
    }
}
