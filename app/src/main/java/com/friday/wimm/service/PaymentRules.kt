package com.friday.wimm.service

import com.friday.wimm.data.model.Transaction
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

object PaymentRules {
    private val failed = Regex("支付失败|付款失败|交易关闭|已取消|待支付|待付款|支付中|待确认|退款中")
    private val offerButton = Regex("""(?:^|\|)\s*领取优惠\s*(?=\||$)""")
    private val promotion = Regex("领取优惠|限时抢|立减券|广告")
    private val receipt = Regex("(?:对方|收款方)已(?:经)?(?:确认)?收款|已收款[，, ]*你(?:的|发起的)转账|已收取你(?:的|发起的)转账|已领取你(?:的|发起的)转账|你(?:的|发起的)转账.*已(?:经)?由对方收款|对方已收钱|已被对方领取|对方已接收|你(?:的|发起的)转账.*已(?:被|收款)|已领取你(?:的|发出)的?红包")
    private val income = Regex("你已收到转账|你已收款|到账成功|收款到账|已到账|收款成功|成功收款|已收钱|已收款|向你付款|退款成功|已存入零钱|收到转账|转账到账|红包已领取")
    private val expense = Regex("支付成功|付款成功|消费成功|转账成功|转账已支付|已成功转账|扣款成功|已扣款|已付款|已支付|已转账|支付凭证|向[^|，,。]{1,40}付款|付款给")
    private const val NUMBER = """([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(?:\.([0-9]{1,2}))?(?![0-9.,])"""
    private val actual = Regex("""(?:实付(?:金额)?|实际支付|实际付款|支付金额|到账金额|收款金额|转账金额|已支付|已付款|支付成功|付款成功)[：:\s|¥￥]*""" + NUMBER)
    private val currency = Regex("""[¥￥]\s*""" + NUMBER)
    private val yuan = Regex("""(?<![0-9.,])""" + NUMBER + """\s*元""")
    private val merchant = Regex("""(?:商户(?!单号)(?:全称|名称)?|收款(?:方|商户|人)(?:名称)?|商家(?:名称)?|付款给|支付给|来自)[：:\s|]*([^|，,。\n]{1,40})|向\s*(?:\|\s*)?([^|，,。\n]{1,40}?)\s*(?:\|\s*)?(?:付款|转账|支付)""")
    internal val order = Regex("""(?:微信支付单号|支付宝交易号|交易单号|支付单号|交易号)[：:\s|]*([a-zA-Z0-9_-]{8,80})(?![a-zA-Z0-9_*-])""")
    private val transfer = Regex("""(?:你|您)?已向[^|，,。\n]{1,40}(?:转账|支付|付款)""")
    private val labelled = Regex("""(?:实付(?:金额)?|实际支付|实际付款|转账金额|支付金额|到账金额)[：:\s|¥￥]*""" + NUMBER)
    private val splitPrice = Regex("""[¥￥]\s*\|\s*""" + NUMBER)
    private val invalidMerchant = Regex("""^(?:你|您|微信支付|支付宝|支付成功|付款成功|收款方|交易单号|支付方式|付款方式|完成|人民币|[\d.¥￥]+元?)$""")
    internal val timeLabel = Regex("""(?:支付|付款|交易|转账|收款|到账|完成)(?:成功)?时间[：:\s|]*""")
    private val timeValue = Regex(
        """(?:(?:(?:(\d{4})[年./-])?(\d{1,2})[月./-](\d{1,2})日?|(今天|昨天|前天))[\s|T]*)?""" +
            """(\d{1,2})[:：](\d{2})(?:[:：](\d{2}))?(?![\d:：])"""
    )

