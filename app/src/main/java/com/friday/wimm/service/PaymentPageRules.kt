package com.friday.wimm.service

import com.friday.wimm.data.model.Transaction

internal object PaymentPageRules {
    private val completed = Regex("支付成功|付款成功|消费成功|转账成功|收款成功|收款到账|已付款|已支付")
    private val history = Regex("账单详情|交易详情|全部账单|账单列表|历史账单|订单详情|交易明细|交易记录|申请电子凭证|当前状态")
    private val unsafe = Regex("密码|验证码|安全码|确认付款|确认支付|支付失败|交易关闭|待支付|支付中|退款中|已取消")
    private val price = Regex("""[¥￥]\s*([0-9,]+(?:\.[0-9]{1,2})?)""")
    private val nonMerchant = Regex("支付成功|付款成功|收款成功|交易成功|支付宝|微信支付|交易方式|支付方式|付款方式|银行卡|信用购|余额|花呗|实付|原价|金额|优惠|立减|折扣|红包|奖励|恭喜|领取|广告|能量|积分|葵花籽|首页|完成|返回|详情|订单|单号|时间|稍等|服务|[¥￥|]")

    private val exitPrice = Regex("""支付成功[:：]?[¥￥Y]?(\d{1,6}\.\d{2})元?""")
    private val spaces = Regex("""\s+""")
    private val recommendations = Regex("更多推荐|广告|最高可|进入小游戏")
    private val stationPair = Regex("""[\u4e00-\u9fff]+站\s*[-—至]\s*[\u4e00-\u9fff]+""")
    private val compactResult = Regex("""(?:^|[|\n])\s*[0✓✔√]?\s*支付成功\s*[|\n]\s*[|｜]?\s*([^|\n]+?)\s*[|\n]\s*(?:[¥￥]\s*[|\n]?\s*)?(\d{1,9}\.\d{2})\s*[|\n]\s*(?:摇一摇\s*[,，]?\s*(?:[|\n]\s*)?有优惠\s*[|\n]\s*)?(?:完成|返回商家)\s*$""")

    // 出站回执下方常有带金额的游戏广告。缺失票价时不能回退到整页搜索。
    fun exitPayment(text: String, channel: String, origin: String, time: Long, key: String?): Transaction? {
        if (!liveResult(text)) return null
        val header = text.split(recommendations, limit = 2).first()
        val rows = header.substringAfter("出站成功").split('|', '\n')
            .map { it.replace(spaces, "") }.filter { it.any(Char::isLetterOrDigit) || it.any { c -> c in ":：¥￥." } }
        if (rows.isEmpty() || rows.drop(1).any { "支付成功" in it }) return null
        val price = rows.take(5).takeWhile { row ->
            row.startsWith("支付成功") || row.all { it.isDigit() || it in ":：¥￥Y.元" }
        }.joinToString("")
        val fare = exitPrice.matchEntire(price)?.groupValues?.get(1)?.toDouble()?.takeIf { it > 0 } ?: return null
        // 分类规则按商户栏中的关键词匹配。只提示出行方式，不推断运营公司，也不保存站名。
        val name = when {
            "地铁" in header || stationPair.containsMatchIn(header) -> "地铁出站（商户未知）"
            origin == "ocr" -> ""
            else -> "未知支出"
        }
        return Transaction(amount = fare, merchant = name, source = channel, timestamp = time, type = "expense",
            transactionNo = key, dataSource = origin)
    }

    // 微信简版结果页只有一行店名，只允许成功标记和金额之间的店名，金额后允许已知优惠文案和返回按钮。图标可能被读成 0 或竖线。
    fun compactPayment(text: String): Pair<String, Double>? {
        if (!liveResult(text)) return null
        val match = compactResult.find(text) ?: return null
        val prefix = text.substring(0, match.range.first)
        if (completed.containsMatchIn(prefix) || price.containsMatchIn(prefix)) return null
        val name = match.groupValues[1].trim()
        if (!validName(name) || name.contains("推荐") || name.contains("银行")) return null
        return name to match.groupValues[2].toDouble()
    }

    fun isAlipayResult(channel: String, window: String): Boolean =
        channel == "alipay" && window == "NResPageActivity"

    fun excludesPayment(text: String): Boolean =
        history.containsMatchIn(text) || unsafe.containsMatchIn(text)

    fun liveResult(text: String): Boolean =
        completed.containsMatchIn(text) && !excludesPayment(text)

    fun allowsCapture(text: String, fields: PaymentPageFields): Boolean =
        fields.complete && liveResult(text)

    fun validName(value: String) = value.length in 2..60 && value.any(Char::isLetter) &&
        !nonMerchant.containsMatchIn(value) && !completed.containsMatchIn(value)

    private fun matchesPrice(value: String, amount: Double): Boolean =
        price.matchEntire(value)?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull() == amount

    // 无障碍可能把货币符号、金额和商户拆成多个控件。只取交易方式上一行的同额明细。
    fun merchantFromText(text: String, amount: Double): String? {
        if (amount <= 0 || !liveResult(text)) return null
        val parts = text.split('|', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        val end = parts.indexOfFirst { it.startsWith("交易方式") || it.startsWith("付款方式") || it.startsWith("支付方式") }
        if (end < 2) return null
        val last = parts[end - 1]
        val inline = price.find(last)?.takeIf { it.range.last == last.lastIndex }
        val name = when {
            inline != null && matchesPrice(inline.value, amount) ->
                last.substring(0, inline.range.first).trim().ifEmpty { parts[end - 2] }
            end >= 3 && parts[end - 2] in listOf("¥", "￥") && matchesPrice(parts[end - 2] + last, amount) ->
                parts[end - 3]
            last.contains('.') && matchesPrice("¥$last", amount) -> parts[end - 2]
            else -> return null
        }
        return name.takeIf { validName(it) }
    }

    // 保留文字坐标，避免把上一行的活动文案当作商户。
    fun merchantFromImage(lines: List<ReceiptParser.Line>, amount: Double): String? {
        if (amount <= 0) return null
        val names = lines.mapNotNull { right ->
            val value = right.text.trim()
            val match = price.find(value) ?: return@mapNotNull null
            if (match.range.last != value.lastIndex || !matchesPrice(match.value, amount)) return@mapNotNull null
            val inline = value.substring(0, match.range.first).trim()
            if (inline.isNotEmpty()) return@mapNotNull inline.takeIf(::validName)
            lines.filter { left ->
                left.left < right.left && kotlin.math.abs(left.center - right.center) <= minOf(left.height, right.height) / 2 &&
                    validName(left.text.trim())
            }.singleOrNull()?.text?.trim()
        }
        return names.distinct().singleOrNull()
    }

    fun confirmedMerchant(original: Transaction, image: Transaction?): String? {
        if (original.merchant !in setOf("未知支出", "未知收入") || image == null || original.amount <= 0 || image.amount != original.amount ||
            image.type != original.type || image.source != original.source || !validName(image.merchant) ||
            !PaymentRules.compatible(original, image)) return null
        if (image.timestamp > 0 && kotlin.math.abs(image.timestamp - original.timestamp) > 120000L) return null
        return image.merchant
    }
}
