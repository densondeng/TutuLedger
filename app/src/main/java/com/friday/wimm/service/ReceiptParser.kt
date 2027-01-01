package com.friday.wimm.service

import com.friday.wimm.data.model.Transaction
import java.time.DateTimeException

internal object ReceiptParser {
    private val evidence = Regex("账单详情|交易详情|交易单号|支付单号|支付宝交易号|支付成功|付款成功|消费成功|扣款成功|已扣款|交易成功|转账成功|收款成功|收款到账|已收款|已支付|已付款|已转账|(?:支付|付款|交易|收款)时间")
    private val blocked = Regex("支付失败|付款失败|扣款失败|交易失败|交易关闭|已取消|待付款|待支付|密码|安全码|验证码|支付中|退款中")
    private val signed = Regex("""(?:^|\|)\s*([+-])\s*[¥￥]?\s*((?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)[.][0-9]{2})(?:元)?(?=\s*(?:\||$))""")
    private val recipient = Regex("""^(?:商[户戶]全称|商家名称|商[户戶]名称|收款方|收款人|交易对方|付款方|付款给|商家|商[户戶])(?:[：: ]+(.+))?$""")
    private val header = Regex("小程序|商户单号|账单服务|收单机构|全部账单|账单详情|交易详情|支付成功|支付方式|付款方式|微信支付|支付宝|交易成功|当前状态|收款成功|交易单号|支付时间|付款时间|^返回$|^完成$")

    data class Line(val text: String, val left: Int, val center: Int, val height: Int, val right: Int? = null)

    private val expenseWithHanDash = Regex("""一\s*(?=[¥￥]?[0-9,]+[.．][0-9]{2}元?$)""")
    private val cateringTech = Regex("""餐饮(?:科料|料)技(?=有限公司)""")

    // 仅在完整的简版回执中纠正标题和相邻文字块，避免把其他页面误判为支付成功。
    private fun correctCompactRows(lines: List<Line>): List<Line> {
        if (lines.size !in 4..500 || lines.sumOf { it.text.length } > 16384) return lines
        val groups = groupRows(lines)
        if (groups.size < 4) return lines
        val header = groups.size - 4
        val receipt = groups.takeLast(4)
        val title = receipt.first().joinToString("") { it.text.trim() }
        if (title != "支付或功" && (!PaymentPageRules.successTitle.matches(title) || receipt.all { it.size == 1 })) return lines
        val joined = groups.take(header).flatten() + receipt.mapIndexed { index, row ->
            for ((left, right) in row.zipWithNext()) {
                val gap = right.left - (left.right ?: return lines)
                val limit = minOf(left.height, right.height) / 2
                if (gap !in -limit..limit) return lines
                // 不将两个独立数字拼接成更大的金额。
                if (left.text.trimEnd().lastOrNull()?.isDigit() == true &&
                    right.text.trimStart().firstOrNull()?.isDigit() == true) return lines
            }
            val value = when {
                index != 0 -> row.joinToString("") { it.text.trim() }
                title == "支付或功" || title == "。支付成功" -> "支付成功"
                else -> title
            }
            row.maxBy { it.height }.copy(text = value,
                left = row.first().left, right = row.last().right)
        }
        val text = normalize(joined.map { it.text }).joinToString(" | ")
        val compact = PaymentPageRules.compactPayment(text) ?: return lines
        return if (compact.second > 0) joined else lines
    }

    fun correctImageLines(raw: List<Line>): List<Line> {
        val lines = correctCompactRows(raw)
        val detail = lines.any { "全部账单" in it.text || "交易详情" in it.text || "账单详情" in it.text }
        val paid = lines.any { "支付成功" in it.text || "付款成功" in it.text }
        if (!paid) return lines
        return lines.map { line ->
            val text = line.text.trim()
            val corrected = when {
                text == "。支付成功" -> "支付成功"
                detail && (text == "商戶至称" || text == "商户至称") -> "商户全称"
                detail && text.startsWith("一") -> expenseWithHanDash.replaceFirst(text, "-")
                else -> cateringTech.replace(text, "餐饮科技")
            }
            if (corrected == text) line else line.copy(text = corrected)
        }
    }

    // 同行的标题和值有几像素高低差，按从左到右的顺序配对。
    fun groupRows(lines: List<Line>): List<List<Line>> {
        val rows = mutableListOf<MutableList<Line>>()
        for (line in lines.sortedBy { it.center }) {
            val first = rows.lastOrNull()?.first()
            if (first == null || line.center - first.center > minOf(first.height, line.height) / 2) {
                rows.add(mutableListOf(line))
            } else rows.last().add(line)
        }
        return rows.map { row -> row.sortedBy { it.left } }
    }

    fun readingOrder(lines: List<Line>): List<String> = groupRows(lines).flatMap { row -> row.map { it.text } }

