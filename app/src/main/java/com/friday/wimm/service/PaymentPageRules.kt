package com.friday.wimm.service

import com.friday.wimm.data.model.Transaction

internal object PaymentPageRules {
    private const val spending = "(?:支付成功|付款成功|消费成功|扣款成功|已付款|已支付|已扣款)"
    private val completed = Regex("$spending|转账成功|收款成功|收款到账")
    private val history = Regex("账单详情|交易详情|全部账单|账单列表|历史账单|订单详情|交易明细|交易记录|申请电子凭证|当前状态")
    private val unsafe = Regex("密码|验证码|安全码|确认付款|确认支付|支付失败|付款失败|扣款失败|交易失败|待付款|待确认|交易关闭|待支付|支付中|退款中|已取消")
    private val price = Regex("""[¥￥]\s*([0-9,]+(?:\.[0-9]{1,2})?)""")
    private val nonMerchant = Regex("支付成功|付款成功|收款成功|交易成功|支付宝|微信支付|交易方式|支付方式|付款方式|银行卡|信用购|余额|花呗|实付|原价|金额|优惠|折扣|红包|奖励|恭喜|领取|广告|能量|积分|葵花籽|首页|详情|订单|单号|时间|稍等|[¥￥|]")

    private val spaces = Regex("""\s+""")
    private val recommendations = Regex("更多推荐|广告|最高可|进入小游戏|为你推荐")
    private const val station = """[一-龥A-Za-z0-9]{1,24}"""
    private val singleStation = Regex(station)
    private val stationPair = Regex("""($station)[-－—–−→至～~]($station)(?:[（(]地铁[）)])?""")
    private val routeNoise = Regex("广告|推荐|优惠|游戏|导航|领取|福利|支付|单号|商家|商户|成功|失败|完成|返回|关闭")
    private const val decoration = """(?:[oO0]|[^\p{L}\p{N}|\r\n¥￥])*+"""
    private const val paidTitle = """${decoration}(?:微信|支付宝)?$spending${decoration}"""
    val successTitle = Regex("""$paidTitle|${decoration}(?:收款成功|收款到账|交易成功)${decoration}""")
    val finish = Regex("""${decoration}(?:已?完成|返回商家|返回|关闭|回首页|确定|知道了)${decoration}""")
    private val exitPrice = Regex("""${decoration}(?:微信)?(?:支付|付款)成功[:：]?(?:([¥￥Y])(\d{1,6}(?:\.\d{1,2})?)|(\d{1,6}\.\d{2}))元?[！!。✓✔]*""")
    val unconfirmed = Regex("""(?:未|没有|未能|是否|如果|若)[\s|]*(?:微信|支付宝)?(?:支付|付款|消费|交易|收款|扣款)成功|(?:支付|付款|消费|交易|收款|扣款)成功(?:后|了?吗|了?么|与否|才|即可)""")

    private val compactTail = Regex("""摇一摇(?:[,，]?\s*有优惠)?|有优惠|更多推荐|立即领取""")
    private val numericName = Regex("[0-9]{3,5}")
    private val compactAmount = Regex("""[¥￥]?\s*(\d{1,9}\.\d{2})元?""")
    private val standaloneControl = Regex("服务|成功|银行|会员|商户|商家|支付|付款|收款|零(钱|钱通)|钱包|支付服务|会员服务|广告|返回首页|完成支付|支付完成|支付有礼|收款人|付款人|收款方|付款方|银行卡|银行储蓄卡|.*银行(?:卡|储蓄卡|信用卡|信用购)?")

