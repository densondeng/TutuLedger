package com.friday.wimm.ui.file_analysis

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.friday.wimm.ui.theme.ThemeTopBar
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.friday.wimm.MyApplication
import com.friday.wimm.data.database.ImportRecord
import com.friday.wimm.data.model.Transaction
import com.friday.wimm.ui.navigation.LoadingView
import com.friday.wimm.ui.navigation.PageData
import com.friday.wimm.ui.navigation.RefreshStatus
import com.friday.wimm.data.model.toCents
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileAnalysisScreen(
    importRecord: ImportRecord,
    onBack: () -> Unit,
    onDelete: () -> Unit
) {
    val application = LocalContext.current.applicationContext as MyApplication
    val version by application.databaseHelper.changes.collectAsState()
    val page = remember { PageData<Long, FileSummary>() }
    val result = page.load(importRecord.id, version) {
        FileSummary(application.databaseHelper.getTransactionsByFileId(importRecord.id))
    }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showAllExpense by remember { mutableStateOf(false) }
    var showAllIncome by remember { mutableStateOf(false) }
    var showChartAnalysis by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf(0) } // 0=金额降序, 1=金额升序, 2=时间降序, 3=时间升序
    BackHandler(onBack = onBack)
    val data = result.data
    if (showChartAnalysis && data != null) {
        ChartAnalysisScreen(merchants = data.expenses, onBack = { showChartAnalysis = false })
        return
    }

    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            ThemeTopBar(
                title = { Text("文件分析") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (data != null) RefreshStatus(result, page::retry)
                    IconButton(onClick = { showDeleteDialog = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.error)
                    }
                }
            )
        }
    ) { padding ->
        if (data == null) {
            LoadingView("正在分析账单", Modifier.fillMaxSize().padding(padding), if (result.failed) page::retry else null)
        } else {
            val totalExpense = data.totalExpense
            val totalIncome = data.totalIncome
            val expenseCount = data.expenseCount
            val incomeCount = data.incomeCount
            val averages = data.averages
            val expenseList = when (sortMode) {
                1 -> data.ascending
                2 -> data.recent
                else -> data.expenses
            }
            val incomeList = data.income
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 文件信息
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(importRecord.fileName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
                            Text("导入时间：${dateFormat.format(Date(importRecord.importTime))}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("记录数：${importRecord.count} 条", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                // 统计概览
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("统计概览", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 12.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text("支出", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("¥${String.format("%.2f", totalExpense)}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                                    Text("${expenseCount}笔", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("收入", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("¥${String.format("%.2f", totalIncome)}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    Text("${incomeCount}笔", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("净收入：¥${String.format("%.2f", totalIncome - totalExpense)}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = if (totalIncome - totalExpense >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                        }
                    }
                }

                // 均值
                item {
                    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("支出均值", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("日均", style = MaterialTheme.typography.bodySmall); Text("¥${String.format("%.2f", averages.first)}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error) }
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("月均", style = MaterialTheme.typography.bodySmall); Text("¥${String.format("%.2f", averages.second)}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error) }
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("年均", style = MaterialTheme.typography.bodySmall); Text("¥${String.format("%.2f", averages.third)}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }

                // 图表分析按钮
                item {
                    Button(onClick = { showChartAnalysis = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("📊 图表分析", fontSize = 16.sp)
                    }
                }

                // 排序选项
                item {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("支出排行", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Row {
                            FilterChip(selected = sortMode == 0, onClick = { sortMode = 0 }, label = { Text("金额↓", fontSize = 12.sp) }, modifier = Modifier.padding(end = 4.dp))
                            FilterChip(selected = sortMode == 1, onClick = { sortMode = 1 }, label = { Text("金额↑", fontSize = 12.sp) }, modifier = Modifier.padding(end = 4.dp))
                            FilterChip(selected = sortMode == 2, onClick = { sortMode = 2 }, label = { Text("时间↓", fontSize = 12.sp) })
                        }
                    }
                }

                // 支出排行
                val displayExpense = if (showAllExpense) expenseList else expenseList.take(10)
                items(displayExpense) { summary ->
                    MerchantRankItem(summary = summary, isExpense = true, dateFormat = dateFormat)
                }
                if (expenseList.size > 10) {
                    item {
                        TextButton(onClick = { showAllExpense = !showAllExpense }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (showAllExpense) "收起" else "显示全部（共${expenseList.size}项）")
                        }
                    }
                }

                // 收入排行
                if (incomeList.isNotEmpty()) {
                    item {
                        Text("收入排行", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                    }
                    val displayIncome = if (showAllIncome) incomeList else incomeList.take(10)
                    items(displayIncome) { summary ->
                        MerchantRankItem(summary = summary, isExpense = false, dateFormat = dateFormat)
                    }
                    if (incomeList.size > 10) {
                        item {
                            TextButton(onClick = { showAllIncome = !showAllIncome }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (showAllIncome) "收起" else "显示全部（共${incomeList.size}项）")
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }

    // 删除确认对话框
    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("确认删除") },
            text = { Text("将删除此文件的所有分析数据（${importRecord.count} 条记录），此操作不可恢复。确定要删除吗？") },
            confirmButton = {
                TextButton(onClick = { showDeleteDialog = false; onDelete() }) {
                    Text("确认删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text("取消") }
            }
        )
    }
}

// 仅在导入记录变化时汇总一次。列表排序和三种图表都复用同一份商户数据。
internal class FileSummary(rows: List<Transaction>) {
    private class Totals {
        var expense = 0L
        var income = 0L
        var expenseCount = 0
        var incomeCount = 0
        var last = Long.MIN_VALUE
    }

    val totalExpense: Double
    val totalIncome: Double
    val expenseCount: Int
    val incomeCount: Int
    val averages: Triple<Double, Double, Double>
    val expenses: List<MerchantData>
    val income: List<MerchantData>
    val ascending: List<MerchantData>
    val recent: List<MerchantData>

    init {
        val groups = linkedMapOf<String, Totals>()
        var first = Long.MAX_VALUE
        var last = Long.MIN_VALUE
        for (row in rows) {
            first = minOf(first, row.timestamp)
            last = maxOf(last, row.timestamp)
            val group = groups.getOrPut(row.merchant) { Totals() }
            group.last = maxOf(group.last, row.timestamp)
            when (row.type) {
                "expense" -> {
                    group.expense += row.amount.toCents()
                    group.expenseCount++
                }
                "income" -> {
                    group.income += row.amount.toCents()
                    group.incomeCount++
                }
            }
        }
        totalExpense = groups.values.sumOf { it.expense } / 100.0
        totalIncome = groups.values.sumOf { it.income } / 100.0
        expenseCount = groups.values.sumOf { it.expenseCount }
        incomeCount = groups.values.sumOf { it.incomeCount }
        val days = if (rows.isEmpty()) 1L else ((last - first) / 86400000L).coerceAtLeast(1)
        averages = Triple(totalExpense / days, totalExpense / (days / 30.0).coerceAtLeast(1.0),
            totalExpense / (days / 365.0).coerceAtLeast(1.0))
        val merchants = groups.map { (name, g) ->
            MerchantData(name, g.expense / 100.0, g.income / 100.0, g.expenseCount, g.incomeCount, g.last)
        }
        val spending = merchants.filter { it.expenseTotal > 0 }
        expenses = spending.sortedByDescending { it.expenseTotal }
        ascending = spending.sortedBy { it.expenseTotal }
        recent = spending.sortedByDescending { it.lastTimestamp }
        income = merchants.filter { it.incomeTotal > 0 }.sortedByDescending { it.incomeTotal }
    }
}

@Composable
private fun MerchantRankItem(summary: MerchantData, isExpense: Boolean, dateFormat: SimpleDateFormat) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(summary.merchant, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                if (summary.lastTimestamp > 0) {
                    Text(dateFormat.format(Date(summary.lastTimestamp)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("${if (isExpense) summary.expenseCount else summary.incomeCount}笔", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                "¥${String.format("%.2f", if (isExpense) summary.expenseTotal else summary.incomeTotal)}",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = if (isExpense) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
        }
    }
}
