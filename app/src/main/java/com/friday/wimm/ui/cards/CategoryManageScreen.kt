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
import com.friday.wimm.data.model.Category
import com.friday.wimm.data.model.CategoryRules
import com.friday.wimm.data.model.canRememberMerchant
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryManageScreen(
    onBack: () -> Unit
) {
    val application = LocalContext.current.applicationContext as MyApplication
    val repository = application.categoryRepository
    val scope = rememberCoroutineScope()
    val change by application.databaseHelper.changes.collectAsState()
    var rules by remember { mutableStateOf(CategoryRules()) }
    val labels = rules.merchants
    var error by remember { mutableStateOf<String?>(null) }

    var categories by remember { mutableStateOf<List<Category>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf<Category?>(null) }
    var showMerchantDialog by remember { mutableStateOf<Category?>(null) }

    BackHandler(onBack = onBack)

    var counts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }

    // 加载分类
    LaunchedEffect(change) {
        categories = repository.getAllCategories()
        rules = repository.rules()
        val names = rules.merchants.values
        counts = withContext(Dispatchers.Default) { names.groupingBy { it }.eachCount() }
        isLoading = false
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            ThemeTopBar(
                title = { Text("管理分类") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { showCreateDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = "创建分类")
                    }
                }
            )
        }
    ) { padding ->
        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else if (categories.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "暂无分类",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "点击右上角 + 创建分类",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text("点击分类可设置商户默认分类。单笔指定优先，其次是商户，最后按关键词匹配。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(categories, key = { it.id }) { category ->
                    CategoryItem(
                        category = category,
                        merchantCount = counts[category.name] ?: 0,
                        onClick = { showMerchantDialog = category },
                        onDelete = { showDeleteDialog = category }
                    )
                }
            }
        }
    }

    // 创建分类对话框
    if (showCreateDialog) {
        CreateCategoryDialog(
            error = error,
            onDismiss = { showCreateDialog = false; error = null },
            onCreate = { name, color ->
                scope.launch {
                    try {
                        repository.insert(Category(name = name, color = color))
                        showCreateDialog = false
                        error = null
                    } catch (e: IllegalArgumentException) {
                        error = e.message
                    } catch (_: android.database.SQLException) {
                        error = "创建失败，请重试"
                    }
                }
            }
        )
    }

    // 删除确认对话框
    showDeleteDialog?.let { category ->
        AlertDialog(
            onDismissRequest = { showDeleteDialog = null },
            title = { Text("删除分类") },
            text = { Text("删除「${category.name}」会解除相应的关键词、商户规则和单笔分类。交易会保留，按剩余商户或关键词规则归类，否则显示为未分类。") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        repository.delete(category)
                        showDeleteDialog = null
                    }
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

    // 管理收款方对话框
    showMerchantDialog?.let { category ->
        MerchantManageDialog(
            category = category,
            rules = rules,
            onSelect = { merchant ->
                scope.launch {
                    repository.setMerchantCategory(merchant, category.id.takeUnless { labels[merchant] == category.name })
                }
            },
            onDismiss = { showMerchantDialog = null }
        )
    }
}

@Composable
private fun CategoryItem(
    category: Category,
    merchantCount: Int,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val color = remember(category.color) {
                runCatching { androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(category.color)) }
                    .getOrDefault(androidx.compose.ui.graphics.Color.Gray)
            }
            Surface(shape = androidx.compose.foundation.shape.CircleShape, color = color, modifier = Modifier.size(12.dp)) {}
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                CategoryTag(category.name)
                Text("$merchantCount 个默认商户", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "删除${category.name}", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun CreateCategoryDialog(
    error: String?,
    onDismiss: () -> Unit,
    onCreate: (String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var selectedColor by remember { mutableStateOf("#E57373") }

    val colors = listOf(
        "#E57373", "#81C784", "#64B5F6", "#FFD54F", "#BA68C8",
        "#4DD0E1", "#FF8A65", "#A1887F", "#90A4AE", "#AED581"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("创建分类") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("分类名称") },
                    isError = error != null,
                    placeholder = { Text("例如：餐饮、交通、娱乐") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Spacer(modifier = Modifier.height(16.dp))
                Text("选择颜色", style = MaterialTheme.typography.bodyMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    colors.take(5).forEach { color ->
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clickable { selectedColor = color }
                        ) {
                            Card(
                                modifier = Modifier.fillMaxSize(),
                                colors = CardDefaults.cardColors(
                                    containerColor = androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(color))
                                )
                            ) {}
                            if (selectedColor == color) {
                                Text("✓", modifier = Modifier.align(Alignment.Center), color = androidx.compose.ui.graphics.Color.White)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (name.isNotBlank()) onCreate(name.trim(), selectedColor) },
                enabled = name.isNotBlank()
            ) {
                Text("创建")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun MerchantManageDialog(
    category: Category,
    rules: CategoryRules,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val repository = (LocalContext.current.applicationContext as MyApplication).categoryRepository
    val labels = rules.merchants
    var merchants by remember { mutableStateOf<List<String>?>(null) }
    var search by remember { mutableStateOf("") }
    LaunchedEffect(category.id) {
        merchants = withContext(Dispatchers.IO) {
            repository.merchantNames().map { it.trim() }.distinct().filter { canRememberMerchant(it) || it in labels }
        }
    }
    val query = search.trim()
    val names = merchants
    val matches by produceState<List<String>?>(null, names, query, labels) {
        if (names == null) return@produceState
        value = withContext(Dispatchers.Default) {
            names.filter { it.contains(query, ignoreCase = true) }.sortedByDescending { labels[it] == category.name }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${category.name} · 默认商户") },
        text = {
            Column {
                OutlinedTextField(search, { search = it }, label = { Text("搜索商户") }, singleLine = true)
                Text("勾选会替换该商户原有的默认分类，取消勾选即可解除。", style = MaterialTheme.typography.bodySmall)
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    if (matches == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    else if (matches.orEmpty().isEmpty()) item { Text("暂无匹配的商户", Modifier.padding(vertical = 16.dp)) }
                    items(matches.orEmpty(), key = { it }) { merchant ->
                        val selected = labels[merchant] == category.name
                        Row(Modifier.fillMaxWidth().clickable { onSelect(merchant) }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(merchant)
                                Text(labels[merchant] ?: rules.keywordCategory(merchant)?.let { "$it · 关键词" } ?: "未分类", style = MaterialTheme.typography.bodySmall)
                            }
                            Checkbox(checked = selected, onCheckedChange = { onSelect(merchant) })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } }
    )
}
