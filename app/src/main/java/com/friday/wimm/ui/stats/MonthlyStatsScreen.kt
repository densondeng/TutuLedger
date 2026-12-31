package com.friday.wimm.ui.stats

import com.friday.wimm.ui.theme.ThemeMark
import com.friday.wimm.ui.theme.ThemeAmount
import com.friday.wimm.ui.theme.ThemeHighlight
import com.friday.wimm.ui.transaction.CategoryTag
import android.app.DatePickerDialog
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.friday.wimm.ui.navigation.LedgerCache
import com.friday.wimm.ui.navigation.LoadingView
import com.friday.wimm.ui.navigation.RefreshStatus
import com.friday.wimm.service.PaymentDiagnostics
import com.friday.wimm.MyApplication
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

private fun money(cents: Number) = String.format(Locale.CHINA, "¥%,.2f", cents.toDouble() / 100)

internal data class ReportSelection(val month: YearMonth?, val range: ReportPeriod?, val source: BillSource)
internal class ReportSnapshot(val annual: AnnualReport?, val range: RangeReport?, val report: MonthlyReport)

@Composable
internal fun MonthlyStatsScreen(cache: LedgerCache, version: Long, active: Boolean, onCategories: () -> Unit) {
    val app = LocalContext.current.applicationContext as MyApplication
    val today = cache.today
    var selection by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    var source by rememberSaveable { mutableStateOf(BillSource.ALL) }
    var group by rememberSaveable { mutableIntStateOf(0) }
    val current = YearMonth.from(today)
    val month = YearMonth.parse(selection).coerceAtMost(current)
    var dates by rememberSaveable { mutableStateOf<Pair<LocalDate, LocalDate>?>(null) }
    var showMonths by remember { mutableStateOf(false) }
    var showDates by remember { mutableStateOf(false) }
    val period = dates?.let { (start, end) ->
        ReportPeriod(start.coerceAtMost(today), end.coerceAtMost(today))
    }
    fun selectMonth(value: YearMonth) {
        selection = value.toString()
        dates = null
    }
    if (showMonths) {
        MonthPicker(period?.let { YearMonth.from(it.start) } ?: month, current,
            onDismiss = { showMonths = false },
            onYear = { year ->
                dates = LocalDate.of(year, 1, 1) to minOf(today, LocalDate.of(year, 12, 31))
                showMonths = false
            },
            onMonth = { selectMonth(it); showMonths = false })
    }
    if (showDates) {
        DateRangeDialog(period ?: ReportPeriod(month.atDay(1), minOf(today, month.atEndOfMonth())), today,
            onDismiss = { showDates = false }, onApply = { start, end ->
                dates = start to end
                showDates = false
            })
    }
    val query = ReportSelection(month.takeIf { period == null }, period, source)
    val result = cache.stats.load(query, version, active) { previous ->
        val started = android.os.SystemClock.elapsedRealtime()
        val snapshot = if (period == null) {
            val annual = previous?.annual?.takeIf { it.year == month.year }
                ?: loadAnnualReport(app.databaseHelper, month.year, today, cache.zone)
            ReportSnapshot(annual, previous?.range, annual.report(month, query.source))
        } else {
            val range = previous?.range?.takeIf { it.period == period }
                ?: loadRangeReport(app.databaseHelper, period, cache.zone)
            ReportSnapshot(previous?.annual, range, range.report(query.source))
        }
        PaymentDiagnostics.performance(app, if (period == null) "月报" else "区间统计", started)
        snapshot
    }
    val hasLegacyBills = if (period == null) result.data?.annual?.hasLegacyBills == true
        else result.data?.range?.hasLegacyBills == true

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ThemeMark()
                Text("消费统计", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { selectMonth(current) }, enabled = period != null || month != current) { Text("本月") }
                if (active && result.data != null && (result.loading || result.failed)) {
                    RefreshStatus(result, cache.stats::retry)
                } else {
                    IconButton(onClick = cache.stats::retry, enabled = !result.loading) { Icon(Icons.Default.Refresh, "刷新账单") }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (period == null) {
                    IconButton(onClick = { selectMonth(month.minusMonths(1)) }, enabled = month > YearMonth.of(1900, 1)) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上个月")
                    }
                    TextButton(onClick = { showMonths = true }, modifier = Modifier.weight(1f)) {
                        Text("${month.year} 年 ${month.monthValue} 月")
                        Icon(Icons.Default.ArrowDropDown, "选择年月")
                    }
                    IconButton(onClick = { selectMonth(month.plusMonths(1)) }, enabled = month < current) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "下个月")
                    }
                } else {
                    TextButton(onClick = { showMonths = true }) { Text("选择年月") }
                    Spacer(Modifier.weight(1f))
                }
                OutlinedButton(onClick = { showDates = true }) { Text("自定义") }
            }
            if (period != null) {
                Text("${period.start} 至 ${period.end} · ${period.dayCount} 天", fontWeight = FontWeight.Bold)
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BillSource.entries.forEach {
                    if (it != BillSource.NOTIFICATION || hasLegacyBills || source == it) {
                        FilterChip(source == it, { source = it }, { Text(it.title) })
                    }
                }
            }
        }
        val data = result.data?.report
        if (data == null) {
            item {
                if (active) LoadingView("正在加载消费统计", Modifier.fillMaxWidth().padding(top = 64.dp),
                    if (result.failed) cache.stats::retry else null)
            }
            return@LazyColumn
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                ThemeHighlight {
                    Text("支出 · ${data.expenseCount} 笔", style = MaterialTheme.typography.labelLarge)
                    ThemeAmount(money(data.expense), MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold))
                    if (period == null) {
                        val comparison = if (month == current) "上月同期" else "上月"
                        val change = data.changePercent?.let { String.format(Locale.CHINA, "  %+.1f%%", it) }.orEmpty()
                        Text("$comparison ${money(data.previousExpense)}$change", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider(Modifier.padding(bottom = 6.dp))
                    Row {
                        Metric("收入 · ${data.incomeCount} 笔", data.income)
                        Metric("结余", data.balance)
                    }
                    Row {
                        Metric("日均支出", data.dailyAverage)
                        Metric("平均每笔", data.averagePurchase)
                    }
                }
            }
        }
        if (period == null) item {
            OutlinedCard {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("每月支出", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        IconButton(onClick = { selectMonth(month.minusYears(1)) }, enabled = month.year > 1900) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上一年")
                        }
                        Text("${month.year} 年")
                        IconButton(onClick = { selectMonth(minOf(current, month.plusYears(1))) },
                            enabled = month.year < today.year) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "下一年")
                        }
                    }
                    TrendLine(data.months, month.monthValue - 1, "月") {
                        selectMonth(month.withMonth(it + 1))
                    }
                    Text("点击曲线切换月份 · 月均 ${money(data.months.average())}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (data.expenseCount == 0) {
            item {
                Text("所选时间暂无支出，可切换日期或账单来源查看。")
                TextButton(onClick = onCategories) { Text("管理分类") }
            }
            return@LazyColumn
        }
        item {
            OutlinedCard {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    var day by remember(data) { mutableIntStateOf(data.days.indexOf(data.days.max())) }
                    val title = when (period?.unit) {
                        null -> "${month.monthValue} 月每日支出"
                        ChronoUnit.MONTHS -> "每月支出"
                        ChronoUnit.YEARS -> "每年支出"
                        else -> "每日支出"
                    }
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    val label = period?.label(day) ?: "${day + 1} 日"
                    Text("$label  ${money(data.days[day])}", color = MaterialTheme.colorScheme.primary)
                    TrendLine(data.days, day, "日", period) { day = it }
                    Text("最大单笔  ${data.largest?.name}  ${money(data.largest?.cents ?: 0L)}",
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        val groups = when (group) {
            0 -> data.categories
            1 -> data.merchants
            else -> data.channels
        }
        item {
            TabRow(selectedTabIndex = group) {
                listOf("分类占比", "商户排行", "支付渠道").forEachIndexed { index, title ->
                    Tab(selected = group == index, onClick = { group = index }, text = { Text(title) })
                }
            }
            if (group == 0) {
                TextButton(onClick = onCategories) { Text("管理分类") }
            }
        }
        itemsIndexed(groups) { index, entry ->
            val share = entry.cents.toFloat() / data.expense
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${index + 1}", Modifier.padding(end = 10.dp))
                Box(Modifier.weight(1f).padding(end = 8.dp)) {
                    if (group == 0) CategoryTag(entry.name)
                    else Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(money(entry.cents), fontWeight = FontWeight.SemiBold)
            }
            LinearProgressIndicator(progress = { share }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
            Text("${entry.count} 笔 · ${String.format(Locale.CHINA, "%.1f%%", share * 100)}",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun RowScope.Metric(label: String, value: Number) {
    Column(Modifier.weight(1f)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Text(money(value), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun TrendLine(values: List<Long>, selected: Int, unit: String, period: ReportPeriod? = null, onSelect: (Int) -> Unit) {
    val ink = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val max = values.max().coerceAtLeast(1L)
    val last = values.lastIndex
    val select by rememberUpdatedState(onSelect)
    fun label(index: Int) = period?.label(index) ?: "${index + 1}$unit"
    val description = remember(values, unit, period) {
        values.mapIndexed { i, v -> "${label(i)} ${money(v)}" }.joinToString()
    }
    Canvas(Modifier.fillMaxWidth().height(128.dp).padding(horizontal = 8.dp, vertical = 10.dp)
        .semantics { contentDescription = description }
        .pointerInput(last) {
            detectTapGestures { select((it.x / size.width * last).roundToInt().coerceIn(0, last)) }
        }) {
        val points = values.mapIndexed { i, v ->
            Offset(if (last == 0) size.width / 2 else size.width * i / last, size.height * (1f - v.toFloat() / max))
        }
        for (i in 0..2) {
            val y = size.height * i / 2
            drawLine(grid, Offset(0f, y), Offset(size.width, y))
        }
        val line = Path().apply {
            moveTo(points.first().x, points.first().y)
            points.drop(1).forEach { lineTo(it.x, it.y) }
        }
        drawPath(line, ink, style = Stroke(width = 2.dp.toPx()))
        line.lineTo(points.last().x, size.height)
        line.lineTo(points.first().x, size.height)
        line.close()
        drawPath(line, Brush.verticalGradient(listOf(ink.copy(alpha = .22f), ink.copy(alpha = 0f))))
        points.forEachIndexed { index, point ->
            drawCircle(ink, if (index == selected) 5.dp.toPx() else 2.dp.toPx(), point)
        }
        drawCircle(ink.copy(alpha = .17f), 10.dp.toPx(), points[selected])
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (last == 0) Arrangement.Center else Arrangement.SpaceBetween) {
        val steps = last.coerceAtMost(if (period == null) 5 else 3)
        for (i in 0..steps) {
            val index = (last.toFloat() * i / steps.coerceAtLeast(1)).roundToInt()
            Text(label(index), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun MonthPicker(initial: YearMonth, current: YearMonth, onDismiss: () -> Unit,
    onYear: (Int) -> Unit, onMonth: (YearMonth) -> Unit) {
    var year by rememberSaveable { mutableIntStateOf(initial.year) }
    var expanded by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("选择年月") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Box {
                    OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("$year 年")
                        Icon(Icons.Default.ArrowDropDown, "选择年份")
                    }
                    DropdownMenu(expanded, { expanded = false }, modifier = Modifier.heightIn(max = 260.dp)) {
                        for (value in current.year downTo 1900) {
                            DropdownMenuItem(text = { Text("$value 年") }, onClick = {
                                year = value
                                expanded = false
                            })
                        }
                    }
                }
                for (row in 0..3) {
                    Row {
                        for (column in 1..3) {
                            val value = YearMonth.of(year, row * 3 + column)
                            TextButton(onClick = { onMonth(value) }, enabled = value <= current, modifier = Modifier.weight(1f)) {
                                Text("${value.monthValue} 月")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onYear(year) }) { Text(if (year == current.year) "今年至今" else "查看全年") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable
private fun DateRangeDialog(initial: ReportPeriod, today: LocalDate, onDismiss: () -> Unit,
    onApply: (LocalDate, LocalDate) -> Unit) {
    val context = LocalContext.current
    var start by rememberSaveable { mutableStateOf(initial.start) }
    var end by rememberSaveable { mutableStateOf(initial.end) }
    fun pick(date: LocalDate, update: (LocalDate) -> Unit) {
        DatePickerDialog(context, { _, year, month, day -> update(LocalDate.of(year, month + 1, day)) },
            date.year, date.monthValue - 1, date.dayOfMonth).apply {
            datePicker.maxDate = System.currentTimeMillis()
        }.show()
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("自定义日期") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedButton(onClick = { pick(start) { start = it } }, modifier = Modifier.fillMaxWidth()) {
                    Text("开始日期  $start")
                }
                OutlinedButton(onClick = { pick(end) { end = it } }, modifier = Modifier.fillMaxWidth()) {
                    Text("结束日期  $end")
                }
                if (start > end) Text("开始日期不能晚于结束日期", color = MaterialTheme.colorScheme.error)
                else Text("包含开始和结束当天", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(enabled = start <= end && end <= today, onClick = { onApply(start, end) }) { Text("应用") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