    fun imageDraft(lines: List<Line>, channel: String?, now: Long, liveOnly: Boolean = false,
        layout: PaymentLayout = PaymentLayout.analyze(lines)): Transaction? {
        if (layout.ambiguous) return null
        val rows = layout.content ?: readingOrder(lines)
        if (layout.reviewOnly) {
            if (liveOnly || layout.amount == null && layout.merchant == null) return null
            val direction = when {
                rows.any { it == "收款成功" || it == "收款到账" } -> "income"
                PaymentPageRules.liveResult(rows.joinToString(" | ")) -> "expense"
                else -> ""
            }
            return Transaction(amount = layout.amount ?: 0.0, merchant = layout.merchant.orEmpty(), type = direction,
                source = channel.orEmpty(), timestamp = 0L, dataSource = "ocr")
        }
        val bill = draft(rows, channel, now, fromImage = true, imageAmount = layout.amount) ?: return null
        val text = normalize(rows).joinToString(" | ")
        val live = PaymentPageRules.liveResult(text)
        if (liveOnly && (!live || PaymentRules.parse(text, bill.source, "accessibility", now, null, layout.amount).bill == null)) return null
        if (!live || "出站成功" in text || bill.merchant.isNotBlank()) return bill
        val merchant = when (layout.amount) {
            null -> PaymentPageRules.merchantFromImage(lines, bill.amount)
            bill.amount -> layout.merchant
            else -> null
        } ?: return bill
        return bill.copy(merchant = merchant)
    }

    private val wideDigits = Regex("[０-９]")

    fun normalize(lines: List<String>): List<String> {
        return lines.map {
            it.trim().replace(wideDigits) { (it.value[0] - '０').toString() }.replace('−', '-').replace('－', '-').replace('–', '-').replace('—', '-').replace('＋', '+').replace('：', ':')
                .replace('．', '.').replace(Regex("""(?<=[\u4e00-\u9fff\d])\s+(?=[\u4e00-\u9fff])"""), "")
                .replace(Regex("""\s*([:年月日./-])\s*"""), "$1")
        }.filter { it.isNotEmpty() }
    }

