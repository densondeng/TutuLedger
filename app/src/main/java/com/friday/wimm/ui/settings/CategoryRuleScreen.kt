package com.friday.wimm.ui.settings

import com.friday.wimm.ui.transaction.CategoryTag
import com.friday.wimm.R
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.friday.wimm.ui.theme.ThemeTopBar
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.friday.wimm.MyApplication
import com.friday.wimm.data.model.CategoryRule
import com.friday.wimm.data.model.RuleKind
import com.friday.wimm.util.CategoryRuleFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CategoryRuleScreen(onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as MyApplication
    val repository = app.categoryRepository
    val scope = rememberCoroutineScope()
    val version by app.databaseHelper.changes.collectAsState()
    var categories by remember { mutableStateOf<List<String>>(emptyList()) }
    var rules by remember { mutableStateOf<List<CategoryRule>>(emptyList()) }
    var kind by rememberSaveable { mutableStateOf(RuleKind.KEYWORD) }
    var search by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<CategoryRule?>(null) }
    var deleting by remember { mutableStateOf<CategoryRule?>(null) }
    var preview by remember { mutableStateOf<List<CategoryRule>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)
    LaunchedEffect(version) {
        try {
            categories = repository.getAllCategories().map { it.name }
            rules = repository.rules().entries()
            ready = true
        } catch (_: android.database.SQLException) {
            Toast.makeText(app, "读取规则失败，请重新打开", Toast.LENGTH_LONG).show()
        }
    }

    fun runOperation(block: suspend () -> String?) {
        if (busy) return
        busy = true
        scope.launch(Dispatchers.Main.immediate) {
            val message = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                e.message ?: "规则内容有误"
            } catch (_: java.nio.charset.CharacterCodingException) {
                "请使用 UTF-8 编码的 CSV 表格"
            } catch (_: Exception) {
                "操作失败，请检查文件和存储权限"
            } finally {
                busy = false
            }
            if (message != null) Toast.makeText(app, message, Toast.LENGTH_LONG).show()
        }
    }

    val exportFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) runOperation {
            val snapshot = repository.rules().entries()
            withContext(Dispatchers.IO) {
                val output = app.contentResolver.openOutputStream(uri, "wt") ?: error("无法打开文件")
                CategoryRuleFile.write(output, snapshot)
            }
            "已导出 ${snapshot.size} 条规则"
        }
    }
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) runOperation {
            preview = withContext(Dispatchers.IO) {
                val input = app.contentResolver.openInputStream(uri) ?: error("无法读取文件")
                CategoryRuleFile.read(input)
            }
            null
        }
    }
    val matches = remember(rules, kind, search) {
        val query = search.trim()
        rules.filter { it.kind == kind && (it.term.contains(query, true) || it.category.contains(query, true)) }
    }
    val enabled = ready && !busy
    Scaffold(containerColor = Color.Transparent, topBar = {
        ThemeTopBar(title = { Text("自动分类规则") }, navigationIcon = {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
        }, actions = {
            TextButton({ importFile.launch("*/*") }, enabled = enabled) { Text("导入") }
            TextButton({ exportFile.launch("${app.getString(R.string.app_name)}-分类规则-${LocalDate.now()}.csv") },
                enabled = enabled && rules.isNotEmpty()) { Text("导出") }
        })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp)) {
            item {
                Text("手动调整交易分类并保存后，会记住该商户。完整商户名优先，其次匹配最长关键词。已单独指定分类的交易不受影响。",
                    style = MaterialTheme.typography.bodySmall)
                Text("点规则可修改。导出表格含全部关键词和商户名称，不含交易明细。", Modifier.padding(vertical = 6.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("搜索关键词、商户或分类") })
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RuleKind.entries.forEach { tab ->
                        FilterChip(selected = kind == tab, onClick = { kind = tab },
                            label = { Text("${tab.label} ${rules.count { it.kind == tab }}") })
                    }
                    Spacer(Modifier.weight(1f))
                    Button({ editing = CategoryRule(kind, "", "") }, enabled = enabled,
                        contentPadding = PaddingValues(horizontal = 12.dp)) { Text("新增") }
                }
                if (!ready || busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (matches.isEmpty()) Text(if (search.isBlank()) "暂无${kind.label}规则" else "没有匹配的规则")
            }
            items(matches, key = { "${it.kind}:${it.term}" }) { rule ->
                Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClickLabel = "修改规则") { editing = rule }
                    .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(rule.term, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Box(Modifier.weight(.7f)) { CategoryTag(rule.category) }
                    IconButton({ deleting = rule }, enabled = enabled) {
                        Icon(Icons.Default.Delete, "删除${rule.term}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider()
            }
        }
    }
    editing?.let { original ->
        RuleEditor(original, categories, enabled, onDismiss = { editing = null }) { updated ->
            runOperation {
                repository.saveRules(listOf(updated), original.takeIf { it.term.isNotEmpty() })
                editing = null
                "规则已保存"
            }
        }
    }
    deleting?.let { rule ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除规则？") },
            text = { Text("删除「${rule.term} → ${rule.category}」后，跟随默认分类的交易将按剩余规则归类。") },
            confirmButton = {
                TextButton({ runOperation {
                    repository.saveRules(emptyList(), rule)
                    deleting = null
                    "规则已删除"
                } }, enabled = enabled) { Text("删除") }
            }, dismissButton = { TextButton({ deleting = null }) { Text("取消") } })
    }
    preview?.let { incoming ->
        val current = remember(rules) { rules.associate { it.key to it.category } }
        val changes = remember(current, incoming) { incoming.filter { current[it.key] != it.category } }
        val added = changes.count { it.key !in current }
        val created = remember(changes, categories) {
            val names = categories.mapTo(mutableSetOf()) { it.lowercase() }
            changes.map { it.category }.filter { names.add(it.lowercase()) }
        }
        AlertDialog(onDismissRequest = { preview = null }, title = { Text("核对分类规则") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("新增 $added 条，更新 ${changes.size - added} 条，未变 ${incoming.size - changes.size} 条。文件以外的本地规则保留。")
                    if (created.isNotEmpty()) Text("将新建 ${created.size} 个分类，包含 " + created.take(5).joinToString("、"))
                    changes.take(12).forEach { rule ->
                        val before = current[rule.key]?.let { "$it → " }.orEmpty()
                        Text("${rule.kind.label} · ${rule.term}　$before${rule.category}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (changes.size > 12) Text("仅显示前 12 条变动")
                }
            },
            confirmButton = {
                TextButton({ runOperation {
                    repository.saveRules(changes, merging = true)
                    preview = null
                    "已导入 ${changes.size} 条规则"
                } }, enabled = enabled && changes.isNotEmpty()) { Text("确认导入") }
            }, dismissButton = { TextButton({ preview = null }) { Text("取消") } })
    }
}

@Composable
private fun RuleEditor(rule: CategoryRule, categories: List<String>, enabled: Boolean,
    onDismiss: () -> Unit, onSave: (CategoryRule) -> Unit) {
    var term by remember(rule) { mutableStateOf(rule.term) }
    var category by remember(rule) { mutableStateOf(rule.category) }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text((if (rule.term.isEmpty()) "新增" else "修改") + rule.kind.label + "规则") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val label = if (rule.kind == RuleKind.KEYWORD) "商户名包含的关键词" else "完整商户或对方名称"
                OutlinedTextField(term, { term = it }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true)
                OutlinedTextField(category, { category = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("选择下方分类或输入新分类") })
                categories.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { name ->
                            FilterChip(category == name, { category = name }, label = { Text(name) },
                                modifier = Modifier.weight(1f))
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton({ onSave(rule.copy(term = term.trim(), category = category.trim())) },
                enabled = enabled && term.isNotBlank() && category.isNotBlank()) { Text("保存") }
        }, dismissButton = { TextButton(onDismiss) { Text("取消") } })
}
