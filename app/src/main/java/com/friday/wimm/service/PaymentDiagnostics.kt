package com.friday.wimm.service

import android.content.Context
import android.net.Uri
import android.content.ComponentName
import android.provider.Settings
import kotlinx.coroutines.flow.update
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.OffsetDateTime
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

object PaymentDiagnostics {
    private val writer = Executors.newSingleThreadExecutor()
    private val counter = AtomicLong(System.currentTimeMillis())
    val observing = MutableStateFlow(false)
    val buttonAvailable = MutableStateFlow(false)
    data class Reading(val time: Long, val channel: String, val origin: String, val result: String)
    private val last = MutableStateFlow<Reading?>(null)
    val recent = last.asStateFlow()

    fun report(time: Long, channel: String, origin: String, result: String) {
        val label = when (channel) {
            "wechat" -> "微信"
            "alipay" -> "支付宝"
            else -> "当前页面"
        }
        val reading = Reading(time, label, if (origin == "manual") "侧边按钮" else "支付页面", result)
        last.update { if (it == null || it.time <= time) reading else it }
    }

    fun pageAccess(context: Context): Boolean {
        val component = ComponentName(context, PaymentAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        return enabled.orEmpty().split(':').any { ComponentName.unflattenFromString(it) == component }
    }

    const val LOG_OCR = "log_ocr_text"
    @Volatile internal var lastImageLines: List<ReceiptParser.Line> = emptyList()
        private set

    internal fun weights(context: Context): ScoreWeights {
        val prefs = context.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE)
        return ScoreRule.entries.associateWith { prefs.getInt("ocr_score_$it", it.points).coerceIn(0, 100) }
    }

