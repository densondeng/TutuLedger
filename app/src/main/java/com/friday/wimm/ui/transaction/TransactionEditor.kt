package com.friday.wimm.ui.transaction

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.friday.wimm.data.model.manualTransaction
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.friday.wimm.ui.theme.LocalAppearance
import com.friday.wimm.ui.theme.LocalDark
import com.friday.wimm.ui.theme.palette
import com.friday.wimm.MyApplication
import com.friday.wimm.data.model.Transaction
import com.friday.wimm.data.model.CategoryRules
import com.friday.wimm.data.model.canRememberMerchant
import com.friday.wimm.data.model.displayOrder
import com.friday.wimm.data.model.edited
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class Field(val label: String) {
    AMOUNT("金额"), TYPE("收支"), MERCHANT("商户或对方"), CATEGORY("单笔分类"), CHANNEL("支付渠道"),
    DATE("日期"), TIME("时间"), ORDER("交易单号"), NOTE("备注")
}

private val paymentChannels = linkedMapOf("wechat" to "微信支付", "alipay" to "支付宝", "cash" to "现金", "bank" to "银行卡", "other" to "其他")
private val directions = mapOf("expense" to "支出", "income" to "收入")

@Composable
internal fun ManualEntryDialog(onDismiss: () -> Unit, onSaved: (Transaction) -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as MyApplication
    val scope = rememberCoroutineScope()
    val zone = ZoneId.systemDefault()
    var amount by rememberSaveable { mutableStateOf("") }
    var direction by rememberSaveable { mutableStateOf("expense") }
    var name by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var channel by rememberSaveable { mutableStateOf("other") }
    var category by rememberSaveable { mutableStateOf("") }
    var timestamp by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    val time = Instant.ofEpochMilli(timestamp).atZone(zone)
    var active by remember { mutableStateOf<Field?>(null) }
    var categories by remember { mutableStateOf<List<String>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(app) {
        try {
            categories = app.categoryRepository.getAllCategories().map { it.name }
        } catch (_: android.database.SQLException) {
            error = "分类加载失败，可手动输入"
        }
    }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("记一笔") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    directions.forEach { (key, label) ->
                        FilterChip(direction == key, { direction = key }, { Text(label) }, enabled = !saving)
                    }
                }
                val focus = remember { FocusRequester() }
                LaunchedEffect(focus) { focus.requestFocus() }
                OutlinedTextField(amount, { amount = it; error = null }, modifier = Modifier.focusRequester(focus),
                    label = { Text("金额（元）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true, enabled = !saving)
                OutlinedTextField(name, { name = it }, label = { Text("商户或对方（选填）") },
                    singleLine = true, enabled = !saving)
                Row {
                    TextButton(enabled = !saving, onClick = {
                        DatePickerDialog(context, { _, year, month, day ->
                            timestamp = java.time.LocalDate.of(year, month + 1, day)
                                .atTime(time.toLocalTime()).atZone(zone).toInstant().toEpochMilli()
                            error = null
                        }, time.year, time.monthValue - 1, time.dayOfMonth).apply {
                            datePicker.maxDate = System.currentTimeMillis()
                        }.show()
                    }) { Text(time.toLocalDate().toString()) }
                    TextButton(enabled = !saving, onClick = {
                        TimePickerDialog(context, { _, hour, minute ->
                            timestamp = time.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
                                .toInstant().toEpochMilli()
                            error = null
                        }, time.hour, time.minute, true).show()
                    }) { Text(time.format(DateTimeFormatter.ofPattern("HH:mm"))) }
                }
                Row {
                    TextButton(enabled = !saving, onClick = { active = Field.CATEGORY }, modifier = Modifier.weight(1f)) {
                        Text("分类 · " + category.ifBlank { "自动" })
                    }
                    TextButton(enabled = !saving, onClick = { active = Field.CHANNEL }, modifier = Modifier.weight(1f)) {
                        Text("渠道 · " + paymentChannels[channel])
                    }
                }
                if (category.isNotBlank() && canRememberMerchant(name)) {
                    Text("保存后会记住这个商户的分类", style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(note, { note = it }, label = { Text("备注（选填）") }, enabled = !saving)
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Button(enabled = !saving, onClick = {
                    if (saving) return@Button
                    saving = true
                    scope.launch(Dispatchers.Main.immediate) {
                        try {
                            val row = manualTransaction(amount, name, direction, channel, timestamp, note)
                            app.transactionRepository.addManual(row, category.ifBlank { null })
                            onSaved(row)
                        } catch (e: IllegalArgumentException) {
                            error = e.message
                        } catch (_: android.database.SQLException) {
                            error = "保存失败，请重试"
                        } finally {
                            saving = false
                        }
                    }
                }) { Text(if (saving) "保存中" else "保存") }
            }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text("取消") } }
    )
    active?.let { field ->
        val isCategory = field == Field.CATEGORY
        EditFieldDialog(field, if (isCategory) category else channel,
            if (isCategory) linkedMapOf("" to "自动") + categories.associateWith { it } else paymentChannels,
            onChange = {
                if (isCategory) category = it.trim() else channel = it
                active = null
                error = null
            }, onDismiss = { active = null })
    }
}

@Composable
internal fun TransactionEditor(tx: Transaction, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as MyApplication
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }
    val importing = tx.id == 0L && tx.dataSource == "ocr"
    var dateReady by remember(tx) { mutableStateOf(tx.timestamp > 0) }
    var timeReady by remember(tx) { mutableStateOf(tx.timestamp > 0) }
    var time by remember(tx) {
        mutableStateOf(Instant.ofEpochMilli(tx.timestamp.takeIf { it > 0 } ?: System.currentTimeMillis()).atZone(zone))
    }
    var active by remember(tx) { mutableStateOf(if (tx.amount == 0.0) Field.AMOUNT else null) }
    var error by remember(tx) { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var categories by remember { mutableStateOf<List<String>>(emptyList()) }
    var rules by remember { mutableStateOf(CategoryRules()) }
    var categoryEdited by remember(tx) { mutableStateOf(false) }
    val fields = remember(tx) {
        mutableStateMapOf(
            Field.AMOUNT to if (tx.amount > 0) String.format(Locale.ROOT, "%.2f", tx.amount) else "",
            Field.TYPE to tx.type, Field.MERCHANT to tx.merchant, Field.CATEGORY to "",
            Field.CHANNEL to tx.source, Field.ORDER to tx.displayOrder, Field.NOTE to tx.note
        )
    }
    val channels = remember(tx.source) {
        paymentChannels.toMutableMap().apply {
            if (tx.source.isNotBlank() && tx.source !in keys) put(tx.source, "原渠道（${tx.source}）")
        }
    }
    LaunchedEffect(tx) {
        try {
            val stored = app.categoryRepository.getAllCategories()
            rules = app.categoryRepository.rules()
            categories = stored.map { it.name }
            if (!categoryEdited) fields[Field.CATEGORY] = stored.find { it.id == tx.categoryId }?.name.orEmpty()
        } catch (_: android.database.SQLException) {
            error = "分类加载失败，可手动输入"
        }
    }

    fun persist(delete: Boolean) {
        if (saving) return
        saving = true
        error = null
        scope.launch(Dispatchers.Main.immediate) {
            try {
                if (delete) app.transactionRepository.deleteTransaction(tx.id)
                else {
                    require(dateReady && timeReady) { "请补选原账单的日期和时间" }
                    val edited = tx.edited(fields.getValue(Field.AMOUNT), fields.getValue(Field.MERCHANT),
                        fields.getValue(Field.TYPE), fields.getValue(Field.CHANNEL), time.toInstant().toEpochMilli(),
                        fields.getValue(Field.ORDER), fields.getValue(Field.NOTE))
                    val category = fields[Field.CATEGORY].takeIf { categoryEdited }
                    if (importing) {
                        require(edited.timestamp <= System.currentTimeMillis() + 120000L) { "请核对交易日期和时间" }
                        app.transactionRepository.importReceipt(edited, category)
                    } else app.transactionRepository.updateTransaction(tx, edited, category)
                }
                onChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                error = e.message
            } catch (e: IllegalStateException) {
                error = "交易已变化，请重新打开后修改"
            } catch (_: Exception) {
                error = "操作失败，请重试"
            } finally {
                saving = false
            }
        }
    }

    fun change(field: Field, value: String) {
        if (field == Field.CATEGORY) categoryEdited = true
        fields[field] = value
        error = null
        active = null
    }

    fun edit(field: Field) {
        if (saving) return
        error = null
        when (field) {
            Field.DATE -> DatePickerDialog(context, { _, year, month, day ->
                dateReady = true
                time = java.time.LocalDate.of(year, month + 1, day).atTime(time.toLocalTime()).atZone(zone)
            }, time.year, time.monthValue - 1, time.dayOfMonth).show()
            Field.TIME -> TimePickerDialog(context, { _, hour, minute ->
                timeReady = true
                time = time.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
            }, time.hour, time.minute, true).show()
            else -> active = field
        }
    }

    val category = fields.getValue(Field.CATEGORY)
    val name = fields.getValue(Field.MERCHANT).trim()
    val merchantCategory = rules.merchants[name]
    val keywordCategory = rules.keywordCategory(name)
    val display = Field.entries.associateWith { field ->
        val raw = fields[field].orEmpty()
        when (field) {
            Field.DATE -> if (dateReady) time.toLocalDate().toString() else "请选择原交易日期"
            Field.TIME -> if (timeReady) time.format(DateTimeFormatter.ofPattern("HH:mm:ss")) else "请选择原交易时间"
            Field.AMOUNT -> when {
                raw.isBlank() -> "待录入"
                fields[Field.TYPE] == "income" -> "+¥$raw"
                else -> "−¥$raw"
            }
            Field.CATEGORY -> when {
                category.isNotBlank() -> category
                merchantCategory != null -> "$merchantCategory · 跟随商户"
                keywordCategory != null -> "$keywordCategory · 关键词"
                else -> "未分类"
            }
            Field.TYPE -> directions[raw] ?: "请选择收支"
            Field.CHANNEL -> channels[raw] ?: "请选择渠道"
            Field.ORDER -> raw.ifBlank { "填写交易单号" }
            else -> raw.ifBlank { "未填写" }
        }
    }
    val layout = LocalAppearance.current.detailLayout
    val dark = LocalDark.current
    MaterialTheme(colorScheme = remember(layout, dark) { palette(layout.skin, dark) }) {
        DetailDialog(layout, display, categories, category.ifBlank { merchantCategory ?: keywordCategory.orEmpty() },
            importing, saving, error, rememberMerchant = categoryEdited && category.isNotBlank() && canRememberMerchant(name),
            onEdit = ::edit,
            onCategory = { change(Field.CATEGORY, it) }, onDismiss = onDismiss,
            onSave = { persist(false) }, onDelete = { deleting = true })
        active?.let { field ->
            val choices = when (field) {
                Field.TYPE -> directions
                Field.CHANNEL -> channels
                Field.CATEGORY -> linkedMapOf("" to "跟随商户") + categories.associateWith { it }
                else -> emptyMap()
            }
            EditFieldDialog(field, fields[field].orEmpty(), choices,
                onChange = { change(field, it) }, onDismiss = { active = null })
        }
    }
    if (deleting) {
        AlertDialog(onDismissRequest = { deleting = false }, title = { Text("删除这笔交易？") },
            text = { Text("删除后无法撤销。") },
            confirmButton = { TextButton(onClick = { deleting = false; persist(true) }) { Text("删除", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("取消") } })
    }
}

@Composable
private fun EditFieldDialog(field: Field, raw: String, choices: Map<String, String>,
    onChange: (String) -> Unit, onDismiss: () -> Unit) {
    val acceptsText = choices.isEmpty() || field == Field.CATEGORY
    var draft by remember(field, raw) { mutableStateOf(raw) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("修改${field.label}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                choices.entries.chunked(3).forEach { group ->
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        group.forEach { (key, name) ->
                            val selected = draft == key
                            Surface(selected = selected, onClick = { onChange(key) }, modifier = Modifier.weight(1f),
                                shape = MaterialTheme.shapes.small,
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant) {
                                Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 3.dp), contentAlignment = Alignment.Center) {
                                    Row(verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (field == Field.CATEGORY && key.isNotEmpty()) LineIcon(categoryIcon(name), 15.dp)
                                        Text(name, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                        repeat(3 - group.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                if (acceptsText) {
                    val focus = remember { FocusRequester() }
                    OutlinedTextField(draft, { draft = it }, modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        label = { Text(if (field == Field.CATEGORY) "自定义分类，保存后可复用" else field.label) },
                        singleLine = field != Field.NOTE,
                        keyboardOptions = KeyboardOptions(keyboardType = if (field == Field.AMOUNT) KeyboardType.Decimal else KeyboardType.Text))
                    if (field != Field.CATEGORY) LaunchedEffect(focus) { focus.requestFocus() }
                }
            }
        },
        confirmButton = {
            if (acceptsText) TextButton(onClick = { onChange(draft) }) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
