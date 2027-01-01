package com.friday.wimm.service

import com.friday.wimm.service.ReceiptParser.Line
import kotlin.math.abs

// 保留图片坐标用于判断小数是否属于前一块。无坐标的文字读取只拒绝残缺金额。
internal object ReceiptContent {
    private val whole = Regex("""(?:[¥￥]|(?:实付|支付金额|支付成功):?[¥￥]?)?[0-9,]+""")
    private val fraction = Regex("""\.\d{1,2}元?""")
    private val fragment = Regex("""(?:^|[|\n])\s*\.\d*元?\s*(?=[|\n]|$)|\d\.\s*(?=[|\n]|$)""")
    private val footer = Regex("""(?:更多推荐|为你推荐|广告[，,。]?|进入小游戏|猜你喜欢|支付成功后可(?:开.*发票|领取.*)|领取优惠|限时抢.*|立即领取)""")
    private val heading = Regex("""(?:支付|付款|消费|交易|收款|扣款|出站)""")
    private val laterPayment = Regex("""支付成功(?!后)|付款成功|交易成功|收款成功|已支付|已付款|转账成功|出站成功""")
    private val protectedFields = Regex("实付|实际付款|实际支付|支付金额|未支付|是否支付|退款|收款到账|消费成功|扣款成功")
    private val amountEvidence = Regex("""[¥￥]\s*\d|\d+\.\d{2}(?!\d)|\d+元""")

    fun incomplete(text: String): Boolean = fragment.containsMatchIn(text)

    fun joinParts(lines: List<Line>): List<Line> {
        val ordered = ReceiptParser.groupRows(lines).flatten()
        val merged = mutableListOf<Line>()
        for (line in ordered) {
            val left = merged.lastOrNull()
            if (left != null) {
                val a = left.text.trim()
                val b = line.text.trim()
                val height = maxOf(left.height, line.height)
                val near = abs(line.center - left.center) <= height * 3 &&
                    (abs(line.left - left.left) <= height * 2 || left.right?.let { abs(line.left - it) <= height } == true)
                val title = heading.matches(a) && b == "成功"
                val decimal = whole.matches(a) && fraction.matches(b)
                if (near && (title || decimal)) {
                    merged[merged.lastIndex] = left.copy(text = a + b, right = line.right ?: left.right)
                    continue
                }
            }
            merged.add(line)
        }
        return merged
    }

    // 明确的失败、敏感提示和交易校验字段始终保留。只隔离完整付款信息后出现的推广区。
    fun end(rows: List<String>): Int {
        val text = rows.joinToString(" | ")
        if (PaymentPageRules.blockedPage(text) || "出站成功" in text) return rows.size
        val header = rows.indexOfFirst { PaymentPageRules.successTitle.matches(it) }
        if (header < 0) return rows.size
        val start = rows.indices.firstOrNull { it > header && footer.matches(rows[it]) } ?: return rows.size
        if (!rows.subList(header + 1, start).any { amountEvidence.containsMatchIn(it) }) return rows.size
        val tail = rows.drop(start).joinToString(" | ")
        if (incomplete(tail)) return rows.size
        if (rows[start] in listOf("立即领取", "领取优惠") && rows.drop(start + 1).any { amountEvidence.containsMatchIn(it) })
            return rows.size
        if (laterPayment.containsMatchIn(tail) || PaymentRules.timeLabel.containsMatchIn(tail) ||
            PaymentRules.order.containsMatchIn(tail) || protectedFields.containsMatchIn(tail)) return rows.size
        return start
    }

    fun text(input: String): String {
        val parts = ReceiptParser.normalize(input.split('|', '\n'))
        val end = end(parts)
        return parts.take(end).joinToString(" | ")
    }
}