    internal fun merchantWords(context: Context): MerchantWords {
        val prefs = context.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE)
        val defaults = MerchantWords()
        return MerchantWords(prefs.getString("ocr_bonus_words", defaults.bonus) ?: defaults.bonus,
            prefs.getString("ocr_penalty_words", defaults.penalty) ?: defaults.penalty)
    }

    internal fun saveWeights(context: Context, weights: ScoreWeights, words: MerchantWords = merchantWords(context)) {
        val editor = context.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE).edit()
        ScoreRule.entries.forEach { editor.putInt("ocr_score_$it", (weights[it] ?: it.points).coerceIn(0, 100)) }
        editor.putString("ocr_bonus_words", words.bonus).putString("ocr_penalty_words", words.penalty).apply()
    }

    @Synchronized internal fun enableImageLog(context: Context, enabled: Boolean) {
        context.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE).edit().putBoolean(LOG_OCR, enabled).apply()
        if (!enabled) lastImageLines = emptyList()
    }

    @Synchronized internal fun recordImage(context: Context, trace: Long, raw: List<ReceiptParser.Line>, layout: PaymentLayout) {
        val summary = "候选数=${layout.candidates.size} 判断=${layout.reason.ifBlank { "已确定金额和商户" }}"
        val prefs = context.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean(LOG_OCR, false)) {
            event(context, "账单识别", "OCR $summary", trace)
            return
        }
        // 在纠错前记录文字与位置。禁止将密码页、验证码和安全码写入本机日志或回放。
        if (RecognitionSamples.sensitivePage(raw)) {
            lastImageLines = emptyList()
            event(context, "账单识别", "OCR 敏感页面，跳过原文", trace)
            return
        }
        lastImageLines = raw.take(500).map { it.copy(text = it.text.take(512)) }
        val detail = lastImageLines.joinToString(" | ") {
            "[${it.left},${it.center},${it.height},${it.right}] " + it.text.replace(Regex("[\r\n\t]"), " ")
        }
        val scores = layout.candidates.joinToString(" ") { "行${it.row + 1}=${it.exclusion.ifBlank { it.score.toString() }}" }
        val suffix = if (detail.length > 32768 || raw.size > 500 || raw.any { it.text.length > 512 }) "…已截断" else ""
        event(context, "账单识别", "OCR $summary $scores 原文=${detail.take(32768)}$suffix", trace)
    }

    @Volatile private var failures = 0

    fun event(context: Context, source: String, step: String, trace: Long = counter.incrementAndGet()): Long {
        val time = OffsetDateTime.now()
        val dir = context.applicationContext.noBackupFilesDir
        writer.execute {
            try {
                val file = File(dir, "payment.log")
                if (file.length() >= 524288) {
                    check(file.renameTo(File(dir, "payment.previous")))
                }
                file.appendText("$time\t$trace\t$source\t$step\n")
            } catch (_: Exception) {
                failures++
            }
        }
        return trace
    }

    internal fun performance(context: Context, stage: String, started: Long) {
        val elapsed = android.os.SystemClock.elapsedRealtime() - started
        event(context, "性能", "$stage 耗时=${elapsed}ms")
    }

    fun export(context: Context, uri: Uri) {
        val log = snapshot(context)
        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(log) }
    }

    internal fun snapshot(context: Context): String {
        val accessible = pageAccess(context)
        val power = context.getSystemService(android.os.PowerManager::class.java)
        event(context, "系统", "导出时状态 页面授权=$accessible 页面服务=${observing.value} 侧边按钮=${buttonAvailable.value}" +
            " 省电=${power.isPowerSaveMode} 电池优化豁免=${power.isIgnoringBatteryOptimizations(context.packageName)}")
        val prefs = context.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE)
        event(context, "系统", "导出时设置 自动截图OCR=" + (ReceiptImport.supportsCapture && prefs.getBoolean(ReceiptImport.AUTO_CAPTURE, true)) +
            " 读取页面文字=" + prefs.getBoolean(ReceiptImport.READ_PAGE_TEXT, !ReceiptImport.supportsCapture) +
            " 侧边截图=" + prefs.getBoolean(ReceiptImport.ENABLE_CAPTURE, false))
        val snapshot = writer.submit<String> {
            listOf("payment.previous", "payment.log").joinToString("") {
                val f = File(context.noBackupFilesDir, it)
                if (f.exists()) f.readText() else ""
            }
        }.get()
        return buildString {
            appendLine("支付诊断 · Android " + android.os.Build.VERSION.RELEASE + " · 写入失败次数（本次运行） $failures")
            appendLine("按时间和事件号排查。没有页面记录时，请检查无障碍授权、服务连接和日志时间范围。")
            appendLine("时间（含时区）\t事件号\t来源\t处理结果")
            append(snapshot)
        }
    }

    @Synchronized fun clear(context: Context) {
        lastImageLines = emptyList()
        writer.submit {
            for (name in listOf("payment.previous", "payment.log")) {
                val f = File(context.noBackupFilesDir, name)
                check(!f.exists() || f.delete())
            }
            last.value = null
            failures = 0
        }.get()
    }
}

internal suspend fun Context.processPaymentPage(channel: String, time: Long,
    key: String, trace: Long, recognize: () -> PaymentRules.Decision): com.friday.wimm.data.model.Transaction? {
    val origin = "accessibility"
    var stage = "识别"
    try {
        val decision = recognize()
        PaymentDiagnostics.event(this, channel, decision.reason, trace)
        val bill = decision.bill
        if (bill == null) {
            PaymentDiagnostics.report(time, channel, origin, decision.hint)
            return null
        }
        stage = "写入"
        val result = (applicationContext as com.friday.wimm.MyApplication).transactionRepository.insertDeduplicated(bill, key)
        PaymentDiagnostics.event(this, channel, result.reason + " 记录编号=" + result.id, trace)
        val saved = result.saved ?: bill
        val fields = listOf(if (saved.type == "expense") "支出" else "收入",
            if (saved.amount > 0) "已有金额" else "缺少金额",
            if (saved.merchant.startsWith("未知")) "缺少商户" else "已有商户")
        PaymentDiagnostics.report(time, channel, origin, fields.joinToString(" · ") + "\n" + result.reason)
        if (result.id > 0 && bill.amount > 0 && PaymentRules.compatible(saved, bill)) {
            return saved.copy(id = result.id)
        }
        return null
    } catch (e: Exception) {
        PaymentDiagnostics.report(time, channel, origin, stage + "失败，请查看支付诊断日志")
        PaymentDiagnostics.event(this, channel, stage + "失败 " + e.javaClass.simpleName, trace)
        return null
    }
}
