package com.friday.wimm.service

import com.friday.wimm.data.model.Transaction

internal object PaymentCapture {
    // 相对上次识别结束的等待时间。内容变化不会重置预算，也不会并发截图。
    private val delays = listOf(450L, 800L, 1400L, 2400L, 3800L)
    fun delayFor(attempt: Int): Long? = delays.getOrNull(attempt - 1)

    // 自动截图比文字读取更严格。不能仅凭窗口名包含 wallet/pay 就截取密码、付款码或登录页。
    private val resultWindow = Regex("PayResult|PaySuccess|TransferResult|CashierResult", RegexOption.IGNORE_CASE)
    private val sensitiveWindow = Regex("Password|Passwd|Pwd|Verify|Login|Input|Security|Auth|PinCode", RegexOption.IGNORE_CASE)

    fun eligible(channel: String, window: String): Boolean {
        if (sensitiveWindow.containsMatchIn(window)) return false
        return when (channel) {
            "wechat" -> window == "WalletBrandUI" || window == "WalletMerchantPayUI" ||
                window == "RemittanceUI" || resultWindow.containsMatchIn(window)
            "alipay" -> PaymentPageRules.isAlipayResult(channel, window) || resultWindow.containsMatchIn(window)
            else -> false
        }
    }

    data class Result(val reason: String, val bill: Transaction? = null, val retry: Boolean = false)

    fun parse(lines: List<ReceiptParser.Line>, channel: String, now: Long, key: String,
        layout: PaymentLayout = PaymentLayout.analyze(lines)): Result {
        val rows = layout.content ?: ReceiptParser.readingOrder(lines)
        if (rows.size > 500 || rows.sumOf { it.length } > 16384) return Result("页面内容过多")
        val text = ReceiptParser.normalize(rows).joinToString(" | ")
        if ("支付中" in text && !PaymentPageRules.excludesPayment(text.replace("支付中", ""))) {
            return Result("等待支付结束", retry = true)
        }
        if (PaymentPageRules.excludesPayment(text)) return Result("历史账单、敏感页面或未完成交易")
        if (layout.reviewOnly) return Result(layout.reason, retry = true)
        if (!PaymentPageRules.liveResult(text)) return Result("未见支付完成标记", retry = true)
        // 自动入账沿用支付页的时间校验、单号和去重规则。图片草稿只用于交叉验证和补充商户。
        if (layout.ambiguous) return Result(layout.reason.ifBlank { "未找到唯一实付金额" }, retry = true)
        val decision = PaymentRules.parse(text, channel, "accessibility", now, key, layout.amount)
        val bill = decision.bill ?: return Result(decision.reason, retry = decision.reason.contains("等待页面更新"))
        if (bill.amount <= 0) return Result("缺少明确金额", retry = true)
        val image = ReceiptParser.imageDraft(lines, channel, now, layout = layout)
            ?: return Result("未识别到单笔账单", retry = true)
        if (image.source != channel || image.amount != bill.amount || image.type != bill.type) {
            return Result("渠道、金额或方向不一致")
        }
        val merchant = PaymentPageRules.confirmedMerchant(bill, image) ?: bill.merchant
        return Result("支付已确认", bill.copy(merchant = merchant))
    }
}
