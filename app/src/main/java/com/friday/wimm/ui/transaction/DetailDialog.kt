package com.friday.wimm.ui.transaction

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.friday.wimm.data.model.defaultCategories
import com.friday.wimm.ui.theme.*

@Composable
internal fun DetailDialog(
    layout: DetailLayout, display: Map<Field, String>, categories: List<String>, category: String,
    importing: Boolean, saving: Boolean, error: String?, rememberMerchant: Boolean, onEdit: (Field) -> Unit,
    onCategory: (String) -> Unit, onDismiss: () -> Unit, onSave: () -> Unit, onDelete: () -> Unit
) {
    DetailWindow(importing, saving, onDismiss) {
        val dark = LocalDark.current
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                val bars = WindowCompat.getInsetsController(window, view)
                bars.isAppearanceLightStatusBars = !dark
                bars.isAppearanceLightNavigationBars = !dark
            }
        }
        val colors = MaterialTheme.colorScheme
        val ticket = layout == DetailLayout.RECEIPT && LocalAppearance.current.skin == Skin.TICKET
        val shape = MaterialTheme.shapes.large
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val insets = if (importing) WindowInsets.safeDrawing else WindowInsets.safeDrawing.union(WindowInsets(bottom = 24.dp))
            Column(Modifier.windowInsetsPadding(insets), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (importing) {
                        TextButton(onDismiss, enabled = !saving) { Text("取消") }
                        Spacer(Modifier.weight(1f))
                        Button(onSave, enabled = !saving, shape = shape, modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp)) { Text("确认导入") }
                    } else {
                        IconButton(onDismiss, Modifier.semantics { contentDescription = "返回" }, enabled = !saving) {
                            LineIcon(DetailIcon.Back, 22.dp)
                        }
                        Text("交易详情", Modifier.weight(1f), textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        IconButton(onDelete, Modifier.semantics { contentDescription = "删除" }, enabled = !saving) {
                            LineIcon(DetailIcon.Trash, 21.dp)
                        }
                    }
                }
                Column(Modifier.weight(1f).widthIn(max = 560.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    if (importing) Text("请核对收支、金额及原交易时间，确认后才会入账。",
                        Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodySmall)
                    val fields = DetailFields(display, onEdit)
                    when (layout) {
                        DetailLayout.LIST -> fields.ListDetail(category)
                        DetailLayout.QUICK -> fields.QuickDetail(categories, category, saving, onCategory)
                        DetailLayout.RECEIPT -> fields.ReceiptDetail()
                    }
                }
                if (rememberMerchant && error == null) Text("保存后，同名商户默认归入「$category」",
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall,
                    color = colors.primary, maxLines = 2)
                error?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = colors.error) }
                if (!importing) Row(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onDismiss, Modifier.weight(1f).heightIn(min = 48.dp), enabled = !saving, shape = shape,
                        colors = ButtonDefaults.buttonColors(colors.surface, colors.onSurface),
                        contentPadding = PaddingValues(horizontal = 8.dp)) { Text("取消") }
                    Button(onSave, Modifier.weight(2.3f).heightIn(min = 48.dp), enabled = !saving, shape = shape,
                        colors = ButtonDefaults.buttonColors(if (ticket) colors.onSurface else colors.primary, colors.surface)) {
                        Text("保存")
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailWindow(importing: Boolean, saving: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    if (importing) {
        // 导入已有独立页面，直接使用它的可用高度，避免叠加全屏弹窗。
        BackHandler { if (!saving) onDismiss() }
        content()
    } else {
        Dialog(onDismissRequest = { if (!saving) onDismiss() },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
            content = { ThemePage(content) })
    }
}

private class DetailFields(val display: Map<Field, String>, val onEdit: (Field) -> Unit) {
    @Composable
    fun Value(field: Field, modifier: Modifier = Modifier, color: Color = LocalContentColor.current,
        size: Int = 15, family: FontFamily? = null) {
        val text = display.getValue(field)
        Row(Modifier.clickable(onClickLabel = "修改${field.label}") { onEdit(field) }.then(modifier),
            verticalAlignment = Alignment.CenterVertically) {
            val label = Modifier.weight(1f, fill = false)
            if (field == Field.AMOUNT) {
                val style = LocalHomeStyle.current
                val font = if (style.font == AmountFont.SYSTEM) family else amountFont(style)
                ThemeAmount(text, LocalTextStyle.current.copy(color = color, textAlign = TextAlign.Center,
                    fontSize = size.sp, fontFamily = font, fontWeight = FontWeight.ExtraBold), label)
            } else {
                Text(text, label, textAlign = TextAlign.Center, color = color, fontSize = size.sp,
                    lineHeight = (size + 5).sp, fontFamily = family, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.width(6.dp))
            LineIcon(DetailIcon.Pen, 14.dp, color.copy(.64f))
        }
    }

    @Composable
    fun Direction() {
        val colors = MaterialTheme.colorScheme
        Surface(shape = CircleShape, color = colors.surface) {
            Value(Field.TYPE, Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                colors.primary, 13)
        }
    }

    @Composable
    fun Group(vararg fields: Field, layout: DetailLayout) {
        val ticket = layout == DetailLayout.RECEIPT
        val colors = MaterialTheme.colorScheme
        Surface(shape = if (ticket) RoundedCornerShape(0.dp) else MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
                fields.forEachIndexed { index, field ->
                    if (index > 0 && !ticket) HorizontalDivider(color = colors.outlineVariant.copy(.62f))
                    Row(Modifier.fillMaxWidth().heightIn(min = if (layout == DetailLayout.LIST) 52.dp else 48.dp)
                        .clickable(onClickLabel = "修改${field.label}") { onEdit(field) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (!ticket) {
                            val icon = when (field) {
                                Field.CHANNEL -> DetailIcon.Wallet
                                Field.DATE -> DetailIcon.Date
                                Field.TIME -> DetailIcon.Time
                                Field.ORDER -> DetailIcon.Hash
                                Field.NOTE -> DetailIcon.Note
                                else -> DetailIcon.Tag
                            }
                            LineIcon(icon, color = colors.primary)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(field.label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        Text(display.getValue(field), Modifier.weight(1f).padding(horizontal = 8.dp), textAlign = TextAlign.End,
                            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        LineIcon(DetailIcon.Pen, 14.dp, colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailFields.ListDetail(category: String) {
    val colors = MaterialTheme.colorScheme
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(shape = CircleShape, color = colors.primaryContainer) {
            Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                LineIcon(categoryIcon(category), 38.dp, colors.primary)
            }
        }
        Value(Field.MERCHANT, size = 17)
        Value(Field.AMOUNT, size = 40)
        Direction()
        Group(Field.CATEGORY, Field.CHANNEL, Field.DATE, Field.TIME, layout = DetailLayout.LIST)
        Group(Field.ORDER, Field.NOTE, layout = DetailLayout.LIST)
    }
}

@Composable
private fun DetailFields.QuickDetail(categories: List<String>, category: String, saving: Boolean, onCategory: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = colors.primaryContainer) {
        ThemeHighlight {
            Direction()
            Value(Field.AMOUNT, size = 36)
            Value(Field.MERCHANT)
        }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = !saving) { onEdit(Field.CATEGORY) }
        .padding(horizontal = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(Field.CATEGORY.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Text(display.getValue(Field.CATEGORY), Modifier.weight(1f).padding(horizontal = 8.dp),
            textAlign = TextAlign.End, style = MaterialTheme.typography.labelLarge, color = colors.primary)
        LineIcon(DetailIcon.Pen, 14.dp, colors.primary)
    }
    val shortcuts = remember(categories) {
        val preferred = defaultCategories.take(5).map { it.name }.filter { it in categories }
        (preferred + categories).distinct().take(5) + ""
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        shortcuts.chunked(3).forEach { group ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                group.forEach { name ->
                    val all = name.isEmpty()
                    val selected = !all && name == category
                    Surface(selected = selected, modifier = Modifier.weight(1f), enabled = !saving,
                        onClick = { if (all) onEdit(Field.CATEGORY) else onCategory(name) },
                        shape = RoundedCornerShape(14.dp),
                        border = if (selected) BorderStroke(1.dp, colors.primary) else null,
                        color = if (selected) colors.primaryContainer else colors.surface) {
                        Column(Modifier.heightIn(min = 56.dp).padding(5.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
                            LineIcon(if (all) DetailIcon.More else categoryIcon(name), 21.dp, colors.primary)
                            Text(if (all) "全部" else name, style = MaterialTheme.typography.labelMedium,
                                color = if (selected) colors.primary else colors.onSurface, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Group(Field.CHANNEL, Field.DATE, Field.TIME, Field.ORDER, Field.NOTE, layout = DetailLayout.QUICK)
}

@Composable
private fun DetailFields.ReceiptDetail() {
    val colors = MaterialTheme.colorScheme
    val appearance = LocalAppearance.current
    val art = if (appearance.useCustomTheme) null else appearance.skin.illustration
    Column(Modifier.fillMaxWidth().drawWithCache {
        val count = (size.width / 16.dp.toPx()).toInt().coerceAtLeast(1)
        val step = size.width / count
        // 让票边的缺口透出实际背景，包括插画和自定义背景图。
        val paper = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(Offset.Zero, size))
            repeat(count) { i ->
                val x = step * (i + .5f)
                addOval(Rect(Offset(x, 0f), step * .4f))
                addOval(Rect(Offset(x, size.height), step * .4f))
            }
        }
        onDrawWithContent {
            clipPath(paper) {
                drawRect(colors.surface)
                this@onDrawWithContent.drawContent()
            }
        }
    }.padding(vertical = 22.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            HorizontalDivider(Modifier.weight(1f))
            if (art != null) {
                Image(painterResource(art.title), null, Modifier.padding(start = 8.dp).size(36.dp))
            } else {
                ThemeMark()
            }
            Text("交易凭证", Modifier.padding(horizontal = 10.dp), color = colors.primary,
                style = MaterialTheme.typography.labelMedium, letterSpacing = 4.sp)
            if (art != null) {
                Image(painterResource(art.recent), null, Modifier.padding(end = 8.dp).size(36.dp))
            }
            HorizontalDivider(Modifier.weight(1f))
        }
        Value(Field.MERCHANT, Modifier.padding(horizontal = 14.dp), size = 19, family = FontFamily.Serif)
        Value(Field.AMOUNT, size = 36, family = FontFamily.Monospace)
        Direction()
        ReceiptDivider(Modifier.fillMaxWidth())
        Group(Field.CATEGORY, Field.CHANNEL, Field.DATE, Field.TIME, Field.NOTE, layout = DetailLayout.RECEIPT)
        ReceiptDivider(Modifier.fillMaxWidth())
        ReceiptBarcode(Modifier.fillMaxWidth(.68f).height(34.dp))
        Value(Field.ORDER, Modifier.padding(horizontal = 16.dp), size = 13, family = FontFamily.Monospace)
    }
}
