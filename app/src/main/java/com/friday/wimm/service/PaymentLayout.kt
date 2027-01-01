package com.friday.wimm.service

import com.friday.wimm.service.ReceiptParser.Line
import kotlin.math.abs

internal enum class ScoreRule(val label: String, val points: Int) {
    PAID("明确实付", 60), CURRENCY("货币符号或元", 35), LARGE("金额大字", 30),
    COMPACT("完整简版回执", 25), DECIMAL("两位小数", 15), NEAR_TITLE("靠近成功标题", 10),
    ABOVE("商户在上方", 35), BELOW("商户在下方", 35), SAME("商户同行", 55),
    ALIGNED("居中对齐", 20), CLOSE("紧邻金额", 15), BUSINESS("店名特征", 10),
    PENALTY("商户关键词扣分", 15), AMOUNT_MIN("金额最低分", 45), NAME_MIN("商户最低分", 50)
}

internal typealias ScoreWeights = Map<ScoreRule, Int>

internal data class MerchantWords(
    val bonus: String = "公司 餐厅 饭店 超市 商行 商店 便利店 门店 药房 商场 书店 咖啡 餐饮 分店 茶饮 面馆 食堂 服务站 服务中心 会员店",
    val penalty: String = "服务 银行 会员 活动 成功 立减"
) {
    private fun terms(input: String) = input.split(Regex("[，,、\\s]+")).filter { it.isNotEmpty() }.distinct()
    val positive = terms(bonus)
    val negative = terms(penalty)
}

