package com.friday.wimm.ui.settings

import android.content.Context
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.friday.wimm.service.PaymentDiagnostics
import com.friday.wimm.service.RecognitionSamples
import com.friday.wimm.service.RecognitionSamples.Sample
import kotlinx.coroutines.*
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@Composable
internal fun SampleLibrary(context: Context, onBack: () -> Unit) {
    val prefs = remember { context.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE) }
    var enabled by remember { mutableStateOf(prefs.getBoolean(RecognitionSamples.ENABLED, false)) }
    var samples by remember { mutableStateOf(emptyList<Sample>()) }
    var selected by remember { mutableStateOf<Sample?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun runAction(success: String, action: () -> Unit) {
        if (busy) return
        busy = true
        scope.launch(Dispatchers.Main.immediate) {
            try {
                samples = withContext(Dispatchers.IO) {
                    action()
                    RecognitionSamples.list(context)
                }
                selected = null
                if (success.isNotEmpty()) Toast.makeText(context, success, Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(context, "操作失败，请刷新样本并检查存储空间", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(Unit) { runAction("") {} }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) runAction("日志和样本已导出") { RecognitionSamples.export(context, uri) }
    }
    var testing by remember { mutableStateOf(false) }
    if (testing) {
        val saved = remember { PaymentDiagnostics.weights(context) }
        RegressionScreen(context, saved, saved) { testing = false }
        return
    }
    val current = selected
    if (current != null) {
        SampleEditor(current, busy, onBack = { selected = null },
            onSave = { amount, merchant, type ->
                runAction("已保存标注，账本未修改") { RecognitionSamples.annotate(current, amount, merchant, type) }
            }, onDelete = { runAction("已删除样本") { RecognitionSamples.delete(current) } })
        return
    }
    SettingsDetail("截图样本与导出", onBack, backEnabled = !busy) {
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("保存识别截图", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Switch(enabled, onCheckedChange = {
                        enabled = it
                        prefs.edit().putBoolean(RecognitionSamples.ENABLED, it).apply()
                    })
                }
                Text("开启后保存自动、侧边和导入图片的完整画面及识别结果，包括未识别成功的图片。可能含姓名、单号或其他隐私，请勿在敏感页面使用。关闭后保留已有样本。",
                    style = MaterialTheme.typography.bodySmall)
                Text("本机最多 50 张或约 100 MB。空间不足时先清理最早的未标注样本。需保留文字坐标时，请同时开启「记录识别原文」。", style = MaterialTheme.typography.bodySmall)
            }
        }
        Text("压缩包未加密，包含全部样本、标注和近期支付日志。分享前请核对并删除不需要的样本。")
        Button(modifier = Modifier.fillMaxWidth(), enabled = !busy && samples.isNotEmpty(), onClick = {
            val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss"))
            export.launch("支付诊断与样本-$stamp.zip")
        }) { Text("导出日志和截图") }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("共 ${samples.size} 张 · 已标注 ${samples.count { it.expected != null }} 张", Modifier.weight(1f))
            TextButton(enabled = !busy, onClick = { runAction("") {} }) { Text("刷新") }
            TextButton(enabled = !busy && samples.isNotEmpty(), onClick = { clearing = true }) { Text("清空样本") }
        }
        OutlinedButton(onClick = { testing = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text("批量回归测试")
        }
        if (busy) LinearProgressIndicator()
        if (!busy && samples.isEmpty()) Text("开启保存后，下一次识别的截图会显示在这里。")
        samples.forEach { sample ->
            val data = sample.record
            val predicted = sample.prediction
            val label = when {
                sample.expected != null -> "已标注"
                predicted == null -> "未识别"
                else -> "待核对"
            }
            Card {
                SettingsRow("${data.getString("time").take(19).replace('T', ' ')} · $label",
                    data.getString("mode") + " · " + (predicted?.let { "${it.optString("merchant")}  ${it.optString("amount")} 元" }
                        ?: data.getString("reason")), !busy) { selected = sample }
            }
        }
    }
    if (clearing) AlertDialog(onDismissRequest = { clearing = false }, title = { Text("删除全部截图和标注？") },
        text = { Text("保留账单、支付日志和已导出的文件。") },
        confirmButton = { TextButton(onClick = {
            clearing = false
            runAction("已清空样本") { RecognitionSamples.clear(context) }
        }) { Text("清空") } },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text("取消") } })
}

@Composable
private fun SampleEditor(sample: Sample, busy: Boolean, onBack: () -> Unit,
    onSave: (String, String, String) -> Unit, onDelete: () -> Unit) {
    val predicted = sample.prediction
    val values = sample.expected ?: predicted
    var amount by remember(sample) { mutableStateOf(values?.optString("amount").orEmpty().takeUnless { it == "0" }.orEmpty()) }
    var merchant by remember(sample) { mutableStateOf(values?.optString("merchant").orEmpty().takeUnless { it.startsWith("未知") }.orEmpty()) }
    var type by remember(sample) { mutableStateOf(values?.optString("type").orEmpty()) }
    var deleting by remember { mutableStateOf(false) }
    val image by produceState<android.graphics.Bitmap?>(null, sample) {
        value = withContext(Dispatchers.IO) {
            val options = BitmapFactory.Options().apply { inSampleSize = 1 }
            while (sample.record.getInt("width") / options.inSampleSize > 1080) {
                options.inSampleSize = options.inSampleSize * 2
            }
            BitmapFactory.decodeFile(sample.image.path, options)
        }
    }
    SettingsDetail("核对识别结果", onBack, backEnabled = !busy) {
        Text("事件号 ${sample.record.getString("trace")} · ${sample.record.getString("mode")}")
        Text(sample.record.getString("reason") + "  " + sample.record.optString("layoutReason"))
        image?.let { Image(it.asImageBitmap(), "识别截图", Modifier.fillMaxWidth().heightIn(max = 520.dp)) }
        Text(predicted?.let {
            val direction = when (it.optString("type")) { "income" -> "收入"; "expense" -> "支出"; else -> "方向未知" }
            "原识别结果  $direction  ${it.optString("amount")} 元  ${it.optString("merchant")}"
        } ?: "未生成账单，可手动填写正确结果。")
        Text("请对照图片确认正确值。标注只用于复测，不会修改账本。", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(amount, { amount = it }, label = { Text("正确金额") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(merchant, { merchant = it }, label = { Text("正确商户") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilterChip(type == "expense", onClick = { type = "expense" }, label = { Text("支出") })
            FilterChip(type == "income", onClick = { type = "income" }, label = { Text("收入") })
        }
        val valid = RecognitionSamples.validLabel(amount, merchant, type)
        Button(enabled = valid && !busy, modifier = Modifier.fillMaxWidth(),
            onClick = { onSave(amount, merchant, type) }) { Text("确认并保存标注") }
        TextButton(enabled = !busy, onClick = { deleting = true }) { Text("删除此样本") }
    }
    if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("删除此截图和标注？") },
        confirmButton = { TextButton(onClick = { deleting = false; onDelete() }) { Text("删除") } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("取消") } })
}
