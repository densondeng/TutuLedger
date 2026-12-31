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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.friday.wimm.data.model.Card
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardsScreen(
    cards: List<Card>,
    onBack: () -> Unit,
    onCardClick: (Card) -> Unit,
    onCreateCard: () -> Unit,
    onDeleteCard: (Card) -> Unit
) {
    var showDeleteDialog by remember { mutableStateOf<Card?>(null) }
    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }

    BackHandler(onBack = onBack)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("卡片管理") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                },
                actions = {
                    IconButton(onClick = onCreateCard) {
                        Icon(Icons.Default.Add, contentDescription = "创建卡片")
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
                Text("卡片会自动汇总指定日期内的账单，适合查看旅行或某段时间的收支。删除卡片不会删除账单。",
                    style = MaterialTheme.typography.bodyMedium)
            }
            items(cards, key = { it.id }) { card ->
                CardItem(
                    card = card,
                    dateFormat = dateFormat,
                    onClick = { onCardClick(card) },
                    onDelete = { showDeleteDialog = card }
                )
            }
        }
    }

    // 删除确认对话框
    showDeleteDialog?.let { card ->
        AlertDialog(
            onDismissRequest = { showDeleteDialog = null },
            title = { Text("删除卡片") },
            text = { Text("确定要删除卡片「${card.name}」吗？删除后无法恢复。") },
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
    dateFormat: SimpleDateFormat,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (card.isGlobal) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = card.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (card.isGlobal) {
                        Spacer(modifier = Modifier.width(8.dp))
                        SuggestionChip(
                            onClick = onClick,
                            label = { Text("全局", fontSize = 10.sp) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (card.isGlobal) {
                        "全部日期"
                    } else if (card.endTime > 0) {
                        "${dateFormat.format(Date(card.startTime))} ~ ${dateFormat.format(Date(card.endTime))}"
                    } else {
                        "起始：${dateFormat.format(Date(card.startTime))}（无终止）"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!card.isGlobal) {
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "删除",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}
