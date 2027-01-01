package com.friday.wimm.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.friday.wimm.service.RecognitionRegression
import com.friday.wimm.service.RecognitionRegression.Fields
import com.friday.wimm.service.RecognitionRegression.Result
import com.friday.wimm.service.RecognitionSamples
import com.friday.wimm.service.MerchantWords
import com.friday.wimm.service.PaymentDiagnostics
import com.friday.wimm.service.ScoreWeights
import kotlinx.coroutines.*
import java.util.Locale

@Composable
internal fun RegressionScreen(context: Context, saved: ScoreWeights, trial: ScoreWeights,
    savedWords: MerchantWords = PaymentDiagnostics.merchantWords(context), trialWords: MerchantWords = savedWords,
    onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var task by remember { mutableStateOf<Job?>(null) }
    var total by remember { mutableIntStateOf(0) }
    var progress by remember { mutableIntStateOf(0) }
    var skipped by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<Result>()) }
    val comparing = saved != trial || savedWords != trialWords
    fun start() {
        results = emptyList()
        total = 0
        progress = 0
        skipped = 0
        message = ""
        task = scope.launch {
            try {
                val samples = withContext(Dispatchers.IO) { RecognitionSamples.list(context) }
                total = samples.count { it.expected != null }
                skipped = samples.size - total
                if (total == 0) {
                    message = "没有已标注样本。请在「截图样本与导出」点开截图，核对后保存标注。"
                } else {
                    results = RecognitionRegression.run(samples, saved, trial, savedWords, trialWords) { progress = it }
                }
            } catch (e: CancellationException) {
                message = "已取消，本次未生成报告。"
                throw e
            } catch (_: Exception) {
                message = "读取样本失败，请返回样本库检查后重试。"
            } finally {
                task = null
            }
        }
    }
    LaunchedEffect(Unit) { start() }
    SettingsDetail("批量回归测试", onBack) {
        Text(if (comparing) "已保存评分 → 试调评分" else "采集时的识别结果 → 当前评分",
            style = MaterialTheme.typography.titleMedium)
        if (savedWords != trialWords) Text("商户关键词已调整，使用两组关键词分别计算。")
        if (saved != trial) Text(trial.filter { (rule, value) -> saved[rule] != value }.entries.joinToString("  ") {
            "${it.key.label} ${saved[it.key]} → ${it.value}"
        })
        Text("逐张重读本机截图，与人工标注比较。每张图计一次，不写账、不保存评分，也不新增样本。", style = MaterialTheme.typography.bodySmall)
        if (task != null) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(if (total == 0) "正在读取样本…" else "已测试 $progress / $total 张")
            OutlinedButton(onClick = { task?.cancel() }) { Text("取消测试") }
        } else {
            if (message.isNotEmpty()) Text(message)
            Text("已标注 $total 张 · 跳过未标注 $skipped 张")
            if (results.isNotEmpty()) Report(results)
            OutlinedButton(onClick = { start() }) { Text("重新测试") }
        }
    }
}

private fun Fields?.display(): String {
    if (this == null) return "未识别"
    val direction = when (type) {
        "expense" -> "支出"
        "income" -> "收入"
        else -> "方向未知"
    }
    val price = if (amount > 0) String.format(Locale.ROOT, "%.2f 元", amount) else "金额未知"
    return "$direction · $price · ${merchant.ifBlank { "商户未知" }}"
}

@Composable
private fun Report(results: List<Result>) {
    val before = remember(results) { RecognitionRegression.totals(results, true) }
    val after = remember(results) { RecognitionRegression.totals(results, false) }
    var all by remember(results) { mutableStateOf(false) }
    val errors = results.size - after.count
    if (errors > 0) Text("无法测试 $errors 张，已从两组准确率中排除。", color = MaterialTheme.colorScheme.error)
    if (after.count > 0) {
        fun rate(n: Int) = String.format(Locale.ROOT, "%.1f%%", 100.0 * n / after.count)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("整笔正确  ${before.correct} → ${after.correct} / ${after.count}", style = MaterialTheme.typography.titleMedium)
                Text("整笔准确率  ${rate(before.correct)} → ${rate(after.correct)}")
                Text("金额准确率  ${rate(before.amount)} → ${rate(after.amount)}")
                Text("商户准确率  ${rate(before.merchant)} → ${rate(after.merchant)}")
                Text("方向准确率  ${rate(before.direction)} → ${rate(after.direction)}")
                Text("未识别  ${before.missed} → ${after.missed} 张")
                Text("已改对 ${results.count { it.improved }} 张 · 新增错误 ${results.count { it.regressed }} 张")
            }
        }
        Text("金额、商户和方向全部匹配才算整笔正确。未识别计为错误。", style = MaterialTheme.typography.bodySmall)
    }
    TextButton(onClick = { all = !all }) { Text(if (all) "只看错误和改对的样本" else "查看全部样本") }
    val ordered = remember(results) { results.sortedBy { when {
        it.regressed -> 0
        it.error -> 1
        it.after != it.expected -> 2
        it.improved -> 3
        else -> 4
    } } }
    for (item in ordered) {
        if (!all && !item.error && item.before == item.expected && item.after == item.expected) continue
        val data = item.sample.record
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("${item.status} · ${data.optString("mode")}", style = MaterialTheme.typography.titleMedium,
                    color = if (item.regressed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                Text(data.optString("time").take(19).replace('T', ' ') + " · 事件 " + data.optString("trace"),
                    style = MaterialTheme.typography.bodySmall)
                Text("标注  ${item.expected.display()}")
                if (!item.error) {
                    Text("之前  ${item.before.display()}")
                    Text("本次  ${item.after.display()}")
                }
                if (item.reason.isNotBlank()) Text(item.reason, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
