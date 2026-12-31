package com.friday.wimm.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale

private fun banner(skin: Skin, dark: Boolean) = when (skin) {
    Skin.PINE -> if (dark) Color(0xFF1A443F) else Color(0xFFC9E9DB)
    Skin.ORBIT -> if (dark) Color(0xFF352B68) else Color(0xFF292352)
    Skin.PUPPIES, Skin.SPONGE -> error("插画皮肤使用独立背景")
    Skin.TICKET -> if (dark) Color(0xFFEDB751) else Color(0xFFFFD066)
}

@Composable
fun SkinArt(skin: Skin, modifier: Modifier, bars: List<Long> = emptyList()) {
    val dark = LocalDark.current
    skin.illustration?.let { art ->
        Image(painterResource(if (dark) art.nightBanner else art.banner), null, modifier,
            contentScale = ContentScale.FillBounds)
        return
    }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(banner(skin, dark))
        when (skin) {
            Skin.PUPPIES, Skin.SPONGE -> Unit
            Skin.PINE -> {
                val sun = Offset(w * .76f, h * .29f)
                drawCircle(Color(0xFFFFE8AD), h * .15f, sun)
                if (dark) drawCircle(banner(skin, true), h * .135f, sun - Offset(.05f * h, .05f * h))
                val hills = if (dark) listOf(0xFF225650, 0xFF317369, 0xFF449884)
                    else listOf(0xFF99CDBA, 0xFF70B39D, 0xFF358774)
                hills.forEachIndexed { index, shade ->
                    val y = (.49f + index * .16f) * h
                    val hill = Path().apply {
                        moveTo(w * (.32f + .16f * index), h)
                        cubicTo(w * .6f, y, w * .66f, y + .35f * h, w, y - h * .16f)
                        lineTo(w, h)
                        close()
                    }
                    drawPath(hill, Color(shade))
                }
                for ((index, x) in listOf(.76f, .81f, .88f, .95f).withIndex()) {
                    val height = h * listOf(.14f, .24f, .39f, .28f)[index]
                    for (layer in 0..2) {
                        val y = h - height + height * .22f * layer
                        val half = height * (.13f + layer * .05f)
                        drawPath(Path().apply {
                            moveTo(w * x, y)
                            lineTo(w * x - half, y + height * .56f)
                            lineTo(w * x + half, y + height * .56f)
                            close()
                        }, Color(0xFF143F36))
                    }
                }
            }
            Skin.ORBIT -> {
                val top = (bars.maxOrNull() ?: 1).coerceAtLeast(1)
                val step = w / bars.size.coerceAtLeast(1)
                bars.forEachIndexed { i, value ->
                    val height = (h * .9f * value / top).coerceAtLeast(2.dp.toPx())
                    drawRoundRect(if (i == bars.lastIndex) Color(0xFFD1F89A) else Color(0xFF9081ED),
                        Offset(i * step + step * .1f, h - height), Size(step * .8f, height), CornerRadius(4.dp.toPx()))
                }
            }
            Skin.TICKET -> {
                val side = minOf(w * .25f, h * .52f)
                val left = w - side * 1.18f
                val top = h * .1f
                val ink = Color(0xFF392915)
                val receipt = Path().apply {
                    moveTo(left, top)
                    lineTo(left + side * .82f, top + side * .08f)
                    for (i in 8 downTo 0) lineTo(left + i * side * .1f, top + side * (1f - i % 2 * .1f))
                    close()
                }
                drawPath(receipt, Color(0xFFFFF9E7))
                drawPath(receipt, ink, style = Stroke(side * .03f))
                for (i in 0..3) drawLine(ink, Offset(left + side * (.11f + .16f*i), top + .2f*side),
                    Offset(left + side * (.2f + .16f*i), top + .2f*side), .04f*side)
                for (i in listOf(.25f, .55f)) drawCircle(ink, side * .035f, Offset(left + side*i, top + .43f*side))
                drawArc(ink, 15f, 150f, false, Offset(left + side * .26f, top + side * .48f),
                    Size(side * .29f, side * .21f), style = Stroke(side * .035f))
            }
        }
    }
}

@Composable
fun LedgerBanner(label: String, expense: Double, income: Double, count: Int, bars: List<Long>) {
    val style = LocalHomeStyle.current
    if (style.layout != BannerLayout.SKIN) {
        DesignedBanner(label, expense, income, count)
        return
    }
    val skin = LocalAppearance.current.skin
    val dark = LocalDark.current
    val ink = when (skin) {
        Skin.PUPPIES, Skin.SPONGE -> {
            IllustratedBanner(skin, requireNotNull(skin.illustration), label, expense, income, count)
            return
        }
        Skin.PINE -> if (dark) Color(0xFFE0F6ED) else Color(0xFF143832)
        Skin.ORBIT -> Color(0xFFF5F4FF)
        Skin.TICKET -> Color(0xFF392915)
    }
    val font = if (skin == Skin.TICKET && style.font == AmountFont.SYSTEM) FontFamily.Monospace else amountFont(style)
    val amount = { value: Double -> String.format(Locale.CHINA, "¥%,.2f", value) }
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape((style.radius ?: skin.radius).dp),
        shadowElevation = style.shadow.dp,
        color = banner(skin, dark), contentColor = ink) {
        Box {
            if (skin != Skin.ORBIT) SkinArt(skin, Modifier.matchParentSize())
            Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$label · $count 笔", style = MaterialTheme.typography.labelLarge)
                Text(amount(expense), fontWeight = FontWeight.Bold, fontFamily = font,
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.fillMaxWidth(if (skin == Skin.TICKET) .73f else 1f))
                if (skin == Skin.ORBIT) {
                    SkinArt(skin, Modifier.fillMaxWidth().height(54.dp), bars)
                    Text("今年各月支出 · 1 月至 ${bars.size} 月", style = MaterialTheme.typography.labelSmall)
                }
                if (skin == Skin.TICKET) HorizontalDivider(color = ink.copy(alpha = .32f))
                Row(Modifier.fillMaxWidth(if (skin == Skin.PINE) .78f else 1f)) {
                    listOf("收入" to income, "结余" to income - expense).forEach { (title, value) ->
                        Column(Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.labelMedium)
                            Text(amount(value), fontFamily = font, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
