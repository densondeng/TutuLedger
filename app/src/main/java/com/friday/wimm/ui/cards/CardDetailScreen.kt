package com.friday.wimm.ui.cards

import com.friday.wimm.ui.transaction.CategoryTag
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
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
import com.friday.wimm.data.model.Card
import com.friday.wimm.data.model.CardCategory
import com.friday.wimm.ui.navigation.LedgerCache
import com.friday.wimm.ui.navigation.LoadingView
import com.friday.wimm.ui.navigation.RefreshStatus
import com.friday.wimm.service.PaymentDiagnostics
import com.friday.wimm.data.repository.CardStatistics
import com.friday.wimm.data.repository.CategoryStatistics
import com.friday.wimm.data.repository.MerchantSummary
import java.text.SimpleDateFormat
import java.util.*

internal class CardDetailData(val stats: CardStatistics) {
    val expenses = stats.merchantSummaries.filter { it.expenseCount > 0 }
    val income = stats.merchantSummaries.filter { it.incomeCount > 0 }.sortedByDescending { it.incomeTotal }
    val ascending = expenses.sortedBy { it.expenseTotal }
    val recent = expenses.sortedByDescending { it.lastTimestamp }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CardDetailScreen(
    card: Card,
    cache: LedgerCache,
    version: Long,
    onBack: () -> Unit,
    onManageCategories: () -> Unit
) {
    val application = LocalContext.current.applicationContext as MyApplication
    val result = cache.detail.load(card, version) {
        val started = android.os.SystemClock.elapsedRealtime()
        val data = CardDetailData(application.cardRepository.getCardStatistics(card))
        PaymentDiagnostics.performance(application, "卡片详情", started)
        data
    }
    var showAllExpense by remember { mutableStateOf(false) }
    var showAllIncome by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf(0) }

    BackHandler(onBack = onBack)

    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            ThemeTopBar(
                title = { Text(card.name) },
                actions = { if (result.data != null) RefreshStatus(result, cache.detail::retry) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { padding ->
        val data = result.data
        if (data == null) {
            LoadingView("正在加载卡片详情", Modifier.fillMaxSize().padding(padding),
                if (result.failed) cache.detail::retry else null)
        } else {
            val stats = data.stats
            val expenseList = when (sortMode) {
                1 -> data.ascending
                2 -> data.recent
                else -> data.expenses
            }
            val incomeList = data.income
            key(card.id) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 卡片信息
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(card.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
                                Text(
                                    text = when {
                                        card.isGlobal -> "全部日期"
                                        card.endTime > 0 -> "${dateFormat.format(Date(card.startTime))} 至 ${dateFormat.format(Date(card.endTime))}"
                                        else -> "${dateFormat.format(Date(card.startTime))} 至今"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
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
                                        Text("¥${String.format("%.2f", stats.totalExpense)}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                                        Text("${stats.expenseCount}笔", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text("收入", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text("¥${String.format("%.2f", stats.totalIncome)}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                        Text("${stats.incomeCount}笔", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text("净收入：¥${String.format("%.2f", stats.totalIncome - stats.totalExpense)}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = if (stats.totalIncome - stats.totalExpense >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                            }
                        }
                    }

                    // 均值
                    item {
                        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text("支出均值", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("日均", style = MaterialTheme.typography.bodySmall); Text("¥${String.format("%.2f", stats.dailyAverage)}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error) }
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("月均", style = MaterialTheme.typography.bodySmall); Text("¥${String.format("%.2f", stats.monthlyAverage)}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error) }
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("年均", style = MaterialTheme.typography.bodySmall); Text("¥${String.format("%.2f", stats.yearlyAverage)}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }

                    if (stats.categoryStatistics.isNotEmpty()) {
                        item { Text("分类统计", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                        items(stats.categoryStatistics) { CategoryStatItem(it) }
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
    }
}

@Composable
private fun CategoryStatItem(categoryStat: CategoryStatistics) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CategoryTag(categoryStat.category.name, Modifier.weight(1f, fill = false), compact = true)
                if (categoryStat.transactionCount > 1) {
                    Text("${categoryStat.transactionCount} 笔", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                if (categoryStat.expenseTotal > 0) {
                    Text("支出 ¥${String.format("%.2f", categoryStat.expenseTotal)}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                }
                if (categoryStat.incomeTotal > 0) {
                    Text("收入 ¥${String.format("%.2f", categoryStat.incomeTotal)}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun MerchantRankItem(summary: MerchantSummary, isExpense: Boolean, dateFormat: SimpleDateFormat) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(summary.merchant, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                val count = if (isExpense) summary.expenseCount else summary.incomeCount
                val details = buildList {
                    if (count > 1) add("$count 笔")
                    if (summary.lastTimestamp > 0) add(dateFormat.format(Date(summary.lastTimestamp)))
                }
                if (details.isNotEmpty()) {
                    Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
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
