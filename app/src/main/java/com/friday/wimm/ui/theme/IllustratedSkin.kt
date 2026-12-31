package com.friday.wimm.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.friday.wimm.R
import java.util.Locale

internal data class IllustratedSkin(
    val banner: Int, val nightBanner: Int, val page: Int, val nightPage: Int,
    val action: Int, val title: Int, val recent: Int,
    val ink: Color, val edge: Color, val nightEdge: Color
)

private val puppies = IllustratedSkin(
    R.drawable.dog_banner, R.drawable.dog_banner_night, R.drawable.dog_coast, R.drawable.dog_coast_night,
    R.drawable.dog_action, R.drawable.dog_title, R.drawable.dog_recent,
    Color(0xFF16395D), Color(0xFF386795), Color(0xFF86B8E6)
)
private val sponge = IllustratedSkin(
    R.drawable.sea_banner, R.drawable.sea_banner_night, R.drawable.sea_coast, R.drawable.sea_coast_night,
    R.drawable.sea_action, R.drawable.sea_title, R.drawable.sea_recent,
    Color(0xFF402C1B), Color(0xFF64412C), Color(0xFF6ACAE2)
)

internal val Skin.illustration: IllustratedSkin?
    get() = when (this) {
        Skin.PUPPIES -> puppies
        Skin.SPONGE -> sponge
        else -> null
    }

@Composable
internal fun IllustratedBanner(
    skin: Skin, art: IllustratedSkin, label: String, expense: Double, income: Double, count: Int
) {
    val dark = LocalDark.current
    val style = LocalHomeStyle.current
    val font = amountFont(style)
    val amounts = remember(expense, income) {
        listOf(expense, income, income - expense).map { String.format(Locale.CHINA, "¥%,.2f", it) }
    }
    val ink = if (dark) Color(0xFFF6FAFF) else art.ink
    val edge = if (dark) art.nightEdge else art.edge
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape((style.radius ?: skin.radius).dp),
        border = BorderStroke(2.dp, edge), shadowElevation = style.shadow.dp) {
        BoxWithConstraints {
            // Keep text live. The figures occupy the lower right of the illustration.
            val scale = LocalDensity.current.fontScale
            val stacked = maxWidth.value / scale < 328 || amounts.any { it.length > 10 } ||
                count > 9999 || style.font != AmountFont.SYSTEM
            Column {
                SkinArt(skin, Modifier.fillMaxWidth().aspectRatio(348f / 192f))
                if (stacked) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("$label · $count 笔", style = MaterialTheme.typography.labelLarge)
                        Text(amounts[0], fontFamily = font, fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.headlineSmall)
                        Text("收入 " + amounts[1], fontFamily = font)
                        Text("结余 " + amounts[2], fontFamily = font)
                    }
                }
            }
            if (!stacked) {
                Column(Modifier.padding(start = 14.dp, top = 14.dp)) {
                    Text("$label · $count 笔", color = ink, fontSize = 13.sp,
                        lineHeight = 18.sp, fontWeight = FontWeight.Bold)
                    Text(amounts[0], color = ink, fontWeight = FontWeight.Bold,
                        fontSize = if (amounts[0].length > 9) 23.sp else 27.sp, lineHeight = 34.sp)
                    Spacer(Modifier.height(8.dp))
                    val dog = skin == Skin.PUPPIES
                    Surface(shape = RoundedCornerShape(14.dp),
                        color = if (dog) {
                            if (dark) Color(0xFF1C3858) else Color.White
                        } else Color.Transparent,
                        contentColor = ink) {
                        Column(Modifier.padding(horizontal = if (dog) 6.dp else 0.dp, vertical = 5.dp)) {
                            listOf("收入", "结余").forEachIndexed { i, title ->
                                Row(Modifier.width((94 * scale).dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(title, fontSize = 11.sp, lineHeight = 21.sp)
                                    Text(amounts[i + 1], fontSize = if (amounts[i + 1].length > 9) 11.sp else 12.sp,
                                        lineHeight = 21.sp, fontWeight = FontWeight.Bold)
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
internal fun RecordButton(art: IllustratedSkin?, onClick: () -> Unit) {
    val label: @Composable RowScope.() -> Unit = {
        Icon(Icons.Default.Add, contentDescription = null)
        Spacer(Modifier.width(6.dp))
        Text("记一笔")
    }
    if (art == null) {
        Button(onClick = onClick, modifier = Modifier.fillMaxWidth(), content = label)
    } else {
        Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(50),
            border = BorderStroke(1.5.dp, art.ink), contentColor = art.ink) {
            Box(contentAlignment = Alignment.Center) {
                Image(painterResource(art.action), null, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, content = label)
            }
        }
    }
}
