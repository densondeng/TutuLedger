package com.friday.wimm.service

// 每次读取单独收集，诊断只输出计数，不保存页面原文。
internal class PaymentPageFields {
    private val values = mutableListOf<String>()
    private var characters = 0
    private var tooLong = 0
    var visited = 0
    var visible = 0
    var skippedInputs = 0
    var limited = false

    fun add(value: CharSequence?) {
        if (value.isNullOrBlank()) return
        // 某些页面把整张回执放进一个控件。超限时不截断，避免截掉时间或半个单号。
        if (value.length > 4096 || characters + value.length > 16384) {
            tooLong++
            return
        }
        val field = value.toString().trim()
        if (field != values.lastOrNull()) {
            values.add(field)
            characters += field.length
        }
    }

    val complete: Boolean get() = !limited && tooLong == 0 && skippedInputs == 0
    val text: String get() = values.joinToString(" | ")

    fun summary(): String = "节点数=$visited 可见控件数=$visible 跳过输入控件=$skippedInputs 文字字段数=${values.size} " +
        "超长字段数=$tooLong 读取达上限=$limited"

    fun emptyReason(): String = when {
        tooLong > 0 -> "页面文字过长，未提取到交易信息"
        limited -> "已达页面读取上限，未找到交易文字"
        visible == 0 && skippedInputs > 0 -> "已跳过输入框和密码框，未找到可读文字"
        visible == 0 -> "未找到可见控件，请停留在支付成功页"
        else -> "页面未提供可读取的文字，可尝试导入账单截图"
    }

    fun retryDelay(attempt: Int): Long? = when {
        values.isNotEmpty() -> null
        attempt == 1 -> 300L
        attempt == 2 -> 700L
        else -> null
    }
}

// 仅对同一支付窗口限频，新窗口和用户主动点击不等待。
internal class PaymentScanSchedule {
    private var lastKey = ""
    private var lastRead = 0L

    fun shouldRead(key: String, now: Long): Boolean {
        if (key == lastKey && now - lastRead < 350L) return false
        lastKey = key
        lastRead = now
        return true
    }
}