    // 只生成可编辑草稿。没有可靠日期、收支或金额时，留空让用户补齐。
    fun draft(lines: List<String>, channel: String?, now: Long, fromImage: Boolean = false,
        imageAmount: Double? = null): Transaction? {
        if (lines.size > 500 || lines.sumOf { it.length } > 16384) return null
        val all = normalize(lines)
        val rows = all.take(ReceiptContent.end(all))
        val text = rows.joinToString(" | ")
            .replace(Regex("""([+-])\s*\|\s*(?=[¥￥]?[\d,]+[.]\d{2})"""), "$1")
        if (!evidence.containsMatchIn(text) || blocked.containsMatchIn(text) || ReceiptContent.incomplete(text)) return null
        // 推荐区的商户、单号和时间不能补入出站账单。
        if ("出站成功" in text) return PaymentRules.parse(text, channel.orEmpty(), "ocr", 0L, null).bill
        val orders = PaymentRules.order.findAll(text).map { it.groupValues[1] }.distinct().toList()
        val prices = signed.findAll(text).toList()
        if (orders.size > 1 || prices.size > 1) return null
        val times = PaymentRules.timeLabel.findAll(text).mapNotNull { label ->
            try {
                PaymentRules.paymentTime(text, label, now, requireDate = true)
            } catch (_: DateTimeException) {
                null
            }
        }.distinct().toList()
        val timestamp = times.singleOrNull()?.takeIf { it > 0 && it <= now + 120000L } ?: 0L
        val source = when {
            "支付宝" in text -> "alipay"
            "微信支付" in text || "零钱通" in text || "微信转账" in text -> "wechat"
            "交易详情" in text && "小程序" in text && "交易单号" in text && "商户单号" in text -> "wechat"
            "全部账单" in text && "交易单号" in text && ("商家小程序" in text || "申请电子凭证" in text) -> "wechat"
            "交易方式" in text && ("森林能量" in text || ("回首页" in text && "完成" in text)) -> "alipay"
            else -> channel.orEmpty()
        }
        val parsed = PaymentRules.parse(text, source, "ocr", now, null, imageAmount).bill
        val price = prices.singleOrNull()
        val direction = when (price?.groupValues?.get(1)) {
            "+" -> "income"
            "-" -> "expense"
            else -> parsed?.type.orEmpty()
        }
        val amount = price?.groupValues?.get(2)?.replace(",", "")?.toDoubleOrNull()
            ?: parsed?.amount ?: 0.0
        val priceIndex = rows.indexOfFirst { signed.matches(it) }.takeIf { it >= 0 }
            ?: rows.indices.firstOrNull { i -> i > 0 && rows[i - 1] in listOf("+", "-") && signed.matches(rows[i - 1] + rows[i]) }
            ?: -1
        val title = rows.getOrNull(priceIndex - 1)
        val labelIndex = rows.indexOfFirst { recipient.matches(it) }
        val fullName = if (labelIndex >= 0) {
            val inline = recipient.matchEntire(rows[labelIndex])?.groupValues?.get(1).orEmpty()
            val name = inline.ifEmpty { rows.getOrNull(labelIndex + 1).orEmpty() }
            val continuation = rows.getOrNull(labelIndex + if (inline.isEmpty()) 2 else 1)
            when {
                continuation != null && title?.startsWith(name + continuation) == true -> name + continuation
                fromImage && name.endsWith("公") && title == name + "司" -> title
                name.endsWith("公") && continuation == "司" -> name + continuation
                else -> name
            }
        } else null
        val unlabelled = if (!fromImage && source == "alipay" && direction == "expense") {
            PaymentPageRules.merchantFromText(text, amount)
        } else null
        // 微信商家页把品牌放在金额下方，全称可能是另一家法人名称。用页头或全称交叉核对。
        val brand = rows.getOrNull(priceIndex + 1)?.takeIf { name ->
            priceIndex >= 0 && source == "wechat" && "交易详情" in text && direction == "expense" &&
                rows.getOrNull(priceIndex + 2)?.startsWith("当前状态") == true &&
                name.length >= 2 && (name in rows.take(priceIndex) || fullName?.contains(name) == true)
        }
        val merchant = sequenceOf(brand, fullName, title, parsed?.merchant?.takeUnless { it.startsWith("未知") }, unlabelled)
            .filterNotNull().map { it.trim() }
            .firstOrNull { it.length in 1..60 && !header.containsMatchIn(it) && it.any(Char::isLetter) }
            .orEmpty()
        // 图片中标题与全称相互校验。仅修正常见行业后缀，保留可编辑的预览。
        val suggested = if (fromImage) {
            val tech = Regex("(?:科料|利|料)技(?=有限公司)")
            val normalized = merchant.replace(tech, "科技")
            when {
                title != null && title != merchant && title.replace(tech, "科技") == normalized -> normalized
                merchant.endsWith("使利店") -> merchant.removeSuffix("使利店") + "便利店"
                else -> merchant
            }
        } else merchant
        if (amount == 0.0 && orders.isEmpty() && timestamp == 0L && merchant.isEmpty()) return null
        return Transaction(amount = amount.takeIf { it.isFinite() && it < 1e12 } ?: 0.0, merchant = suggested,
            source = source, timestamp = timestamp, type = direction, transactionNo = orders.singleOrNull(), dataSource = "ocr")
    }

    // 同一窗口的文字和图片仅在交易信息一致时互补，避免拼接两笔交易。
    fun combine(text: Transaction?, image: Transaction?): Transaction? {
        if (text == null) return image
        if (image == null) return text
        val sameOrder = text.transactionNo != null && text.transactionNo == image.transactionNo
        val sameAmount = text.amount > 0 && text.amount == image.amount
        if (!sameOrder && !sameAmount) return text
        if (text.amount > 0 && image.amount > 0 && !sameAmount ||
            text.transactionNo != null && image.transactionNo != null && !sameOrder ||
            text.type.isNotEmpty() && image.type.isNotEmpty() && text.type != image.type ||
            text.source.isNotEmpty() && image.source.isNotEmpty() && text.source != image.source ||
            text.timestamp > 0 && image.timestamp > 0 && text.timestamp != image.timestamp ||
            text.merchant.isNotBlank() && image.merchant.isNotBlank() && text.merchant != image.merchant) return text
        return text.copy(amount = text.amount.takeIf { it > 0 } ?: image.amount,
            merchant = text.merchant.ifBlank { image.merchant }, type = text.type.ifBlank { image.type },
            source = text.source.ifBlank { image.source }, transactionNo = text.transactionNo ?: image.transactionNo,
            timestamp = text.timestamp.takeIf { it > 0 } ?: image.timestamp)
    }

    fun duplicate(existing: Transaction, candidate: Transaction): Boolean {
        if (existing.source != candidate.source) return false
        val old = existing.transactionNo?.takeUnless { it.startsWith("notify_") || it.startsWith("page_") || it.isBlank() }
        val number = candidate.transactionNo
        if (!old.isNullOrBlank() && !number.isNullOrBlank()) return old == number
        return existing.type == candidate.type && existing.amount == candidate.amount &&
            kotlin.math.abs(existing.timestamp - candidate.timestamp) <= 8000L &&
            (existing.merchant.trim() == candidate.merchant.trim() || existing.merchant.startsWith("未知"))
    }
}
