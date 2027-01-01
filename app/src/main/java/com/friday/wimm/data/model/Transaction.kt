package com.friday.wimm.data.model

data class Transaction(
    val id: Long = 0,
    val amount: Double,
    val merchant: String,
    val categoryId: Long? = null,
    val source: String,
    val timestamp: Long,
    val note: String = "",
    val type: String = "expense", // "expense" 或 "income"
    val transactionNo: String? = null, // 交易单号，用于文件导入去重
    val dataSource: String = "file", // 手动、文件、支付页面、账单识别或旧版通知记录
    val fileId: Long = 0, // 关联的导入文件ID，0表示非文件导入
    val suggestedCategory: String? = null // 识别阶段的建议，入库时转换为实际分类编号
)

val Transaction.displayOrder: String
    get() = transactionNo.orEmpty().takeUnless { it.startsWith("notify_") || it.startsWith("page_") }.orEmpty()

fun Transaction.edited(amountText: String, name: String, direction: String, channel: String,
    time: Long, order: String, memo: String): Transaction {
    val input = amountText.trim()
    require(input.matches(Regex("""[0-9]{1,12}(?:[.][0-9]{1,2})?""")) && input.toDouble() > 0) {
        "金额须大于零，最多 12 位整数、2 位小数"
    }
    require(name.isNotBlank()) { "请填写商户或对方名称" }
    require(direction == "income" || direction == "expense") { "请选择收入或支出" }
    require(channel.isNotBlank()) { "请选择支付渠道" }
    val number = order.trim()
    require(!number.startsWith("notify_") && !number.startsWith("page_")) { "请填写真实交易单号" }
    val merchantName = when {
        name.trim() == merchant && merchant in listOf("未知收入", "未知支出") ->
            if (direction == "income") "未知收入" else "未知支出"
        else -> name.trim()
    }
    return copy(amount = input.toDouble(), merchant = merchantName, type = direction, source = channel,
        timestamp = time, note = memo, transactionNo = if (number == displayOrder) transactionNo else number.ifBlank { null })
}

internal fun manualTransaction(amount: String, name: String, direction: String, channel: String,
    timestamp: Long, memo: String, now: Long = System.currentTimeMillis()): Transaction {
    require(timestamp in 1..now) { "请核对交易时间，不能晚于现在" }
    val merchant = name.ifBlank { if (direction == "income") "未知收入" else "未知支出" }
    return Transaction(amount = 0.0, merchant = merchant, source = channel, timestamp = timestamp, dataSource = "manual")
        .edited(amount, merchant, direction, channel, timestamp, "", memo)
}
