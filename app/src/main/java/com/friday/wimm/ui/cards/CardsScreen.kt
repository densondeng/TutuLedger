package com.friday.wimm.ui.cards

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Home
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.friday.wimm.ui.theme.ThemeTopBar
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.friday.wimm.data.model.Card
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardsScreen(
    cards: List<Card>,
    homeCards: List<Card>,
    onHomeChange: (Card, Boolean) -> Unit,
    onBack: () -> Unit,
    onCardClick: (Card) -> Unit,
    onCreateCard: () -> Unit,
    onDeleteCard: (Card) -> Unit
) {
    var showDeleteDialog by remember { mutableStateOf<Card?>(null) }
    val colors = MaterialTheme.colorScheme

    BackHandler(onBack = onBack)
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            ThemeTopBar(
                title = { Text("卡片管理", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                },
                actions = {
                    Button(onClick = onCreateCard, modifier = Modifier.padding(end = 12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp)) {
                        Icon(Icons.Default.Add, contentDescription = "创建卡片", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("新建")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("首页显示", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Text("${homeCards.size} / ${cards.size}", style = MaterialTheme.typography.labelLarge,
                        color = colors.primary)
                }
            }
            items(cards, key = { it.id }) { card ->
                CardItem(
                    card = card,
                    showOnHome = card in homeCards,
                    onHomeChange = { onHomeChange(card, it) },
                    onClick = { onCardClick(card) },
                    onDelete = { showDeleteDialog = card }
                )
            }
            item {
                Text(if (homeCards.isEmpty()) "首页已隐藏所有卡片，最近交易显示全部账单。" else "点卡片查看详情，关闭开关可从首页隐藏。",
                    Modifier.padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }

    // 删除确认对话框
    showDeleteDialog?.let { card ->
        AlertDialog(
            onDismissRequest = { showDeleteDialog = null },
            title = { Text("删除卡片") },
            text = { Text("确定要删除卡片「${card.name}」吗？账单会保留。") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteCard(card)
                    showDeleteDialog = null
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = null }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun CardItem(
    card: Card,
    showOnHome: Boolean,
    onHomeChange: (Boolean) -> Unit,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val zone = ZoneId.systemDefault()
    val start = Instant.ofEpochMilli(card.startTime).atZone(zone).toLocalDate()
    val dates = remember(card, zone) {
        val full = DateTimeFormatter.ofPattern("yyyy.MM.dd")
        when {
            card.isGlobal -> "全部日期"
            card.endTime == 0L -> "${start.format(full)} 至今"
            else -> {
                val end = Instant.ofEpochMilli(card.endTime).atZone(zone).toLocalDate()
                val short = if (start.year == end.year) DateTimeFormatter.ofPattern("MM.dd") else full
                if (start == end) start.format(full) else "${start.format(full)} – ${end.format(short)}"
            }
        }
    }
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = colors.surface) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clickable(onClickLabel = "查看详情", onClick = onClick)
                .padding(vertical = 8.dp, horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(14.dp),
                    color = if (showOnHome) colors.primaryContainer else colors.background,
                    contentColor = if (showOnHome) colors.primary else colors.onSurfaceVariant) {
                    Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                        if (card.isGlobal) {
                            Icon(Icons.Default.Home, null)
                        } else {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${start.monthValue}月", style = MaterialTheme.typography.labelSmall)
                                Text(start.dayOfMonth.toString(), style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                Column(Modifier.padding(horizontal = 12.dp)) {
                    Text(card.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(3.dp))
                    Text(dates, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            Switch(checked = showOnHome, onCheckedChange = onHomeChange,
                modifier = Modifier.semantics { contentDescription = "${card.name}首页显示" })
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Default.MoreVert, "${card.name}更多", tint = colors.onSurfaceVariant)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("查看详情") }, onClick = {
                        menuOpen = false
                        onClick()
                    })
                    if (!card.isGlobal) {
                        DropdownMenuItem(text = { Text("删除卡片", color = colors.error) },
                            leadingIcon = { Icon(Icons.Default.Delete, null, tint = colors.error) },
                            onClick = {
                                menuOpen = false
                                onDelete()
                            })
                    }
                }
            }
        }
    }
}
