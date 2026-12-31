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
        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use {
            it.appendLine("支付诊断 · Android " + android.os.Build.VERSION.RELEASE + " · 写入失败次数（本次运行） $failures")
            it.appendLine("按时间和事件号排查。没有页面记录时，请检查无障碍授权、服务连接和日志时间范围。")
            it.appendLine("时间（含时区）\t事件号\t来源\t处理结果")
            it.write(snapshot)
        }
    }

    fun clear(context: Context) {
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
