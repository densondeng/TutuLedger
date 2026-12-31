package com.friday.wimm.ui.settings

import com.friday.wimm.R
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.friday.wimm.ui.theme.*
import kotlinx.coroutines.*
import java.nio.charset.CharacterCodingException
import kotlin.math.roundToInt

@Composable
internal fun CustomThemeScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val appearance = LocalAppearance.current
    val skin = appearance.skin
    val currentDark = LocalDark.current
    val initial = remember(skin) { ThemeDesign(CustomTheme.fromSkin(skin), HomeStyle(detailLayout = skin.detailLayout)) }
    var design by rememberSaveable { mutableStateOf(appearance.design ?: initial) }
    val draft = design.colors
    val history = remember { ThemeHistory() }
    var showLibrary by remember { mutableStateOf(false) }
    var layout by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var slot by rememberSaveable { mutableStateOf(Artwork.LIGHT_PAGE) }
    var dark by rememberSaveable { mutableStateOf(currentDark) }
    var role by rememberSaveable { mutableStateOf(ThemeRole.PRIMARY) }
    val colors = if (dark) draft.dark else draft.light
    val problem = remember(draft) { draft.problem() }
    val context = LocalContext.current
    val assets = remember { ThemeAssets(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    var library by remember { mutableStateOf<List<ThemeDesign>>(emptyList()) }
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(appearance) {
        library = withContext(Dispatchers.Default) { appearance.library() }
        val keep = library.flatMap { it.home.assets.values }.toSet() + design.home.assets.values
        withContext(Dispatchers.IO) { assets.prune(keep) }
        ready = true
    }
    fun change(next: ThemeDesign, field: String? = null) {
        if (design == next) return
        history.record(design, field)
        design = next
    }
    fun transfer(success: String, task: suspend () -> Unit) {
        busy = true
        scope.launch {
            try {
                task()
                if (success.isNotEmpty()) Toast.makeText(context, success, Toast.LENGTH_LONG).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: CharacterCodingException) {
                Toast.makeText(context, "请将主题保存为 UTF-8 文本", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                val message = if (e is IllegalArgumentException) e.message else "无法读写主题，请检查文件和存储权限"
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) transfer("已载入预览，保存并应用后生效") {
            change(withContext(Dispatchers.IO) {
                requireNotNull(context.contentResolver.openInputStream(uri)) { "无法打开文件" }.use {
                    ThemePackage.read(it, assets::prepare)
                }
            })
            scroll.scrollTo(0)
        }
    }
    val art = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) transfer("素材已加入预览") {
            val id = withContext(Dispatchers.IO) {
                val data = requireNotNull(context.contentResolver.openInputStream(uri)) { "无法打开素材" }
                    .use { it.readLimited(ThemePackage.MAX_ASSET) }
                assets.prepare(slot, data)
            }
            val style = design.home
            val banner = if (slot == Artwork.card(dark) && style.layout == BannerLayout.SKIN)
                BannerLayout.LEDGER else style.layout
            val font = if (slot == Artwork.FONT) AmountFont.CUSTOM else style.font
            change(design.copy(home = style.copy(layout = banner, font = font, assets = style.assets + (slot to id))))
        }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val snapshot = design
        if (uri != null) transfer("主题已导出") {
            withContext(Dispatchers.IO) {
                requireNotNull(context.contentResolver.openOutputStream(uri, "wt")) { "无法创建文件" }.use {
                    ThemePackage.write(it, snapshot, assets::bytes)
                }
            }
        }
    }
    fun save() {
        val snapshot = design
        if (snapshot.home.assets.isEmpty()) {
            appearance.applyTheme(snapshot)
            onBack()
        } else transfer("") {
            withContext(Dispatchers.IO) { assets.install(snapshot.home) }
            appearance.applyTheme(snapshot)
            onBack()
        }
    }
    var replace by remember { mutableStateOf(false) }
    if (replace) AlertDialog(onDismissRequest = { replace = false }, title = { Text("覆盖同名主题？") },
        text = { Text("更改主题名称可以保留两个版本。") },
        confirmButton = { TextButton(onClick = { replace = false; save() }) { Text("覆盖") } },
        dismissButton = { TextButton(onClick = { replace = false }) { Text("取消") } })
    if (showLibrary) ThemeLibrary(library, appearance.design, dark, { showLibrary = false }, {
        change(it)
        showLibrary = false
    }, { item ->
        library = library - item
        val keep = library.flatMap { it.home.assets.values }.toSet() + design.home.assets.values + history.assetIds()
        showLibrary = false
        transfer("主题已删除") {
            appearance.removeTheme(item)
            withContext(Dispatchers.IO) { assets.prune(keep) }
        }
    })
    if (expanded) {
        BackHandler { expanded = false }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
            TextButton(onClick = { expanded = false }) { Text("返回编辑") }
            DesignPreview(design, dark, skin, true)
        }
        return
    }
    val pinPreview = LocalConfiguration.current.screenHeightDp >= 680 &&
        WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) == 0 &&
        androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.25f
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("取消") }
            Text("自定义主题", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Button(enabled = ready && problem == null && !busy, onClick = {
                if (library.any { it.colors.name == draft.name && it != design && it != appearance.design })
                    replace = true
                else save()
            }) { Text("保存并应用") }
        }
        if (busy || !ready) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (pinPreview) {
            Box(Modifier.padding(horizontal = 16.dp).heightIn(max = 256.dp).verticalScroll(rememberScrollState())) {
                DesignPreview(design, dark, skin, false)
            }
        }
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { showLibrary = true }, enabled = ready && !busy) { Text("主题库") }
                TextButton(onClick = { open.launch(arrayOf("*/*")) }, enabled = !busy) { Text("导入主题") }
                TextButton(onClick = { create.launch("${context.getString(R.string.app_name)}主题.wimmtheme") }, enabled = problem == null && !busy) {
                    Text("导出主题")
                }
            }
            OutlinedTextField(value = draft.name, onValueChange = {
                change(design.copy(colors = draft.copy(name = it.take(24))), "name")
            }, singleLine = true, label = { Text("主题名称") }, modifier = Modifier.fillMaxWidth(), enabled = !busy)
            Text("保存会更新当前同名主题，改名可另存。", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(false, true).forEach { night ->
                    FilterChip(selected = dark == night, onClick = { dark = night },
                        label = { Text(if (night) "黑夜预览" else "白天预览") })
                }
                TextButton(onClick = { expanded = true }) { Text("全页预览") }
            }
            if (!pinPreview) DesignPreview(design, dark, skin, false)
            if (problem != null) Text(problem, color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(!layout, { layout = false }, { Text("配色") })
                Spacer(Modifier.width(6.dp))
                FilterChip(layout, { layout = true }, { Text("布局与素材") })
                Spacer(Modifier.weight(1f))
                TextButton(enabled = history.canUndo && !busy, onClick = { design = history.move(design, false) }) { Text("撤销") }
                TextButton(enabled = history.canRedo && !busy, onClick = { design = history.move(design, true) }) { Text("重做") }
            }
            if (busy || !ready) return@Column
            if (layout) {
                Text("交易详情样式", style = MaterialTheme.typography.titleMedium)
                DetailLayoutPicker(design.home.detailLayout ?: skin.detailLayout, draft.previewColors(skin, dark)) {
                    change(design.copy(home = design.home.copy(detailLayout = it)))
                }
                LayoutEditor(design.home, dark, { target ->
                    slot = target
                    art.launch(if (slot == Artwork.FONT) arrayOf("*/*") else arrayOf("image/*"))
                }) { style, field -> change(design.copy(home = style), field) }
            } else {
                Row(Modifier.selectableGroup()) {
                    ThemeRole.entries.forEach { item ->
                        val selected = role == item
                        Column(Modifier.weight(1f).selectable(selected, role = Role.RadioButton, onClick = { role = item }),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Surface(Modifier.size(36.dp), shape = CircleShape,
                                color = colors.getValue(item).themeColor() ?: Color.Transparent,
                                border = BorderStroke(if (selected) 3.dp else 1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {}
                            Text(item.title, style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
                val value = colors.getValue(role)
                fun update(color: String) {
                    val changed = colors + (role to color)
                    val edited = if (dark) draft.copy(dark = changed) else draft.copy(light = changed)
                    change(design.copy(colors = edited), role.name + dark)
                }
                OutlinedTextField(value = value, onValueChange = { input ->
                    val digits = input.trim().removePrefix("#")
                    if (digits.length <= 6) update(if (input.isEmpty()) "" else "#$digits")
                }, label = { Text(role.title + " · 色值") }, singleLine = true, isError = value.themeColor() == null,
                    enabled = !busy, modifier = Modifier.fillMaxWidth())
                listOf("红", "绿", "蓝").forEachIndexed { index, label ->
                    val start = 1 + index * 2
                    val level = if (value.themeColor() != null) value.substring(start, start + 2).toInt(16) else 0
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(label)
                        Slider(value = level.toFloat(), valueRange = 0f..255f, onValueChange = {
                            update(value.replaceRange(start, start + 2, "%02X".format(it.roundToInt())))
                        }, modifier = Modifier.weight(1f).semantics { contentDescription = label },
                            enabled = !busy && value.themeColor() != null)
                        Text(level.toString(), Modifier.widthIn(min = 32.dp))
                    }
                }
            }
            TextButton(onClick = { change(initial) }) { Text("从「" + skin.title + "」重新设计") }
        }
    }
}
