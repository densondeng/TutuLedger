package com.friday.wimm

import com.friday.wimm.service.*
import com.friday.wimm.service.ReceiptParser.Line
import org.junit.Assert.*
import org.junit.Test

class ReceiptVariationTest {
    private val now = 1767225600000L
    private fun image(vararg rows: String) = rows.mapIndexed { i, value ->
        Line(value, 120, i * 95, 45, 300)
    }

    @Test fun decimalFragmentsAndWideDigits() {
        for (lines in listOf(image("支付成功", "零食有鸣", "¥4", ".90", "完成"),
            image("支付成功", "零食有鸣", "￥４．９０", "完成"),
            image("支付成功", "零食有鸣", "￥４", "．９０", "完成"))) {
            assertEquals(4.9, PaymentCapture.parse(lines, "wechat", now, "page_one").bill!!.amount, 0.0)
            assertEquals(4.9, ReceiptParser.imageDraft(lines, null, now)!!.amount, 0.0)
        }
        for (lines in listOf(image("支付成功", "零食有鸣", "¥4", ".901"),
            image("支付成功", "零食有鸣", "¥4") + Line(".90", 820, 680, 40))) {
            assertNull(PaymentCapture.parse(lines, "wechat", now, "page_one").bill)
            assertNull(ReceiptParser.imageDraft(lines, "wechat", now))
        }
        assertNull(PaymentRules.parse("支付成功 | 零食有鸣 | ¥4 | .90", "wechat", "accessibility", now, null).bill)
    }

    @Test fun titleButtonAndMerchantVariants() {
        for (header in listOf("已支付", "微信支付成功", "支付成功", "付款成功", "扣款成功", "消费成功", "收款成功")) {
            for (button in listOf("完成！", "已完成", "返回", "关闭", "返回商家")) {
                val lines = image(header, "零食有鸣", "4.90", button)
                val auto = requireNotNull(PaymentCapture.parse(lines, "wechat", now, "page_one").bill) { header + button }
                assertEquals(header, "零食有鸣", auto.merchant)
                assertEquals(if (header == "收款成功") "income" else "expense", auto.type)
            }
        }
        for (name in listOf("杭州银行食堂", "幸福服务站", "小区便利店（会员店）", "成功便利店", "社区服务中心", "立减咖啡", "711")) {
            val lines = image("支付", "成功", name, "¥4.90", "完成")
            assertEquals(name, name, PaymentCapture.parse(lines, "wechat", now, "page_one").bill?.merchant)
            assertEquals(name, name, ReceiptParser.imageDraft(lines, null, now)?.merchant)
        }
    }

    @Test fun promotionIsLocalButSafetyIsGlobal() {
        val header = image("支付成功", "零食有鸣", "¥4.90", "完成")
        for (tail in listOf(listOf("更多推荐", "广告", "¥99.00"), listOf("支付成功后可开发票"),
            listOf("广告"), listOf("支付成功后可领取积分"))) {
            val lines = header + tail.mapIndexed { i, s -> Line(s, 120, 500 + i * 95, 45) }
            val auto = requireNotNull(PaymentCapture.parse(lines, "wechat", now, "page_one").bill)
            assertEquals(4.90, auto.amount, 0.0)
            assertEquals("零食有鸣", ReceiptParser.imageDraft(lines, "wechat", now)!!.merchant)
            assertTrue(PaymentLayout.analyze(lines).candidates.any { it.exclusion == "推广区" })
        }
        for (unsafe in listOf("支付失败", "未支付成功", "支付密码", "交易关闭", "支付中", "待付款", "验证码",
            "支付成功", "付款时间 昨天 15:00", "是否支付成功")) {
            val lines = image("支付成功", "零食有鸣", "¥4.90", "完成", "更多推荐", unsafe)
            assertNull(unsafe, PaymentCapture.parse(lines, "wechat", now, "page").bill)
        }
        assertNull(PaymentCapture.parse(image("支付成功", "更多推荐", "广告", "¥9.90"), "wechat", now, "page").bill)
    }

    @Test fun uncertainDirectionIsForManualReviewOnly() {
        for (title in listOf("交易成功", "支付成攻")) {
            val lines = image(title, "粮帮主", "¥7.50", "完成")
            assertNull(PaymentCapture.parse(lines, "wechat", now, "page_one").bill)
            assertNull(ReceiptParser.imageDraft(lines, "wechat", now, liveOnly = true))
            val row = requireNotNull(ReceiptParser.imageDraft(lines, "wechat", now))
            assertEquals("", row.type)
            assertEquals("粮帮主", row.merchant)
            assertEquals(7.50, row.amount, 0.0)
        }
    }

    @Test fun splitNegationAndExtraMetroFareNeverAutoRecord() {
        for (lines in listOf(image("未", "支付", "成功", "粮帮主", "¥7.50", "完成"),
            image("出站成功", "支付成功:¥3", "兴东-宝安中心", "¥5.00"),
            image("支付成功", "零食有鸣", "¥4.90", "领取优惠", "¥9.00"))) {
            assertNull(PaymentCapture.parse(lines, "wechat", now, "page").bill)
        }
    }

    @Test fun customKeywordPenaltyCanBePreviewed() {
        val lines = image("支付成功", "粮帮主", "¥7.50", "完成")
        val words = MerchantWords(penalty = "粮帮,其他")
        val layout = PaymentLayout.analyze(lines, mapOf(ScoreRule.PENALTY to 35), words)
        assertNull(layout.merchant)
        assertEquals(-35, layout.candidates.single { it.value == "粮帮主" }.factors[ScoreRule.PENALTY])
        assertTrue(layout.candidates.any { it.value == "完成" && it.exclusion == "页面按钮" })
        assertEquals("粮帮主", PaymentLayout.analyze(lines).merchant)
    }

    @Test fun decoratedMetroFaresAndRouteNames() {
        for (title in listOf("o支付成功:¥3.0", "✓支付成功:¥3", "支付成功:¥3.00！", "支付成功:￥３．００")) {
            for ((route, name) in mapOf("机场-T3航站楼" to "机场-T3航站楼", "兴东～宝安中心" to "兴东-宝安中心",
                "兴东-宝安中心（地铁）" to "兴东-宝安中心")) {
                val lines = image("出站成功", title, "完成", route, "更多推荐", "广告", "¥99.00")
                val auto = requireNotNull(PaymentCapture.parse(lines, "wechat", now, "page").bill)
                assertEquals(name, auto.merchant)
                assertEquals(3.0, auto.amount, 0.0)
                assertEquals("交通", auto.suggestedCategory)
            }
        }
    }
}