    internal fun paymentTime(text: String, label: MatchResult, now: Long, requireDate: Boolean): Long? {
        val fields = timeValue.matchAt(text, label.range.last + 1)?.groupValues ?: return null
        if (requireDate && fields[2].isEmpty() && fields[4].isEmpty()) return null
        val local = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
        val today = local.toLocalDate()
        val date = when {
            fields[2].isNotEmpty() -> {
                val year = fields[1].toIntOrNull() ?: today.year
                val given = LocalDate.of(year, fields[2].toInt(), fields[3].toInt())
                if (fields[1].isEmpty() && given > today) given.minusYears(1) else given
            }
            fields[4] == "昨天" -> today.minusDays(1)
            fields[4] == "前天" -> today.minusDays(2)
            else -> today
        }
        val clock = LocalTime.of(fields[5].toInt(), fields[6].toInt(), fields[7].toIntOrNull() ?: 0)
        val value = date.atTime(clock).atZone(local.zone)
        return if (fields[2].isEmpty() && fields[4].isEmpty() && value > local.plusHours(12)) {
            value.minusDays(1).toInstant().toEpochMilli()
        } else value.toInstant().toEpochMilli()
    }

    // 只判断有明确标签的交易时间，避免把状态栏时间和优惠截止时间当作付款时间。
    private fun pageTimeRejection(text: String, now: Long): String? {
        for (label in timeLabel.findAll(text)) {
            val timestamp = try {
                paymentTime(text, label, now, requireDate = false) ?: return "跳过：交易时间不完整或格式无法识别"
            } catch (_: DateTimeException) {
                return "跳过：交易日期或时间无效"
            }
            if (now - timestamp > 120000L) return "跳过：交易时间已超过 2 分钟"
            if (timestamp - now > 120000L) return "跳过：交易时间晚于手机时间超过 2 分钟"
        }
        return null
    }

    data class Decision(val reason: String, val bill: Transaction? = null, val hint: String = reason)