    // 出站回执下方常有带金额的游戏广告。缺失票价时不能回退到整页搜索。
    fun exitPayment(text: String, channel: String, origin: String, time: Long, key: String?): Transaction? {
        if (!liveResult(text)) return null
        val header = text.split(recommendations, limit = 2).first()
        if ("出站成功" !in header) return null
        val rows = header.substringAfter("出站成功").split('|', '\n')
            .map { it.replace(spaces, "") }.filter { it.isNotEmpty() }
        if (rows.isEmpty() || rows.drop(1).any { "支付成功" in it || "出站成功" in it }) return null
        val price = rows.take(5).takeWhile { row ->
            "支付成功" in row || "付款成功" in row || row.all { it.isDigit() || it in ":：¥￥Y.元！!。" }
        }
        if (rows.drop(price.size).any { row -> row.startsWith("¥") || row.startsWith("￥") }) return null
        if (price.zipWithNext().any { (a, b) -> a.last().isDigit() && b.first().isDigit() }) return null
        val match = exitPrice.matchEntire(price.joinToString("")) ?: return null
        val fare = match.groupValues[2].ifEmpty { match.groupValues[3] }.toDouble().takeIf { it > 0 } ?: return null
        // 只在分隔符两边拼接站名，避免把“完成”等相邻行拼进行程。
        val parts = rows.drop(price.size).filterNot { finish.matches(it) }.take(3)
        val route = parts.indices.firstNotNullOfOrNull { index ->
            val value = parts[index]
            val joined = when {
                stationPair.matches(value) -> value
                singleStation.matches(value) && parts.getOrNull(index + 1)?.firstOrNull()?.let { it in "-－—–−→至～~" } == true ->
                    value + parts[index + 1] + if (parts[index + 1].length == 1) parts.getOrNull(index + 2).orEmpty() else ""
                value.lastOrNull()?.let { it in "-－—–−→至～~" } == true -> value + parts.getOrNull(index + 1).orEmpty()
                else -> return@firstNotNullOfOrNull null
            }
            if (routeNoise.containsMatchIn(joined)) return@firstNotNullOfOrNull null
            stationPair.matchEntire(joined)?.let {
                val (from, to) = it.destructured
                if (from.any(Char::isLetter) && to.any(Char::isLetter)) "$from-$to" else null
            }
        }
        return Transaction(amount = fare, merchant = route ?: "地铁出站（商户未知）", source = channel,
            timestamp = time, type = "expense", transactionNo = key, dataSource = origin, suggestedCategory = "交通")
    }

    // 成功标题、相邻店名与唯一两位小数构成简版回执。按钮只提供辅助证据。
    fun compactPayment(text: String): Pair<String, Double>? {
        if (!liveResult(text)) return null
        val rows = text.split('|', '\n').map { it.trim() }.filter { it.isNotBlank() }
        val index = rows.indices.singleOrNull { successTitle.matches(rows[it]) } ?: return null
        if (rows.take(index).any { completed.containsMatchIn(it) || price.containsMatchIn(it) }) return null
        val body = rows.drop(index + 1).filterNot { it in listOf("¥", "￥") }
        if (body.size < 2 || body.drop(2).any { !finish.matches(it) && !compactTail.matches(it) }) return null
        val first = compactAmount.matchEntire(body[0])
        val amount = first ?: compactAmount.matchEntire(body[1]) ?: return null
        val name = body[if (first == null) 0 else 1].removePrefix("｜").trim()
        if (name.all(Char::isDigit) && (!finish.matches(body.last()) || first != null ||
                body.none { it.startsWith("¥") || it.startsWith("￥") })) return null
        if (!validName(name, allowNumeric = true) || "推荐" in name || "优惠" in name || name.contains("领取")) return null
        return name to amount.groupValues[1].toDouble()
    }

    fun isAlipayResult(channel: String, window: String): Boolean =
        channel == "alipay" && window == "NResPageActivity"

    fun blockedPage(text: String): Boolean = history.containsMatchIn(text) || unsafe.containsMatchIn(text)

    fun excludesPayment(text: String): Boolean =
        blockedPage(text) || unconfirmed.containsMatchIn(text)

    fun liveResult(text: String): Boolean =
        completed.containsMatchIn(text) && !excludesPayment(text)

    fun allowsCapture(text: String, fields: PaymentPageFields): Boolean =
        fields.complete && liveResult(text)

    fun validName(value: String, allowNumeric: Boolean = false) = value.length in 2..60 &&
        (value.any(Char::isLetter) || allowNumeric && numericName.matches(value)) &&
        !standaloneControl.matches(value) && !finish.matches(value) &&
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
            if (inline.isNotEmpty()) return@mapNotNull inline.takeIf { validName(it) }
            lines.filter { left ->
                left.left < right.left && kotlin.math.abs(left.center - right.center) <= minOf(left.height, right.height) / 2 &&
                    validName(left.text.trim())
            }.singleOrNull()?.text?.trim()
        }
        return names.distinct().singleOrNull()
    }

    fun confirmedMerchant(original: Transaction, image: Transaction?): String? {
        if (original.merchant !in setOf("未知支出", "未知收入") || image == null || original.amount <= 0 || image.amount != original.amount ||
            image.type != original.type || image.source != original.source || !validName(image.merchant, allowNumeric = true) ||
            !PaymentRules.compatible(original, image)) return null
        if (image.timestamp > 0 && kotlin.math.abs(image.timestamp - original.timestamp) > 120000L) return null
        return image.merchant
    }
}
