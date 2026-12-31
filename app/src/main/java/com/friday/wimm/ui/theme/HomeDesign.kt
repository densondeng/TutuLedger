package com.friday.wimm.ui.theme

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.Locale

internal val LocalHomeStyle = compositionLocalOf { HomeStyle() }

@Composable
internal fun HomeBackdrop(modifier: Modifier) {
    val style = LocalHomeStyle.current
    val image = themeImage(style.assets[Artwork.page(LocalDark.current)]) ?: return
    Image(image, null, modifier, contentScale = ContentScale.Crop, alpha = .26f)
}

@Composable
internal fun DesignedBanner(label: String, expense: Double, income: Double, count: Int) {
    val style = LocalHomeStyle.current
    val palette = MaterialTheme.colorScheme
    val skin = LocalAppearance.current.skin
    val image = themeImage(style.assets[Artwork.card(LocalDark.current)])
    val center = style.layout == BannerLayout.CENTER
    val balanceFirst = style.layout == BannerLayout.BALANCE
    val type = amountFont(style)
    val amounts = remember(expense, income) {
        listOf(expense, income, income - expense).map { String.format(Locale.CHINA, "¥%,.2f", it) }
    }
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape((style.radius ?: skin.radius).dp),
        shadowElevation = style.shadow.dp, color = palette.primaryContainer.copy(alpha = style.opacity / 100f),
        contentColor = palette.onPrimaryContainer) {
        Box {
            if (style.gradient) {
                Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(
                    palette.surface.copy(alpha = style.opacity / 100f), palette.primaryContainer.copy(alpha = 0f)))))
            }
            if (image != null) Image(image, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alpha = .27f)
            Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
                val title = if (balanceFirst) label.replace("支出", "结余") else label
                Text("$title · $count 笔", style = MaterialTheme.typography.labelLarge)
                Text(amounts[if (balanceFirst) 2 else 0], fontWeight = FontWeight.Bold, fontFamily = type,
                    style = MaterialTheme.typography.headlineMedium)
                if (balanceFirst) HorizontalDivider()
                Row(Modifier.fillMaxWidth()) {
                    listOf("收入" to 1, if (balanceFirst) "支出" to 0 else "结余" to 2).forEach { (name, index) ->
                        Column(Modifier.weight(1f), horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
                            Text(name, style = MaterialTheme.typography.labelMedium)
                            Text(amounts[index], fontFamily = type, fontWeight = FontWeight.SemiBold,
                                textAlign = if (center) TextAlign.Center else TextAlign.Start)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun HomeFeed(content: LazyListScope.() -> Unit) {
    Box(Modifier.fillMaxSize()) {
        val appearance = LocalAppearance.current
        val art = appearance.skin.illustration
        if (art != null && !appearance.useCustomTheme) {
            val page = if (LocalDark.current) art.nightPage else art.page
            Image(painterResource(page), null, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
        } else {
            HomeBackdrop(Modifier.matchParentSize())
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(LocalHomeStyle.current.spacing.dp),
            content = content
        )
    }
}
