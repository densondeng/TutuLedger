package com.friday.wimm.ui.settings

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.friday.wimm.service.*
import kotlinx.coroutines.*
import kotlin.math.roundToInt

@Composable
internal fun RecognitionTuning(context: Context, onBack: () -> Unit) {
    val prefs = remember { context.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE) }
    var logging by remember { mutableStateOf(prefs.getBoolean(PaymentDiagnostics.LOG_OCR, false)) }
    var saved by remember { mutableStateOf(PaymentDiagnostics.weights(context)) }
    var weights by remember { mutableStateOf(saved) }
    var savedWords by remember { mutableStateOf(PaymentDiagnostics.merchantWords(context)) }
    var words by remember { mutableStateOf(savedWords) }
    var editingWords by remember { mutableStateOf(false) }
    var sample by remember { mutableStateOf<List<ReceiptParser.Line>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var edits by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun load(lines: List<ReceiptParser.Line>) {
        sample = ReceiptParser.groupRows(lines).flatten()
        edits = sample.joinToString("\n") { it.text.replace('\n', ' ') }
        message = if (sample.isEmpty()) "暂无可回放的文字，请选择截图或开启原文记录后再识别。" else ""
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            loading = true
            try {
                val lines = withContext(Dispatchers.IO) {
                    val bitmap = requireNotNull(ReceiptImport.loadBitmap(context, uri))
                    try {
                        ReceiptImport.readLines(bitmap)
                    } finally {
                        bitmap.recycle()
                    }
                }
                load(lines)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = "图片读取失败，请重新选择。"
            } finally {
                loading = false
            }
        }
    }
    val rows = remember(edits) { edits.lines() }
    val valid = sample.isNotEmpty() && sample.size == rows.size
    val lines = remember(sample, edits) {
        if (valid) ReceiptParser.correctImageLines(sample.mapIndexed { i, line -> line.copy(text = rows[i]) }) else emptyList()
    }
    val layout = remember(lines, weights, words) { PaymentLayout.analyze(lines, weights, words) }
    val draft = remember(lines, layout) { ReceiptParser.imageDraft(lines, null, System.currentTimeMillis(), layout = layout) }

    var testing by remember { mutableStateOf(false) }
    var rule by remember { mutableStateOf(ScoreRule.ABOVE) }
    val scroll = androidx.compose.foundation.rememberScrollState()
    if (testing) {
        RegressionScreen(context, saved, weights, savedWords, words) { testing = false }
        return
    }
    SettingsDetail("识别调试与打分", onBack, scroll) {
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("记录识别原文", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Switch(logging, onCheckedChange = {
                        logging = it
                        PaymentDiagnostics.enableImageLog(context, it)
                        if (!it) load(emptyList())
                    })
                }
                Text("开启后，自动截图、侧边截图和导入图片的文字及位置会写入本机支付诊断日志，可能含姓名和单号。关闭后旧日志仍需在支付诊断中清空。",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        Text("试算只在本页进行，不会入账。改分后立即重算，保存后用于后续支付截图。")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { picker.launch("image/*") }, enabled = !loading) { Text("选择截图") }
            OutlinedButton(onClick = { load(PaymentDiagnostics.lastImageLines) }, enabled = !loading && logging) { Text("回放最近一次") }
        }
        if (loading) LinearProgressIndicator()
        if (message.isNotEmpty()) Text(message)
        if (sample.isNotEmpty()) {
            OutlinedTextField(edits, { edits = it }, modifier = Modifier.fillMaxWidth(), maxLines = 7,
                label = { Text("识别原文 · 可改字，请保留行数") }, isError = !valid)
            if (!valid) Text("请保留 ${sample.size} 行，让文字与原位置一一对应。")
        }
        if (valid) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("试算结果", style = MaterialTheme.typography.titleMedium)
                    Text("金额  ${draft?.amount?.takeIf { it > 0 } ?: "未确定"}    商户  ${draft?.merchant?.takeIf { it.isNotBlank() } ?: "未确定"}")
                    val direction = when (draft?.type) {
                        "expense" -> "支出"
                        "income" -> "收入"
                        else -> "待核对"
                    }
                    Text("收支方向  $direction")
                    if (layout.reason.isNotEmpty()) Text(layout.reason)
                    layout.candidates.forEach { item ->
                        Text("第${item.row + 1}行  ${item.value}  ·  " + item.exclusion.ifBlank { "${item.score} 分" })
                        if (item.factors.isNotEmpty()) Text(item.factors.entries.joinToString("  ") {
                            "${it.key.label} " + if (it.value > 0) "+${it.value}" else it.value.toString()
                        },
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        OutlinedButton(onClick = { editingWords = !editingWords }) {
            Text(if (editingWords) "收起关键词" else "编辑商户关键词")
        }
        if (editingWords) {
            Text("用空格或逗号分隔，每栏最多 500 字。每类最多计一次，分值可在下方选择「店名特征」和「商户关键词扣分」调整。", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(words.bonus, { if (it.length <= 500) words = words.copy(bonus = it) },
                label = { Text("加分词") }, maxLines = 4, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(words.penalty, { if (it.length <= 500) words = words.copy(penalty = it) },
                label = { Text("扣分词") }, maxLines = 4, modifier = Modifier.fillMaxWidth())
        }
        Text("评分参数", style = MaterialTheme.typography.titleMedium)
        Text("多个不同金额需要明确的实付标签。商户分差小于 20 时留空。历史账单、转账和出站回执沿用专用规则。",
            style = MaterialTheme.typography.bodySmall)
        var expanded by remember { mutableStateOf(false) }
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                Text("${rule.label}  ·  ${weights.getValue(rule)} 分   ▾")
            }
            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                ScoreRule.entries.forEach { option ->
                    DropdownMenuItem(text = { Text("${option.label}  ·  ${weights.getValue(option)} 分") },
                        onClick = { rule = option; expanded = false })
                }
            }
        }
        Slider(weights.getValue(rule).toFloat(), onValueChange = {
            weights = weights + (rule to it.roundToInt())
        }, valueRange = 0f..100f, steps = 99)
        Text("默认 ${rule.points} 分  ·  已保存 ${saved.getValue(rule)} 分")
        OutlinedButton(onClick = { testing = true }, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
            Text("批量回归测试")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = weights != saved || words != savedWords, onClick = {
                PaymentDiagnostics.saveWeights(context, weights, words)
                savedWords = words
                saved = weights
                message = "已保存，下一次识别生效。"
            }) { Text("保存评分") }
            OutlinedButton(onClick = {
                weights = ScoreRule.entries.associateWith { it.points }
                words = MerchantWords()
                message = "已载入默认分值和关键词，保存后生效。"
            }) { Text("恢复默认") }
        }
    }
}
