package com.friday.wimm.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.friday.wimm.ui.theme.*

internal class ThemeHistory {
    private val undo = mutableStateListOf<ThemeDesign>()
    private val redo = mutableStateListOf<ThemeDesign>()
    private var group: String? = null
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    fun record(previous: ThemeDesign, field: String?) {
        if (field == null || group != field) {
            if (undo.size == 30) undo.removeAt(0)
            undo.add(previous)
        }
        group = field
        redo.clear()
    }

    fun move(current: ThemeDesign, forward: Boolean): ThemeDesign {
        group = null
        val source = if (forward) redo else undo
        val target = if (forward) undo else redo
        target.add(current)
        return source.removeAt(source.lastIndex)
    }

    fun assetIds(): Set<String> = (undo + redo).flatMap { it.home.assets.values }.toSet()
}

@Composable
internal fun DesignPreview(design: ThemeDesign, dark: Boolean, skin: Skin, expanded: Boolean) {
    val colors = remember(design.colors, dark, skin) { design.colors.previewColors(skin, dark) }
    val style = design.home
    CompositionLocalProvider(LocalDark provides dark, LocalHomeStyle provides style) {
        MaterialTheme(colorScheme = colors) {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = colors.background,
                contentColor = colors.onBackground) {
                Box {
                    HomeBackdrop(Modifier.matchParentSize())
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(style.spacing.dp)) {
                        if (expanded) Text("我的账本 · 示例", style = MaterialTheme.typography.titleMedium)
                        if (expanded && style.showStats && style.statsFirst) ExampleStats()
                        if (style.showBanner) LedgerBanner("本月支出", 3628.5, 8000.0, 39, listOf(2, 5, 4, 7, 3, 6))
                        if (expanded && style.showStats && !style.statsFirst) ExampleStats()
                        if (expanded || !style.showBanner) {
                            Text("最近交易", style = MaterialTheme.typography.titleMedium)
                            listOf("街角咖啡" to "−¥18.00", "工资" to "+¥8,000.00").forEach { (name, total) ->
                                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant)) {
                                    Row(Modifier.fillMaxWidth().padding(if (style.compact) 6.dp else 12.dp)) {
                                        Column(Modifier.weight(1f)) {
                                            Text(name)
                                            if (!style.compact) Text("今天 10:30", style = MaterialTheme.typography.labelSmall)
                                        }
                                        Text(total, color = if (total.startsWith("+")) colors.primary else colors.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExampleStats() {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("全局统计", style = MaterialTheme.typography.titleSmall)
            Text("支出 ¥12,056.00", style = MaterialTheme.typography.bodyMedium)
            Text("收入 ¥20,000.00", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun LayoutEditor(style: HomeStyle, dark: Boolean, choose: (Artwork) -> Unit,
    change: (HomeStyle, String?) -> Unit) {
    Text("收支卡片", style = MaterialTheme.typography.titleMedium)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        BannerLayout.entries.forEach { layout ->
            FilterChip(style.layout == layout, { change(style.copy(layout = layout), null) }, { Text(layout.title) })
        }
    }
    Text("金额字体")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AmountFont.entries.forEach { font ->
            FilterChip(style.font == font, {
                if (font == AmountFont.CUSTOM && Artwork.FONT !in style.assets) choose(Artwork.FONT)
                else change(style.copy(font = font), null)
            }, { Text(font.title) })
        }
    }
    SliderRow("圆角", style.radius ?: LocalAppearance.current.skin.radius, 0..36) {
        change(style.copy(radius = it), "radius")
    }
    SliderRow("阴影", style.shadow, 0..12) { change(style.copy(shadow = it), "shadow") }
    if (style.layout != BannerLayout.SKIN) {
        SliderRow("不透明度", style.opacity, 50..100) { change(style.copy(opacity = it), "opacity") }
        EditorToggle("渐变背景", style.gradient) { change(style.copy(gradient = it), null) }
    }
    HorizontalDivider()
    Text("首页布局", style = MaterialTheme.typography.titleMedium)
    EditorToggle("显示收支卡片", style.showBanner) { change(style.copy(showBanner = it), null) }
    EditorToggle("显示日期卡片", style.showStats) { change(style.copy(showStats = it), null) }
    if (style.showBanner && style.showStats) {
        EditorToggle("日期卡片排在本月收支前面", style.statsFirst) { change(style.copy(statsFirst = it), null) }
    }
    EditorToggle("紧凑账单列表", style.compact) { change(style.copy(compact = it), null) }
    SliderRow("模块间距", style.spacing, 4..24) { change(style.copy(spacing = it), "spacing") }
    HorizontalDivider()
    Text("本地素材", style = MaterialTheme.typography.titleMedium)
    Text("选择卡片图片会切换到自定义模板。导出包含已选图片和字体，请使用可分享的素材。",
        style = MaterialTheme.typography.bodySmall)
    for (slot in listOf(Artwork.page(dark), Artwork.card(dark), Artwork.FONT)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(slot.title, Modifier.weight(1f))
            if (slot in style.assets) {
                TextButton(onClick = {
                    val font = if (slot == Artwork.FONT) AmountFont.SYSTEM else style.font
                    change(style.copy(assets = style.assets - slot, font = font), null)
                }) { Text("移除") }
            }
            OutlinedButton(onClick = { choose(slot) }) { Text(if (slot in style.assets) "更换" else "选择") }
        }
    }
}

@Composable
private fun SliderRow(title: String, value: Int, range: IntRange, change: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title)
        Slider(value.toFloat(), { change(kotlin.math.round(it).toInt()) }, Modifier.weight(1f),
            valueRange = range.first.toFloat()..range.last.toFloat())
        Text(value.toString(), Modifier.widthIn(min = 32.dp))
    }
}

@Composable
internal fun EditorToggle(title: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Switch(value, onCheckedChange = change)
    }
}

@Composable
internal fun ThemeLibrary(items: List<ThemeDesign>, current: ThemeDesign?, dark: Boolean,
    close: () -> Unit, preview: (ThemeDesign) -> Unit, remove: (ThemeDesign) -> Unit) {
    var deleting by remember { mutableStateOf<ThemeDesign?>(null) }
    AlertDialog(onDismissRequest = close, title = { Text("主题库") }, text = {
        LazyColumn {
            if (items.isEmpty()) item { Text("保存主题后会显示在这里。使用新名称可另存一套。") }
            items(items, key = { it.colors.name }) { design ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(design.colors.name)
                        Row {
                            val values = if (dark) design.colors.dark else design.colors.light
                            ThemeRole.entries.forEach {
                                Box(Modifier.size(16.dp).background(values.getValue(it).themeColor() ?: Color.Transparent))
                            }
                        }
                    }
                    TextButton(onClick = { preview(design) }) { Text("载入") }
                    if (design != current) TextButton(onClick = { deleting = design }) { Text("删除") }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("关闭") } })
    deleting?.let { design ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除「" + design.colors.name + "」？") },
            confirmButton = { TextButton(onClick = { remove(design); deleting = null }) { Text("删除主题") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } })
    }
}
