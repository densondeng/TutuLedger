package com.friday.wimm.ui.transaction

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal enum class DetailIcon(data: String) {
    Food("M2 12h20a10 10 0 0 1-20 0Zm6 9h8M6 9c3-2-2-3 1-6m4 6c3-2-2-3 1-6m4 6c3-2-2-3 1-6"),
    Car("M5 10l2-6h10l2 6M3 11l2-1h14l2 1v7H3Zm3 7v2m12-2v2M6 14h2m8 0h2"),
    Home("M2 11 12 3l10 8m-17-2v12h5v-7h4v7h5V9"),
    Bag("M4 8h16l1 13H3L4 8Zm4 2V6a4 4 0 1 1 8 0v4"),
    Building("M3 21h18M5 21V4h10v17m0-12h4v12M8 8h1m3 0h-1M8 12h1m3 0h-1M8 16h1m3 0h-1"),
    More("M4 12h1m6 0h1m6 0h1"),
    Date("M4 5h16v16H4ZM8 3v4m8-4v4M4 10h16m-12 4h2m4 0h2m-8 3h2"),
    Time("M12 7v6l4 2m5-3a9 9 0 1 1-18 0 9 9 0 1 1 18 0"),
    Wallet("M4 6h16v14H4a2 2 0 0 1-2-2V6l14-3v3m4 5h-6v4h6"),
    Hash("M10 3 6 21M18 3l-4 18M4 9h17M3 15h17"),
    Note("M5 3h14v13l-5 5H5Zm9 18v-5h5M8 8h8m-8 4h5"),
    Tag("M3 3h10l9 9-10 10-9-9ZM8 7a1 1 0 1 1 0 2 1 1 0 1 1 0-2"),
    Pen("M4 20l4-1 12-12-3-3L5 16l-1 4Zm10-13 3 3"),
    Back("M14 5l-7 7 7 7"),
    Trash("M4 6h16M9 6V3h6v3M6 6l1 15h10l1-15M10 10v7m4-7v7");

    val path = PathParser().parsePathString(data).toPath()
}

internal fun categoryIcon(name: String) = when (name) {
    "食品" -> DetailIcon.Food
    "交通" -> DetailIcon.Car
    "房租" -> DetailIcon.Home
    "日常用品" -> DetailIcon.Bag
    "物业" -> DetailIcon.Building
    else -> DetailIcon.Tag
}

@Composable
internal fun LineIcon(icon: DetailIcon, width: Dp = 18.dp, color: Color = LocalContentColor.current) {
    Canvas(Modifier.size(width)) {
        scale(size.width / 24, pivot = Offset.Zero) {
            drawPath(icon.path, color, style = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun OrbitArt(modifier: Modifier) {
    Canvas(modifier) {
        val line = Color.White.copy(.24f)
        val stroke = Stroke(1.dp.toPx())
        rotate(-38f) {
            for ((rx, ry) in listOf(100 to 37, 109 to 51, 81 to 26, 52 to 52, 45 to 45)) {
                val radius = Offset(rx.dp.toPx(), ry.dp.toPx())
                drawOval(line, center - radius, Size(2 * radius.x, 2 * radius.y), style = stroke)
            }
            drawCircle(Color.White.copy(.55f), 5.dp.toPx(), center - Offset(56.dp.toPx(), 30.dp.toPx()))
        }
        val star = center - Offset(15.dp.toPx(), 62.dp.toPx())
        val ray = 7.dp.toPx()
        drawLine(line, star - Offset(0f, ray), star + Offset(0f, ray), 2.dp.toPx())
        drawLine(line, star - Offset(ray, 0f), star + Offset(ray, 0f), 2.dp.toPx())
    }
}

@Composable
internal fun ReceiptDivider(modifier: Modifier) {
    val color = LocalContentColor.current.copy(.45f)
    Canvas(modifier) {
        drawLine(color, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
    }
}

@Composable
internal fun ReceiptBarcode(modifier: Modifier) {
    val ink = LocalContentColor.current.copy(.78f)
    Canvas(modifier) {
        // Decorative bars only, independent of the order number.
        val bars = listOf(2, 1, 4, 1, 1, 3, 2, 1, 2, 3, 1, 1, 4, 2, 1, 2, 1, 3, 2, 4, 1)
        val unit = size.width / ((bars.sum() + bars.size * 2) * 3)
        var x = 0f
        repeat(3) {
            for (width in bars) {
                drawRect(ink, Offset(x, 0f), Size(width * unit, size.height))
                x += (width + 2) * unit
            }
        }
    }
}
