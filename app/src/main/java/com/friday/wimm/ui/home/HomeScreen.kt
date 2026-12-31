package com.friday.wimm.ui.home

import com.friday.wimm.R
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import com.friday.wimm.ui.transaction.TransactionEditor
import com.friday.wimm.ui.transaction.ManualEntryDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.text.style.TextOverflow
import com.friday.wimm.ui.transaction.CategoryTag
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.friday.wimm.MyApplication
import com.friday.wimm.ui.navigation.LedgerCache
import com.friday.wimm.ui.navigation.LoadingView
import com.friday.wimm.ui.navigation.RefreshStatus
import com.friday.wimm.service.PaymentDiagnostics
import kotlinx.coroutines.withContext
import com.friday.wimm.ui.theme.HomeFeed
import com.friday.wimm.ui.theme.illustration
import com.friday.wimm.ui.theme.RecordButton
import com.friday.wimm.ui.theme.LocalHomeStyle
import com.friday.wimm.ui.theme.LedgerBanner
import com.friday.wimm.ui.theme.LocalAppearance
import com.friday.wimm.ui.theme.Skin
import com.friday.wimm.data.model.Card
import com.friday.wimm.data.model.Transaction
import com.friday.wimm.data.model.booked
import com.friday.wimm.data.repository.CardAmounts
import com.friday.wimm.data.repository.MerchantSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeScreen(cards: List<Card>, globalCard: Card, cache: LedgerCache, version: Long, active: Boolean, onCards: () -> Unit, onStats: () -> Unit) {
    val skin = LocalAppearance.current.skin
    val art = if (LocalAppearance.current.useCustomTheme) null else skin.illustration
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current
    val application = context.applicationContext as MyApplication
    val cardRepository = application.cardRepository
    val prefs = remember { context.getSharedPreferences("wimm_prefs", android.content.Context.MODE_PRIVATE) }
    var selectedCard by remember(version, cache, cards, globalCard) {
        val savedId = prefs.getLong("selected_card_id", -1L)
        mutableStateOf(cards.firstOrNull { it.id == savedId } ?: cards.firstOrNull { it.isGlobal } ?: cards.firstOrNull() ?: globalCard)
    }
    fun selectCard(card: Card) {
        selectedCard = card
        prefs.edit().putLong("selected_card_id", card.id).apply()
    }
    val cardToLoad = selectedCard
    val cardListState = rememberLazyListState(cards.indexOf(cardToLoad).coerceAtLeast(0))
    val query = cardToLoad to cards
    val switchingCard = cache.home.cachedKey != null && cache.home.cachedKey != query
    val result = cache.home.load(query, version, active || switchingCard) { previous ->
        val started = android.os.SystemClock.elapsedRealtime()
        val data = cardRepository.home(cardToLoad, cache.today, cache.zone, cards, previous)
        PaymentDiagnostics.performance(application, "首页汇总", started)
        data
    }
    val snapshot = result.data
    val statistics = snapshot?.stats
    val pendingTransactions = snapshot?.pending.orEmpty()
    var adding by rememberSaveable { mutableStateOf(false) }
    var showCardSelector by remember { mutableStateOf(false) }
    var editingTransaction by remember { mutableStateOf<Transaction?>(null) }
    var sortBy by rememberSaveable { mutableStateOf("amount_desc") } // amount_desc, amount_asc, time_desc
    var rankingLimit by rememberSaveable(selectedCard.id, filter, sortBy) { mutableIntStateOf(30) }
    // 编辑收款方名称
    var editingMerchant by remember { mutableStateOf<String?>(null) }
    var editMerchantText by remember { mutableStateOf("") }
    var batchRows by remember { mutableStateOf<List<Transaction>>(emptyList()) }
    val batchScope = rememberCoroutineScope()
    val selectedType = if (skin != Skin.TICKET || filter == 0) null else if (filter == 1) "expense" else "income"
    // 删除确认
    var deletingMerchant by remember { mutableStateOf<String?>(null) }
    // 查看收款方详情
    var viewingMerchant by remember { mutableStateOf<Pair<String, List<Transaction>>?>(null) }
    var lookup by remember(selectedCard, active, version) { mutableStateOf<Pair<String, String>?>(null) }
    lookup?.let { (name, action) ->
        val type = selectedType
        var waiting by remember(name, action) { mutableStateOf(false) }
        LaunchedEffect(name, action) {
            kotlinx.coroutines.delay(150)
            waiting = true
        }
        LaunchedEffect(name, action, type) {
            try {
                val rows = withContext(Dispatchers.IO) {
                    application.transactionRepository.getTransactionsByMerchant(name).filter {
                        (cardToLoad.isGlobal || (it.timestamp >= cardToLoad.startTime &&
                            (cardToLoad.endTime == 0L || it.timestamp <= cardToLoad.endTime))) &&
                            (type == null || it.type == type) && it.booked(cache.today, cache.zone)
                    }
                }
                if (rows.isNotEmpty()) {
                    batchRows = rows
                    when (action) {
                        "rename" -> { editingMerchant = name; editMerchantText = name }
                        "delete" -> deletingMerchant = name
                        else -> if (rows.size == 1) editingTransaction = rows.single() else viewingMerchant = name to rows
                    }
                } else android.widget.Toast.makeText(context, "交易已变更，请刷新后重试", android.widget.Toast.LENGTH_SHORT).show()
            } catch (_: android.database.SQLException) {
                android.widget.Toast.makeText(context, "交易读取失败，请重试", android.widget.Toast.LENGTH_SHORT).show()
            }
            lookup = null
        }
        if (waiting) {
            AlertDialog(onDismissRequest = { lookup = null },
                text = { LoadingView("正在读取交易", Modifier.fillMaxWidth()) },
                confirmButton = { TextButton(onClick = { lookup = null }) { Text("取消") } })
        }
    }
    val summaries = statistics?.merchantSummaries.orEmpty()
    val sortedSummaries = if (selectedType == null && sortBy == "amount_desc") summaries else {
        val type = selectedType
        val order = sortBy
        val sorted by produceState(emptyList<MerchantSummary>(), snapshot, type, order) {
            value = withContext(Dispatchers.Default) {
                val filtered = when (type) {
                    "expense" -> summaries.filter { it.expenseCount > 0 }
                    "income" -> summaries.filter { it.incomeCount > 0 }
                    else -> summaries
                }
                when (order) {
                    "amount_asc" -> filtered.sortedBy { it.expenseTotal }
                    "time_desc" -> filtered.sortedByDescending { it.lastTimestamp }
                    else -> filtered
                }
            }
        }
        sorted
    }

    if (statistics == null) {
        if (active) LoadingView("正在加载账本", Modifier.fillMaxSize(), if (result.failed) cache.home::retry else null)
    } else {
        val style = LocalHomeStyle.current
        HomeFeed {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (art != null) {
                        Image(painterResource(art.title), null, Modifier.size(34.dp))
                        Spacer(Modifier.width(7.dp))
                    }
                    Text(when (skin) {
                        Skin.PINE, Skin.PUPPIES, Skin.SPONGE -> "我的账本"
                        Skin.ORBIT -> "收支概览"
                        Skin.TICKET -> context.getString(R.string.app_name)
                    }, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    if (active) RefreshStatus(result, cache.home::retry)
                    if (cards.isEmpty()) {
                        TextButton(onClick = onCards) { Text("卡片管理") }
                    } else {
                        TextButton(onClick = onStats) { Text("查看统计 ›") }
                    }
                }
            }
            statistics.let { stats ->
                fun banner() {
                    if (style.showBanner) item {
                        val overview = snapshot.overview
                        LedgerBanner("${cache.today.monthValue} 月支出", overview.months.last() / 100.0,
                            overview.income / 100.0, overview.expenseCount, overview.months)
                    }
                }
                if (!style.statsFirst) banner()
                item {
                    RecordButton(art) { adding = true }
                }
                if (cards.isNotEmpty()) item {
                    Column {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            Row(Modifier.weight(1f, fill = false).clickable { showCardSelector = true }
                                .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(if (style.showStats) "我的卡片" else cardToLoad.name,
                                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Icon(Icons.Default.ArrowDropDown, contentDescription = "选择账单范围")
                            }
                            TextButton(onClick = onCards) { Text("卡片管理") }
                        }
                        if (style.showStats) {
                            LaunchedEffect(cardToLoad.id, cards) {
                                val index = cards.indexOf(cardToLoad)
                                val layout = cardListState.layoutInfo
                                if (layout.visibleItemsInfo.none {
                                        it.index == index && it.offset >= 0 && it.offset + it.size <= layout.viewportEndOffset
                                    }) cardListState.scrollToItem(index)
                            }
                            LazyRow(state = cardListState, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(cards, key = { it.id }) { card ->
                                    val fraction = when (cards.size) {
                                        1 -> 1f
                                        2 -> .485f
                                        else -> .435f
                                    }
                                    HomeCard(card, snapshot.amounts.getValue(card), card == cardToLoad,
                                        Modifier.fillParentMaxWidth(fraction)) { selectCard(card) }
                                }
                            }
                        }
                    }
                }
                if (style.statsFirst) banner()

                // 待录入交易
                if (pendingTransactions.isNotEmpty()) {
                    item {
                            Text("待录入交易", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 8.dp),
                                color = MaterialTheme.colorScheme.error)
                    }
                    items(pendingTransactions) { transaction ->
                            PendingTransactionItem(
                                transaction = transaction,
                                enabled = !result.loading && !result.failed,
                                onEdit = { editingTransaction = transaction },
                                onDelete = {
                                    batchScope.launch(Dispatchers.IO) {
                                        application.transactionRepository.deleteTransaction(transaction.id)
                                    }
                                }
                            )
                    }
                }

                // 最近交易
                if (stats.merchantSummaries.isNotEmpty()) {
                    item {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                    Text("最近交易", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    if (art != null) {
                                        Spacer(Modifier.width(5.dp))
                                        Image(painterResource(art.recent), null, Modifier.size(30.dp))
                                    }
                                }
                                Row {
                                    FilterChip(
                                        selected = sortBy == "amount_desc",
                                        onClick = { sortBy = "amount_desc" },
                                        label = { Text("金额↓", fontSize = 11.sp) }
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    FilterChip(
                                        selected = sortBy == "amount_asc",
                                        onClick = { sortBy = "amount_asc" },
                                        label = { Text("金额↑", fontSize = 11.sp) }
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    FilterChip(
                                        selected = sortBy == "time_desc",
                                        onClick = { sortBy = "time_desc" },
                                        label = { Text("时间↓", fontSize = 11.sp) }
                                    )
                                }
                            }
                    }
                    if (skin == Skin.TICKET) {
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("全部", "支出", "收入").forEachIndexed { i, title ->
                                    FilterChip(filter == i, { filter = i }, { Text(title) })
                                }
                            }
                        }
                    }
                    items(sortedSummaries.take(rankingLimit), key = { it.merchant }) { summary ->
                            RecentTransactionItem(
                                summary = summary,
                                category = summary.category(selectedType),
                                onEdit = { lookup = summary.merchant to "rename" },
                                onDelete = { lookup = summary.merchant to "delete" },
                                onViewDetails = { lookup = summary.merchant to "view" }
                            )
                    }
                    if (sortedSummaries.size > rankingLimit) {
                        item {
                            TextButton(
                                onClick = { rankingLimit += 30 },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("加载更多商户")
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    // 卡片选择对话框
    if (showCardSelector && cards.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showCardSelector = false },
            title = { Text("选择账单范围") },
            text = {
                LazyColumn {
                    items(cards) { card ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectCard(card)
                                    showCardSelector = false
                                }
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(card.name, style = MaterialTheme.typography.bodyLarge)
                                val dates = if (card.isGlobal) "全部日期" else {
                                    val from = java.time.Instant.ofEpochMilli(card.startTime).atZone(cache.zone).toLocalDate()
                                    val end = if (card.endTime == 0L) "至今"
                                        else "至 " + java.time.Instant.ofEpochMilli(card.endTime).atZone(cache.zone).toLocalDate()
                                    "$from $end"
                                }
                                Text(dates, style = MaterialTheme.typography.bodySmall)
                            }
                            if (card.id == selectedCard.id) {
                                Text("✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCardSelector = false }) {
                    Text("取消")
                }
            }
        )
    }

    if (adding) {
        ManualEntryDialog(onDismiss = { adding = false }) { row ->
            adding = false
            val included = selectedCard.isGlobal || (row.timestamp >= selectedCard.startTime &&
                (selectedCard.endTime == 0L || row.timestamp <= selectedCard.endTime))
            val message = if (included) "已记一笔" else "已保存，日期不在当前范围，可切换到全局统计查看"
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    editingTransaction?.let { tx ->
        TransactionEditor(tx, onDismiss = { editingTransaction = null }, onChanged = {
            editingTransaction = null
            viewingMerchant = null
        })
    }

    (editingMerchant ?: deletingMerchant)?.let { merchant ->
        val rename = editingMerchant != null
        val cancel = { editingMerchant = null; deletingMerchant = null }
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
        AlertDialog(onDismissRequest = cancel, title = { Text(if (rename) "批量重命名" else "删除当前范围记录") },
            text = {
                Column {
                    Text("「$merchant」共 " + batchRows.size + " 笔，收支金额合计 ¥%.2f".format(batchRows.sumOf { it.amount }))
                    Text(fmt.format(Date(batchRows.last().timestamp)) + " 至 " + fmt.format(Date(batchRows.first().timestamp)))
                    if (rename) OutlinedTextField(value = editMerchantText, onValueChange = { editMerchantText = it },
                        label = { Text("新商户名称") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = !rename || editMerchantText.isNotBlank(), onClick = {
                    val rows = batchRows
                    val name = if (rename) editMerchantText.trim() else null
                    cancel()
                    batchScope.launch {
                        try {
                            kotlinx.coroutines.withContext(Dispatchers.IO) { application.databaseHelper.changeMerchant(rows, name) }
                        } catch (e: Exception) {
                            android.widget.Toast.makeText(context, "操作失败，请刷新重试", android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text(if (rename) "重命名" else "确认删除") }
            }, dismissButton = { TextButton(onClick = cancel) { Text("取消") } })
    }

    // 收款方交易详情对话框
    viewingMerchant?.takeIf { editingTransaction == null }?.let { (merchant, txs) ->
        AlertDialog(
            onDismissRequest = { viewingMerchant = null },
            title = { Text(merchant) },
            text = {
                Column {
                    Text("共 ${txs.size} 笔", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("点击单笔可查看和修改交易信息", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyColumn(Modifier.heightIn(max = 380.dp)) {
                        items(txs, key = { it.id }) { tx ->
                            val df = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        editingTransaction = tx
                                    }
                                    .padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(df.format(Date(tx.timestamp)), style = MaterialTheme.typography.bodySmall)
                                    Text(if (tx.type == "income") "收入" else "支出", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "¥${String.format("%.2f", tx.amount)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (tx.type == "income") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                    )
                                    Icon(Icons.Default.Edit, contentDescription = "编辑", modifier = Modifier.size(16.dp).padding(start = 4.dp), tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewingMerchant = null }) { Text("关闭") }
            }
        )
    }
}

@Composable
private fun HomeCard(card: Card, amounts: CardAmounts, selected: Boolean, modifier: Modifier, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier.selectable(selected, onClick = onSelect), shape = MaterialTheme.shapes.large,
        color = if (selected) colors.primaryContainer else colors.surface,
        border = if (selected) androidx.compose.foundation.BorderStroke(1.dp, colors.primary) else null) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(card.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("支出 ¥%.2f".format(amounts.expense), style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold)
            Text("收入 ¥%.2f".format(amounts.income), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun RecentTransactionItem(
    summary: MerchantSummary,
    category: String?,
    onEdit: () -> Unit = {},
    onDelete: () -> Unit = {},
    onViewDetails: () -> Unit = {}
) {
    val dateFormat = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    val compact = LocalHomeStyle.current.compact
    val haptic = LocalHapticFeedback.current
    var showSheet by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { onViewDetails() },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    showSheet = true
                }
            ),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = if (compact) 6.dp else 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(summary.merchant, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (category != null) CategoryTag(category, Modifier.weight(1f, fill = false), compact = true)
                    val count = summary.expenseCount + summary.incomeCount
                    val details = buildList {
                        if (count > 1) add("$count 笔")
                        if (!compact && summary.lastTimestamp > 0) add(dateFormat.format(Date(summary.lastTimestamp)))
                    }
                    if (details.isNotEmpty()) {
                        Text(details.joinToString(" · "), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                if (summary.expenseTotal > 0) {
                    Text("-¥${String.format("%.2f", summary.expenseTotal)}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                }
                if (summary.incomeTotal > 0) {
                    Text("+¥${String.format("%.2f", summary.incomeTotal)}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }

    if (showSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSheet = false }
        ) {
            Column(modifier = Modifier.padding(bottom = 24.dp)) {
                Text(
                    summary.merchant,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )
                HorizontalDivider()
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Edit, contentDescription = null) },
                    label = { Text("重命名当前范围商户") },
                    selected = false,
                    onClick = { showSheet = false; onEdit() },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.List, contentDescription = null) },
                    label = { Text("查看详情") },
                    selected = false,
                    onClick = { showSheet = false; onViewDetails() },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                    label = { Text("删除当前范围记录", color = MaterialTheme.colorScheme.error) },
                    selected = false,
                    onClick = { showSheet = false; onDelete() },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun PendingTransactionItem(
    transaction: Transaction,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    Card(
        modifier = modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onEdit),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(transaction.merchant, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(
                    if (transaction.type == "income") "收入" else "支出",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                Text(dateFormat.format(Date(transaction.timestamp)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
            }
            Row {
                IconButton(enabled = enabled, onClick = onEdit) {
                    Icon(Icons.Default.Edit, contentDescription = "录入金额", tint = MaterialTheme.colorScheme.primary)
                }
                IconButton(enabled = enabled, onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
