package com.friday.wimm.service

import com.friday.wimm.service.ReceiptParser.Line
import kotlin.math.abs

// 只分析单笔支付结果的主区域，原文仍交给交易状态、时间、渠道和单号校验。
internal data class PaymentLayout(
    val amount: Double? = null,
    val merchant: String? = null,
    val ambiguous: Boolean = false
) {
    companion object {
        private val success = Regex("""[0✓✔√]?(?:支付成功|付款成功|消费成功)""")
        private val price = Regex("""(?:[¥￥]\s*)?((?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)\.[0-9]{2})元?""")
        private val labelled = Regex("实付|实际支付|实际付款|支付金额|转账金额|到账金额")
        private val discount = Regex("原价|优惠|立减|已省|折扣|减免|抵扣|红包|返现|优惠券")
        private val discountLabel = Regex("""(?:原价|已优惠|优惠金额|优惠|立减|已省|折扣|减免|抵扣|红包|返现|优惠券):?""")
        private val controls = Regex("摇一摇|分享|查看|打开|进入|关注|推荐|银行|钱包|零钱|付款码|收款码|支付有礼|点击|支付有奖|会员|小程序|回首页|立即|继续|支持|到账|订单|成功|付款|收款|交易|单号|[：:！？!?%]")
        private val business = Regex("公司|餐厅|饭店|超市|商行|商店|便利店|门店|药房|商场|书店|咖啡|餐饮|分店|茶饮|面馆|[店馆铺社厂站]$")

        fun analyze(lines: List<Line>): PaymentLayout {
            if (lines.size > 500 || lines.sumOf { it.text.length } > 16384) return PaymentLayout()
            val groups = ReceiptParser.groupRows(lines)
            val rows = groups.map { row -> ReceiptParser.normalize(row.map { it.text }).joinToString("") }
            val text = rows.joinToString(" | ")
            if (!PaymentPageRules.liveResult(text) || "出站成功" in text ||
                "转账" in text || "收款成功" in text || "退款" in text) return PaymentLayout()
            val headers = rows.indices.filter { success.matches(rows[it]) }
            if (headers.size > 1) return PaymentLayout(ambiguous = true)
            val header = headers.singleOrNull() ?: return PaymentLayout()
            // 同一行被拆成多个独立数字时，不能拼成一笔更大的金额。
            for (group in groups.drop(header + 1)) {
                val numeric = group.filter { part -> part.text.any(Char::isDigit) }
                if (numeric.size > 1 && numeric.any { price.matches(it.text.trim()) }) {
                    return PaymentLayout(ambiguous = true)
                }
            }
            // 简版回执有完整的成功、店名、金额、结束按钮时，沿用已验证的格式，允许金额与标题同字号。
            if (PaymentPageRules.compactPayment(text) != null) return PaymentLayout()
            val heights = groups.map { row -> row.maxOf { it.height }.coerceAtLeast(1) }
            val prices = mutableMapOf<Int, Double>()
            var excludedPrice = false
            for (i in header + 1 until rows.size) {
                val value = rows[i].trim()
                if (discount.containsMatchIn(value)) {
                    if (value.any(Char::isDigit)) excludedPrice = true
                    continue
                }
                val match = price.matchEntire(value) ?: continue
                val amount = match.groupValues[1].replace(",", "").toDoubleOrNull() ?: continue
                if (amount <= 0 || amount >= 1e12) continue
                val previous = rows[i - 1]
                if (discountLabel.matches(previous)) {
                    excludedPrice = true
                    continue
                }
                // 无币种的数字只有在字号明显大于成功标题时才可作金额，避免把编号当钱。
                val currency = value.startsWith("¥") || value.startsWith("￥") || value.endsWith("元") ||
                    previous == "¥" || previous == "￥"
                if (currency || heights[i] * 2 >= heights[header] * 3) prices[i] = amount
                else excludedPrice = true
            }
            // 明确标出的实付优先走原有规则。多笔无标签金额不能单靠字号决定。
            val explicit = labelled.containsMatchIn(text)
            if (!explicit && (prices.values.distinct().size > 1 || prices.isEmpty() && excludedPrice)) {
                return PaymentLayout(ambiguous = true)
            }
            val index = prices.keys.maxByOrNull { heights[it] } ?: return PaymentLayout()
            if (index - header > 5) return PaymentLayout()
            val amount = prices.getValue(index)
            val main = groups[index].maxBy { it.height }
            val names = mutableListOf<String>()
            for (i in header + 1..minOf(index + 1, rows.lastIndex)) {
                if (i == index || i in prices) continue
                val name = rows[i].trim()
                if (!PaymentPageRules.validName(name) || controls.containsMatchIn(name) ||
                    discount.containsMatchIn(name) || labelled.containsMatchIn(name)) continue
                val line = groups[i].first()
                val distance = abs(line.center - main.center)
                if (distance > heights[index] * 4 + heights[i] || heights[i] * 2 < heights[header]) continue
                val right = groups[i].last().right
                val aligned = if (right != null && main.right != null) {
                    abs((line.left + right) - (main.left + main.right)) <= 2 * maxOf(heights[index], heights[i])
                } else abs(line.left - main.left) <= heights[index]
                if (!aligned) continue
                // 金额下方的短句常是活动或按钮。只有名称本身像商户时才采用。
                if (business.containsMatchIn(name) || i < index && heights[index] * 2 >= heights[i] * 3 &&
                    (i == index - 1 || i == index - 2 && rows[index - 1] in listOf("¥", "￥"))) names.add(name)
            }
            return PaymentLayout(amount, names.distinct().singleOrNull())
        }
    }
}