    fun parse(input: String, channel: String, origin: String, time: Long, key: String?, imageAmount: Double? = null): Decision {
        val text = ReceiptContent.text(input)
        if (ReceiptContent.incomplete(text)) return Decision("金额小数不完整，等待页面更新")
        if (text.isBlank()) return Decision("内容为空或被隐藏")
        if (text.contains("条新消息") || text.contains("消息内容已隐藏")) return Decision("消息被折叠或内容隐藏")
        if (origin == "accessibility") {
            pageTimeRejection(text, time)?.let { return Decision(it) }
            if (PaymentPageRules.excludesPayment(text)) return Decision("历史账单、未完成付款或敏感页面")
        }
        if (failed.containsMatchIn(text) || PaymentPageRules.unconfirmed.containsMatchIn(text)) return Decision("未完成交易或营销信息")
        if ("出站成功" in text) {
            val bill = PaymentPageRules.exitPayment(text, channel, origin, time, key)
                ?: return Decision("未识别到明确的出站票价")
            return Decision("金额命中-出站支付成功 方向=expense", bill)
        }
        // 已定位到支付主金额时，单独的领取按钮不应否定整张回执。
        val promotionText = if (imageAmount != null) text.replace(offerButton, "|") else text
        if (promotion.containsMatchIn(promotionText)) return Decision("未完成交易或营销信息")
        val outgoing = expense.find(text)
        val incoming = income.find(text)
        val confirmation = receipt.containsMatchIn(text)
        val sent = transfer.containsMatchIn(text)
        val (type, marker) = when {
            confirmation && !sent && outgoing?.value !in listOf("转账成功", "已转账", "转账已支付", "已成功转账") -> return Decision("对方收款确认，跳过二次记账")
            origin == "accessibility" && incoming == null && !sent &&
                (outgoing?.value?.startsWith("向") == true || outgoing?.value == "付款给") &&
                !text.contains("支付成功") && !text.contains("付款成功") -> return Decision("付款尚未确认")
            sent -> "expense" to "主动转出"
            outgoing != null && (confirmation || incoming == null || outgoing.value.contains("转账")) ->
                "expense" to if (outgoing.value.startsWith("向")) "向商户付款" else outgoing.value
            incoming != null -> "income" to incoming.value
            else -> return Decision("未命中支付或收款完成标记")
        }
        val match = merchant.find(text)
        if (imageAmount == null && match == null && type == "expense" && (channel == "wechat" || channel.isEmpty()) &&
            (origin == "ocr" || origin == "accessibility")) {
            val compact = PaymentPageRules.compactPayment(text)
            if (compact != null && compact.second > 0) {
                return Decision("金额命中-简版支付成功 方向=expense 商户已识别=true", Transaction(amount = compact.second,
                    merchant = compact.first, source = channel, timestamp = time, type = type,
                    transactionNo = order.find(text)?.groupValues?.get(1) ?: key, dataSource = origin))
            }
        }
        val named = match?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }
            ?.substringBefore("商户单号")?.substringBefore("支付方式")?.substringBefore("付款方式")
            ?.substringBefore("交易单号")?.substringBefore("支付金额")?.substringBefore("实付")?.substringBefore("¥")?.substringBefore("￥")?.trim()
        val labelledName = named?.takeIf { it.isNotBlank() && !invalidMerchant.matches(it) }
        val number = order.find(text)?.groupValues?.get(1)
        var amount = 0.0
        var rule = "未检测到金额"
        for ((label, pattern) in listOf("明确金额" to labelled, "实付" to actual, "分行币种" to splitPrice, "货币符号" to currency, "元" to yuan)) {
            if (pattern !== labelled && imageAmount != null) {
                amount = imageAmount
                rule = "金额命中-支付页主金额"
                break
            }
            val values = pattern.findAll(text).map {
                (it.groupValues[1].replace(",", "") + "." + it.groupValues[2].ifEmpty { "0" }).toDouble()
            }.filter { it.isFinite() && it > 0 }.distinct().take(2).toList()
            if (values.isEmpty()) continue
            if (values.size > 1) rule = "多个候选金额" else {
                amount = values.first()
                rule = "金额命中-$label"
            }
            break
        }
        val name = labelledName ?: if (imageAmount == null && channel == "alipay" && origin == "accessibility" && type == "expense") {
            PaymentPageRules.merchantFromText(text, amount)
        } else null
        val digits = text.any { it.isDigit() }
        val timeStatus = when {
            origin != "accessibility" -> ""
            timeLabel.containsMatchIn(text) -> " 交易时间在2分钟内"
            else -> " 未读到交易时间"
        }
        val detail = "$rule 标记=$marker 含数字=$digits 方向=$type 商户已识别=" + (name != null) + " 有单号=" + (number != null) + timeStatus
        if (amount == 0.0 && origin == "accessibility" && name == null) return Decision("$detail 等待页面更新", hint = "未读到金额或商户，请稍后重试")
        return Decision(detail, Transaction(amount = amount, merchant = name ?: if (type == "income") "未知收入" else "未知支出",
            source = channel, timestamp = time, type = type, transactionNo = number ?: key, dataSource = origin))
    }

    fun compatible(a: Transaction, b: Transaction): Boolean {
        if (a.type != b.type || a.source != b.source) return false
        val realIds = listOfNotNull(a.transactionNo, b.transactionNo)
            .filterNot { it.startsWith("notify_") || it.startsWith("page_") }
        if (realIds.distinct().size > 1) return false
        val named = !a.merchant.startsWith("未知") && !b.merchant.startsWith("未知")
        if (named && a.merchant.trim() != b.merchant.trim()) return false
        return a.amount == 0.0 || b.amount == 0.0 || a.amount == b.amount
    }

    fun samePayment(a: Transaction, b: Transaction): Boolean {
        if (a.source != b.source || a.type != b.type || a.amount != b.amount || a.amount <= 0) return false
        if (a.merchant.startsWith("未知") || a.merchant.trim() != b.merchant.trim()) return false
        val distance = kotlin.math.abs(a.timestamp - b.timestamp)
        if (a.dataSource == b.dataSource) return a.dataSource == "file" && distance == 0L &&
            a.transactionNo.isNullOrEmpty() && b.transactionNo.isNullOrEmpty()
        val real = listOf(a,b).count { !it.transactionNo.isNullOrBlank() && !it.transactionNo.startsWith("notify_") && !it.transactionNo.startsWith("page_") }
        return real < 2 && distance <= 8000L
    }
}
