package com.friday.wimm

import com.friday.wimm.data.model.CategoryRules
import com.friday.wimm.data.model.defaultKeywords
import com.friday.wimm.service.PaymentCapture
import com.friday.wimm.service.PaymentLayout
import com.friday.wimm.service.PaymentPageRules
import com.friday.wimm.service.PaymentRules
import com.friday.wimm.service.ReceiptImport.PendingReviews
import com.friday.wimm.service.ReceiptImport.Review
import com.friday.wimm.service.ReceiptParser
import com.friday.wimm.service.ReceiptParser.Line
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class WechatPaymentTest {
    private val paid = LocalDateTime.of(2025, 5, 10, 14, 12, 9).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val now = paid + 57000
    private val success = listOf("14:12", "支付成功", "零食示例店", "¥4.90", "完成")
    private val detail = listOf("14:13", "零食示例店", "喜欢", "附近门店", "小程序", "会员日88折", "交易详情",
        "-4.90", "零食示例店", "当前状态", "支付成功", "支付时间", "2025年5月10日 14:12:09",
        "商品", "零售商品", "商户全称", "零食示例店商业管理有限公司", "收单机构", "某支付公司",
        "交易单号", "TEST123456789", "商户单号", "可在支持的商户扫码退款")
    private val ads = listOf("甲站-乙站", "更多推荐", "天天兑福利", "广告", "最高可", "￥45.0元", "进入小游戏")

    private fun image(rows: List<String>, live: Boolean = false) = ReceiptParser.imageDraft(
        rows.mapIndexed { i, text -> Line(text, 100, i * 60, 40) }.reversed(), "wechat", now, live)

    @Test fun metroWithoutStationSuffixUsesRouteBeforeRecommendations() {
        val rows = listOf("19:56 &", "出站成功", "支付成功:¥ 3.00", "兴东-宝安中心", "更多推荐", "搜地点去导航",
            "天天兑福利", "规划最住路线", "兔费换出行优惠券", "愛還传系列", "皮肤上新", "免費颌取", "36令圖05",
            "广告,", "42415", "-6000000o", "55", "E本e00090", "带賴子,不洗牌,贏到麻!", "进入小游戏", "雀娱麻将")
        val lines = rows.mapIndexed { i, text -> Line(text, 100, i * 60, 40) }
        val layout = PaymentLayout.analyze(lines)
        val auto = requireNotNull(PaymentCapture.parse(lines, "wechat", now, "page_metro").bill)
        val draft = requireNotNull(ReceiptParser.imageDraft(lines, null, now))
        val manual = requireNotNull(image(rows))
        for (bill in listOf(auto, draft, manual)) {
            assertEquals(3.0, bill.amount, 0.0)
            assertEquals("expense", bill.type)
            assertEquals("兴东-宝安中心", bill.merchant)
            assertEquals("交通", CategoryRules(keywords = defaultKeywords).categoryFor(bill, emptyMap()))
            assertEquals("个人分类", CategoryRules().categoryFor(bill.copy(categoryId = 9L), mapOf(9L to "个人分类")))
        }
        assertEquals(0L, draft.timestamp)
        assertEquals(now, auto.timestamp)
        assertFalse(layout.reason.contains("不属于"))
        assertEquals("兴东-宝安中心", image(rows.take(3) + listOf("兴东", "—", "宝安中心"))!!.merchant)
        assertEquals("地铁出站（商户未知）", image(rows.take(3) + listOf("更多推荐", "游戏-商城"))!!.merchant)
        assertNull(image(listOf("出站成功", "兴东-宝安中心", "更多推荐", "支付成功:¥3.00")))
        assertNull(image(listOf("出站成功", "支付失败:¥3.00", "兴东-宝安中心")))
    }

    @Test fun exitUsesOnlyPriceNextToSuccess() {
        for (fare in listOf(listOf("支付成功:￥3.00"), listOf("支付成功", "：", "¥", "3.00"), listOf("支付成功：¥3 . 00"))) {
            val rows = listOf("09:30", "出站成功") + fare + ads
            val bill = requireNotNull(image(rows))
            assertEquals(3.0, bill.amount, 0.0)
            assertEquals("expense", bill.type)
            assertEquals("甲站-乙站", bill.merchant)
            assertEquals(0L, bill.timestamp)
            val result = PaymentRules.parse(rows.joinToString(" | "), "wechat", "accessibility", now, "page_test")
            assertEquals(3.0, result.bill!!.amount, 0.0)
            for (field in listOf("3.00", "45.0", "甲站")) assertFalse(result.reason.contains(field))
        }
        val mixed = image(listOf("出站成功", "支付成功：¥3", ".00", "甲站-乙站", "更多推荐",
            "商户名称", "推荐商家", "交易单号", "ADVERT1234", "支付时间", "昨天 09:30", "促销价¥3.00"))!!
        assertEquals(3.0, mixed.amount, 0.0)
        assertEquals("甲站-乙站", mixed.merchant)
        assertEquals(0L, mixed.timestamp)
        assertNull(mixed.transactionNo)
        for (fare in listOf("支付成功", "支付成功:¥", "支付失败:¥3.00", "支付成功:¥3.001", "支付成功:¥0.00")) {
            assertNull(image(listOf("出站成功", fare) + ads))
            assertNull(image(listOf("出站成功", fare, "甲站-乙站", "¥45.00")))
        }
    }

    @Test fun iconNoiseAndTransitClassificationKeepTheRoute() {
        val store = image(listOf("14:12 支", "0支付成功", "|零食示例店", "¥4.90", "完成"))
        assertEquals(image(success), store)
        val trip = requireNotNull(image(listOf("09:30", "S出站成功", "支付成功:¥ 3.00") + ads))
        assertEquals(3.0, trip.amount, 0.0)
        assertEquals("交通", CategoryRules(keywords = defaultKeywords).categoryFor(trip, emptyMap()))
        assertEquals("甲站-乙站", trip.merchant)
        assertEquals(0L, trip.timestamp)
        assertEquals("地铁出站（商户未知）", image(listOf("出站成功", "支付成功:¥3.00", "更多推荐", "地铁商城"))!!.merchant)
    }

    @Test fun compactSuccessKeepsTheStoreAndLeavesTimeForReview() {
        for (price in listOf(listOf("¥4.90"), listOf("￥", "4.90"), listOf("4.90"))) {
            val rows = success.take(3) + price + "完成"
            val bill = requireNotNull(image(rows))
            assertEquals("零食示例店", bill.merchant)
            assertEquals("expense", bill.type)
            assertEquals(4.9, bill.amount, 0.0)
            assertEquals(0L, bill.timestamp)
            val auto = PaymentRules.parse(rows.joinToString(" | "), "wechat", "accessibility", now, "page_test")
            assertEquals(bill.merchant, auto.bill!!.merchant)
            assertFalse(auto.reason.contains(bill.merchant))
            assertFalse(auto.reason.contains("4.90"))
        }
        for (name in listOf("领取优惠", "更多推荐", "银行卡", "微信支付", "完成", "￥3.00")) {
            assertNull(PaymentPageRules.compactPayment("支付成功 | $name | ¥4.90 | 完成"))
        }
    }

    @Test fun evenRecentDetailIsManualOnlyAndUsesTheOriginalTimeAndOrder() {
        val bill = requireNotNull(ReceiptParser.draft(detail, null, now, fromImage = true))
        assertEquals("wechat", bill.source)
        assertEquals("零食示例店", bill.merchant)
        assertEquals(paid, bill.timestamp)
        assertEquals("TEST123456789", bill.transactionNo)
        assertEquals(4.90, bill.amount, 0.0)
        assertEquals("expense", bill.type)
        val split = detail.flatMap { if (it == "-4.90") listOf("−", "4.90") else listOf(it) }
        assertEquals(bill, image(split))
        assertNull(image(detail, live = true))
        assertNull(PaymentRules.parse(detail.joinToString(" | "), "wechat", "accessibility", now, "page_test").bill)
        assertTrue(ReceiptParser.duplicate(image(success)!!.copy(timestamp = paid + 500, transactionNo = "page_x"), bill))
        assertFalse(ReceiptParser.duplicate(bill.copy(transactionNo = "TEST987654321"), bill))
    }

    @Test fun laterDetailUpgradesOnePendingResultAndNextTripDoesNotDiscardIt() {
        val pending = PendingReviews()
        val first = Review(image(success)!!, 1L, paid + 10000L)
        val second = Review(image(detail)!!, 2L, now)
        val trip = Review(image(listOf("出站成功", "支付成功：¥3.00") + ads)!!, 3L, now + 40000000)
        assertEquals(first, pending.offer(first))
        assertEquals(second, pending.offer(second))
        assertEquals(second, pending.offer(first.copy(scannedAt = now + 1000)))
        assertEquals(trip, pending.offer(trip))
        assertFalse(pending.compareAndSet(first, null))
        assertTrue(pending.compareAndSet(trip, null))
        assertEquals(second, pending.value)
        assertTrue(pending.compareAndSet(second, null))
        assertNull(pending.value)
    }

    @Test fun distinctOrdersAndHistoricalReceiptsAreKeptSeparateAndCapacityIsBounded() {
        val pending = PendingReviews()
        val first = Review(image(success)!!, 1L, paid + 10000L)
        pending.offer(first)
        val bill = image(detail)!!
        val others = (2L..5L).map { Review(bill.copy(transactionNo = "TEST0000$it", timestamp = paid - 86400000L), it, now) }
        for (review in others) assertEquals(review, pending.offer(review))
        assertNull(pending.offer(first.copy(trace = 6L, scannedAt = now + 900000)))
        for (review in others.reversed()) assertTrue(pending.compareAndSet(review, null))
        assertEquals(first, pending.value)
    }
}
