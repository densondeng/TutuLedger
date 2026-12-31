package com.friday.wimm.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.friday.wimm.ui.theme.*

@Composable
internal fun DetailLayoutPicker() {
    val appearance = LocalAppearance.current
    val dark = LocalDark.current
    Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DetailLayout.entries.forEach { layout ->
            val selected = layout == appearance.detailLayout
            val colors = remember(layout, dark) { palette(layout.skin, dark) }
            val border = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            Surface(
                modifier = Modifier.weight(1f).selectable(selected, role = Role.RadioButton,
                    onClick = { appearance.select(detailLayout = layout) }),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(if (selected) 2.dp else 1.dp, border)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box {
                        Canvas(Modifier.fillMaxWidth().height(68.dp)) {
                            drawRect(colors.background)
                            val scale = minOf(size.width / 88, size.height / 68)
                            withTransform({
                                translate(center.x - 44 * scale, center.y - 34 * scale)
                                scale(scale, scale, Offset.Zero)
                            }) {
                                val ink = colors.onSurface.copy(alpha = .68f)
                                when (layout) {
                                    DetailLayout.LIST -> {
                                        drawCircle(colors.primaryContainer, 9f, Offset(44f, 14f))
                                        drawCircle(colors.primary, 4f, Offset(44f, 14f))
                                        drawRoundRect(ink, Offset(30f, 26f), Size(28f, 4f), CornerRadius(2f))
                                        repeat(2) { i ->
                                            drawRoundRect(colors.surface, Offset(14f, 35f + i * 15), Size(60f, 12f), CornerRadius(4f))
                                            drawCircle(colors.primary, 2f, Offset(21f, 41f + i * 15))
                                            drawRect(ink, Offset(49f, 40f + i * 15), Size(18f, 2f))
                                        }
                                    }
                                    DetailLayout.QUICK -> {
                                        drawRoundRect(Color(0xff5a49cd), Offset(14f, 7f), Size(60f, 24f), CornerRadius(6f))
                                        drawCircle(Color.White.copy(alpha = .18f), 9f, Offset(61f, 19f))
                                        drawRect(Color.White, Offset(20f, 17f), Size(22f, 4f))
                                        repeat(6) { i ->
                                            val pos = Offset(14f + i % 3 * 21, 35f + i / 3 * 14)
                                            drawRoundRect(if (i == 0) colors.primaryContainer else colors.surface,
                                                pos, Size(18f, 12f), CornerRadius(3f))
                                            drawCircle(colors.primary, 2f, pos + Offset(9f, 6f))
                                        }
                                    }
                                    DetailLayout.RECEIPT -> {
                                        drawRect(colors.surface, Offset(20f, 5f), Size(48f, 58f))
                                        repeat(8) { i ->
                                            drawCircle(colors.background, 2.5f, Offset(23f + 6 * i, 5f))
                                            drawCircle(colors.background, 2.5f, Offset(23f + 6 * i, 63f))
                                        }
                                        drawRect(colors.primary, Offset(32f, 15f), Size(24f, 4f))
                                        repeat(3) { drawRect(ink, Offset(27f, 26f + it * 7), Size(34f, 1f)) }
                                        repeat(12) { drawRect(ink, Offset(27f + it * 3, 48f), Size(1f + it % 2, 7f)) }
                                    }
                                }
                            }
                        }
                        if (selected) Icon(Icons.Default.Check, "已选",
                            Modifier.align(Alignment.TopEnd).padding(4.dp).size(16.dp), tint = border)
                    }
                    Text(layout.title, Modifier.padding(vertical = 9.dp), style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
