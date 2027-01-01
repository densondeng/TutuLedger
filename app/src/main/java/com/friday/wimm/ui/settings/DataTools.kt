package com.friday.wimm.ui.settings

import com.friday.wimm.R
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.friday.wimm.MyApplication
import com.friday.wimm.service.PaymentDiagnostics
import com.friday.wimm.data.database.LedgerBackup
import com.friday.wimm.ui.theme.*
import kotlinx.coroutines.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import org.json.JSONObject

@Composable
internal fun DataTools(app: MyApplication, diagnostics: Boolean, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val appearance = LocalAppearance.current
    val backup = remember { LedgerBackup(app) }
    var busy by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<JSONObject?>(null) }
    fun runTask(success: String, work: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch(Dispatchers.Main.immediate) {
            try {
                work()
                if (success.isNotEmpty()) Toast.makeText(app, success, Toast.LENGTH_LONG).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(app, "操作失败，请检查文件格式和可用空间", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) runTask("账本已备份") { withContext(Dispatchers.IO) { backup.write(uri) } }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runTask("") { preview = withContext(Dispatchers.IO) { backup.read(uri) } }
    }
    val log = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) runTask("支付诊断日志已导出") {
            withContext(Dispatchers.IO) { PaymentDiagnostics.export(app, uri) }
        }
    }
    var samples by remember { mutableStateOf(false) }
    if (samples) {
        SampleLibrary(app) { samples = false }
        return
    }
    var tuning by remember { mutableStateOf(false) }
    if (tuning) {
        RecognitionTuning(app) { tuning = false }
        return
    }
    var clear by remember { mutableStateOf(false) }
    SettingsDetail(if (diagnostics) "支付诊断" else "备份与恢复", onBack, backEnabled = !busy) {
        if (busy) LinearProgressIndicator()
        if (diagnostics) {
            Text("遇到漏记或金额错误时，记下付款时间并尽快导出。单独导出的文本日志不含截图。若曾开启原文记录，导出文件可能含姓名、商户、金额和单号，分享前请检查。",
                style = MaterialTheme.typography.bodyMedium)
            Card {
                SettingsRow("导出支付诊断日志", "查看页面读取、金额识别、去重和保存结果", !busy) {
                    val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss"))
                    log.launch("支付诊断-$stamp.txt")
                }
            }
            Card {
                SettingsRow("清空支付诊断日志", "保留账单和单独保存的识别样本", !busy, destructive = true) { clear = true }
            }
            Card {
                SettingsRow("截图样本与导出", "保存识别截图、核对结果、打包导出日志和样本", !busy) { samples = true }
            }
            Card {
                SettingsRow("识别调试与打分", "开启原文日志、回放识别、调整金额和商户评分", !busy) { tuning = true }
            }
        } else {
            Text("换手机或恢复旧账本前，建议先做一次完整备份。备份文件未加密，请妥善保存。",
                style = MaterialTheme.typography.bodyMedium)
            Card {
                SettingsRow("完整备份", "包含账单、卡片、分类和皮肤。自定义主题需单独导出", !busy) {
                    create.launch("${app.getString(R.string.app_name)}-" + LocalDate.now() + ".wimm")
                }
            }
            Card {
                SettingsRow("恢复备份", "先预览交易笔数，确认后将替换当前账本", !busy, destructive = true) {
                    open.launch(arrayOf("*/*"))
                }
            }
        }
    }
    if (clear) AlertDialog(onDismissRequest = { clear = false }, title = { Text("清空本机诊断记录？") },
        confirmButton = { TextButton(onClick = {
            clear = false
            runTask("诊断日志已清空") { withContext(Dispatchers.IO) { PaymentDiagnostics.clear(app) } }
        }) { Text("清空") } },
        dismissButton = { TextButton(onClick = { clear = false }) { Text("取消") } })
    preview?.let { doc ->
        AlertDialog(onDismissRequest = { preview = null }, title = { Text("确认覆盖当前账本？") },
            text = { Text("将恢复 " + doc.getJSONArray("transactions").length() + " 笔交易和 " +
                doc.getJSONArray("cards").length() + " 张卡片。现有账单将被替换，请先备份。") },
            confirmButton = {
                TextButton(onClick = {
                    preview = null
                    runTask("恢复完成") {
                        withContext(Dispatchers.IO) { backup.restore(doc) }
                        appearance.select(Skin.valueOf(doc.getString("skin")), LedgerDisplayMode.valueOf(doc.getString("mode")))
                    }
                }) { Text("覆盖并恢复") }
            }, dismissButton = { TextButton(onClick = { preview = null }) { Text("取消") } })
    }
}