internal data class PaymentLayout(
    val amount: Double? = null,
    val merchant: String? = null,
    val ambiguous: Boolean = false,
    val candidates: List<Candidate> = emptyList(),
    val reason: String = "",
    val content: List<String>? = null,
    val reviewOnly: Boolean = false
) {
    data class Candidate(val value: String, val row: Int, val factors: Map<ScoreRule, Int>, val exclusion: String = "") {
        val score = factors.values.sum()
    }

    companion object {
        private val price = Regex("""(?<![0-9.,])([¥￥]?)\s*((?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(?:\.[0-9]{1,2})?)(元?)(?![0-9.,])""")
        private val labelled = Regex("""(?:实付(?:金额)?|实际支付|实际付款|支付金额):?""")
        private val discountLabel = Regex("""(?:原价|已优惠|优惠金额|优惠|立减|已省|折扣|减免|抵扣|红包|返现|优惠券|余额):?""")
        private val discount = Regex("原价|优惠|立减|已省|折扣|减免|抵扣|红包|返现|广告|推荐|返券|积分|余额|最高可")
        private val controls = Regex("扫码|收据|凭证|按钮|已支付|明细|再来一单|此次支付|本次支付|更多|我的|抽奖|有礼|服务通知|摇一摇|分享|查看|打开|进入|关注|推荐|钱包|零钱|付款码|收款码|支付有礼|点击|支付有奖|小程序|回首页|立即|继续|支持|到账|订单|付款|收款|交易|单号|关闭|福利|去使用|商户|商家|确认|退出|已省|[：:！？!?%]")
        private val business = Regex("[店馆铺社厂站]$")
        private val promotionName = Regex("原价|优惠|已省|折扣|减免|抵扣|红包|返现|广告|推荐|返券|积分|余额|最高可|立减券|立减[0-9]")
        private val uncertain = Regex("交易成功|支付.功|支付成.|付款.功|付款成.")

        fun analyze(lines: List<Line>, weights: ScoreWeights = emptyMap(), words: MerchantWords = MerchantWords()): PaymentLayout {
            if (lines.size > 500 || lines.sumOf { it.text.length } > 16384) return PaymentLayout(reason = "页面内容过多")
            val normalized = lines.map { line ->
                val value = ReceiptParser.normalize(listOf(line.text)).firstOrNull().orEmpty()
                if (value == line.text) line else line.copy(text = value)
            }
            val all = ReceiptParser.groupRows(ReceiptContent.joinParts(normalized))
            val allRows = all.map { row -> row.joinToString("") { it.text } }
            val end = ReceiptContent.end(allRows)
            val groups = all.take(end)
            val rows = allRows.take(end)
            val content = groups.flatMapIndexed { i, row ->
                if (PaymentPageRules.successTitle.matches(rows[i])) listOf(rows[i]) else row.map { it.text }
            }
            val text = content.joinToString(" | ")
            val joined = allRows.joinToString(" | ")
            if (PaymentPageRules.blockedPage(joined) && !PaymentPageRules.blockedPage(text))
                return PaymentLayout(ambiguous = true, reason = "存在敏感或未完成提示")
            if (ReceiptContent.incomplete(text)) return PaymentLayout(ambiguous = true, reason = "金额小数位置不明确，请核对")
            val layout = score(groups, rows, text, weights, words)
            val ignored = (end until allRows.size).map { Candidate(allRows[it], it, emptyMap(), "推广区") }
            return layout.copy(content = content, candidates = layout.candidates + ignored)
        }

        private fun score(groups: List<List<Line>>, rows: List<String>, text: String,
            weights: ScoreWeights, words: MerchantWords): PaymentLayout {
            if ("出站成功" in text) {
                val trip = PaymentPageRules.exitPayment(text, "", "ocr", 0L, null)
                    ?: return PaymentLayout(reason = "地铁出站，未确认支付成功和有效票价")
                return PaymentLayout(trip.amount, trip.merchant, reason = "地铁出站 · 交通")
            }
            if (PaymentPageRules.excludesPayment(text) || "转账" in text || "退款" in text)
                return PaymentLayout(reason = "非即时付款或收款页")
            val review = !PaymentPageRules.liveResult(text)
            val headers = rows.indices.filter {
                PaymentPageRules.successTitle.matches(rows[it]) || review && uncertain.matches(rows[it])
            }
            if (headers.size > 1) return PaymentLayout(ambiguous = true, reason = "存在多笔回执")
            val header = headers.singleOrNull() ?: return PaymentLayout(reason = "未找到独立的成功标题")
            val heights = groups.map { row -> row.maxOf { it.height }.coerceAtLeast(1) }
            val compact = PaymentPageRules.compactPayment(rows.joinToString(" | "))
            val hasFooter = PaymentPageRules.finish.matches(rows.last())
            val candidates = mutableListOf<Candidate>()
            val amounts = mutableListOf<Candidate>()
            val inline = mutableMapOf<Int, String>()
            fun points(rule: ScoreRule) = weights.getOrDefault(rule, rule.points).coerceIn(0, 100)
            fun reject(reason: String) = PaymentLayout(ambiguous = true, candidates = candidates, reason = reason)

            for (i in header + 1 until rows.size) {
                val value = rows[i]
                val previous = rows[i - 1]
                // 相邻数字块可能属于两笔金额，或店名中含数字。保留块之间的边界，不拼出新金额。
                val parts = ReceiptParser.normalize(groups[i].map { it.text })
                val separated = parts.joinToString(" ").replace(Regex("""(?<=\d)\s*\.\s*(?=\d)"""), ".")
                if (separated.split(' ').count { price.matches(it) } > 1) return reject("同行有独立数字")
                val matches = price.findAll(separated).filter {
                    it.groupValues[1].isNotEmpty() || it.groupValues[3].isNotEmpty() || '.' in it.groupValues[2] ||
                        labelled.matches(separated.substring(0, it.range.first).trim()) || labelled.matches(previous)
                }.toList()
                if (matches.isEmpty()) continue
                if (discount.containsMatchIn(value) || discountLabel.matches(previous)) {
                    candidates.add(Candidate(value, i, emptyMap(), "优惠、余额或推广"))
                    continue
                }
                if (matches.size > 1) return reject("同行存在多个金额")
                val match = matches.single()
                val number = match.groupValues[2]
                val amount = number.replace(",", "").toDoubleOrNull() ?: continue
                if (amount <= 0 || amount >= 1e12) return reject("金额超出范围")
                val left = separated.substring(0, match.range.first).trim()
                val right = separated.substring(match.range.last + 1).trim()
                val explicit = labelled.matches(left) || left.isEmpty() && labelled.matches(previous)
                val currency = match.groupValues[1].isNotEmpty() || match.groupValues[3].isNotEmpty() ||
                    previous == "¥" || previous == "￥"
                val large = heights[i] * 2 >= heights[header] * 3
                val decimal = number.substringAfter('.', "").length == 2
                val shortReceipt = compact?.second == amount
                val side = ReceiptParser.normalize(listOf(if (left.isEmpty()) right else left)).firstOrNull().orEmpty()
                if (side.startsWith("-") || side.startsWith("+")) return reject("金额带有收支符号")
                if (side.isNotEmpty() && !explicit && !currency && parts.size == 1) {
                    candidates.add(Candidate(value, i, emptyMap(), "无币种且数字与文字相连"))
                    continue
                }
                if (left.isNotEmpty() && right.isNotEmpty() || side.isNotEmpty() && !explicit &&
                    (!PaymentPageRules.validName(side) || controls.containsMatchIn(side))) {
                    candidates.add(Candidate(value, i, emptyMap(), "非独立金额"))
                    continue
                }
                if (!explicit && !currency && !shortReceipt && !(decimal && large)) {
                    candidates.add(Candidate(value, i, emptyMap(), "缺少币种或大字依据"))
                    continue
                }
                val factors = buildMap {
                    if (explicit) put(ScoreRule.PAID, points(ScoreRule.PAID))
                    if (currency) put(ScoreRule.CURRENCY, points(ScoreRule.CURRENCY))
                    if (large) put(ScoreRule.LARGE, points(ScoreRule.LARGE))
                    if (decimal) put(ScoreRule.DECIMAL, points(ScoreRule.DECIMAL))
                    if (i - header <= 5) put(ScoreRule.NEAR_TITLE, points(ScoreRule.NEAR_TITLE))
                    if (shortReceipt) put(ScoreRule.COMPACT, points(ScoreRule.COMPACT) * (if (hasFooter) 100 else 80) / 100)
                }
                val candidate = Candidate(amount.toString(), i, factors)
                amounts.add(candidate)
                candidates.add(candidate)
                if (!explicit && side.isNotEmpty()) inline[i] = side
            }
            // 两个不同的未标注金额不能仅靠分数决定。相同金额重复出现时保留同行商户。
            val paid = amounts.filter { ScoreRule.PAID in it.factors }
            val pool = paid.ifEmpty { amounts }
            if (pool.isEmpty()) {
                if (candidates.isNotEmpty()) return reject("缺少可靠金额")
                val possible = rows.drop(header + 1).filter { PaymentPageRules.validName(it) &&
                    !controls.containsMatchIn(it) && !promotionName.containsMatchIn(it) && words.positive.any(it::contains) }
                return PaymentLayout(merchant = possible.singleOrNull(), reason = "未找到金额，仅供核对", reviewOnly = true)
            }
            if (pool.distinctBy { it.value }.size > 1) return reject("存在不同的候选金额")
            val best = pool.maxBy { it.score }
            if (best.score < points(ScoreRule.AMOUNT_MIN)) return reject("金额未达最低分")
            val index = best.row
            val main = groups[index].maxBy { it.height }
            val names = mutableListOf<Candidate>()
            for (i in header + 1..rows.lastIndex) {
                val same = inline[i] != null && amounts.any { it.row == i && it.value == best.value }
                if (!same && (abs(i - index) > 2 || amounts.any { it.row == i })) continue
                val name = inline[i] ?: rows[i].trim().removePrefix("|").removePrefix("｜")
                if (candidates.any { it.row == i && it.exclusion.isNotEmpty() }) continue
                val exclusion = when {
                    name.all(Char::isDigit) && compact?.first != name -> "独立数字，无法确认商户"
                    PaymentPageRules.finish.matches(name) -> "页面按钮"
                    promotionName.containsMatchIn(name) -> "优惠、余额或推广"
                    controls.containsMatchIn(name) || labelled.containsMatchIn(name) -> "操作或字段标签"
                    !PaymentPageRules.validName(name, allowNumeric = compact?.first == name) -> "非商户文字"
                    else -> ""
                }
                if (exclusion.isNotEmpty()) {
                    candidates.add(Candidate(name, i, emptyMap(), exclusion))
                    continue
                }
                val line = groups[i].first()
                val distance = abs(line.center - main.center)
                val right = groups[i].last().right
                val aligned = if (right != null && main.right != null) {
                    abs((line.left + right) - (main.left + main.right)) <= 2 * maxOf(heights[index], heights[i])
                } else abs(line.left - main.left) <= heights[index]
                val compactName = hasFooter && compact?.first == name && compact.second == best.value.toDouble()
                if (!same && !compactName && (!aligned || distance > heights[index] * 4 + heights[i] ||
                        heights[i] * 2 < heights[header])) {
                    candidates.add(Candidate(name, i, emptyMap(), "距离、字号或对齐不符"))
                    continue
                }
                val position = when {
                    same -> ScoreRule.SAME
                    i < index -> ScoreRule.ABOVE
                    else -> ScoreRule.BELOW
                }
                val factors = buildMap {
                    put(position, points(position))
                    if (!same && aligned) put(ScoreRule.ALIGNED, points(ScoreRule.ALIGNED))
                    if (same || abs(i - index) == 1 || compactName) put(ScoreRule.CLOSE, points(ScoreRule.CLOSE))
                    if (business.containsMatchIn(name) || words.positive.any(name::contains))
                        put(ScoreRule.BUSINESS, points(ScoreRule.BUSINESS))
                    if (words.negative.any(name::contains)) put(ScoreRule.PENALTY, -points(ScoreRule.PENALTY))
                }
                names.add(Candidate(name, i, factors))
            }
            candidates.addAll(names)
            val ranked = names.sortedByDescending { it.score }.distinctBy { it.value }
            val reason = when {
                ranked.isEmpty() -> "附近没有可靠商户"
                ranked.first().score < points(ScoreRule.NAME_MIN) -> "商户未达最低分"
                ranked.size > 1 && ranked[0].score - ranked[1].score < 20 -> "商户分差不足 20"
                else -> ""
            }
            return PaymentLayout(best.value.toDouble(), ranked.firstOrNull()?.value?.takeIf { reason.isEmpty() },
                candidates = candidates, reason = if (review) "收支方向待确认，仅供核对" else reason, reviewOnly = review)
        }
    }
}
