package com.friday.wimm.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ThemePage(content: @Composable () -> Unit) {
    val appearance = LocalAppearance.current
    val colors = MaterialTheme.colorScheme
    val skin = appearance.skin
    val art = skin.illustration
    Surface(Modifier.fillMaxSize(), color = colors.background, contentColor = colors.onBackground) {
        Box {
            when {
                appearance.useCustomTheme -> CustomBackdrop(Modifier.matchParentSize())
                art != null -> Image(painterResource(if (LocalDark.current) art.nightPage else art.page),
                    null, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
                skin == Skin.PINE -> {
                    Box(Modifier.fillMaxWidth().heightIn(max = 270.dp).aspectRatio(1.85f).alpha(.39f)) {
                        SkinArt(skin, Modifier.matchParentSize())
                        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                            0f to Color.Transparent, .72f to Color.Transparent, 1f to colors.background)))
                    }
                }
                skin == Skin.TICKET -> Canvas(Modifier.matchParentSize()) {
                    val step = 18.dp.toPx()
                    val ink = colors.primary.copy(alpha = .16f)
                    for (i in 0..(size.height / step).toInt()) {
                        val y = (i + .5f) * step
                        drawCircle(ink, 2.dp.toPx(), Offset(6.dp.toPx(), y))
                        drawCircle(ink, 2.dp.toPx(), Offset(size.width - 6.dp.toPx(), y))
                    }
                }
            }
            content()
        }
    }
}

@Composable
internal fun ThemeMark() {
    val appearance = LocalAppearance.current
    if (appearance.useCustomTheme && appearance.simpleEffects) return
    val skin = appearance.skin
    val art = skin.illustration
    val style = LocalHomeStyle.current
    val image = themeImage(style.assets[Artwork.card(LocalDark.current)])
    val modifier = Modifier.size(32.dp)
    when {
        image != null -> Image(image, null, modifier.clip(CircleShape), contentScale = ContentScale.Crop)
        art != null -> Image(painterResource(art.title), null, modifier)
        else -> Box(modifier.clip(CircleShape)) {
            SkinArt(skin, Modifier.fillMaxHeight().wrapContentWidth(Alignment.End, unbounded = true).width(66.dp))
        }
    }
    Spacer(Modifier.width(8.dp))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThemeTopBar(
    title: @Composable () -> Unit, navigationIcon: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit = {}
) {
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ThemeMark()
                title()
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
        navigationIcon = navigationIcon,
        actions = actions
    )
}

@Composable
internal fun ThemeHighlight(content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val style = LocalHomeStyle.current
    val appearance = LocalAppearance.current
    val skin = appearance.skin
    val image = themeImage(style.assets[Artwork.card(LocalDark.current)])
    val showSkinArt = style.layout == BannerLayout.SKIN &&
        (!appearance.useCustomTheme || !appearance.simpleEffects)
    val illustrated = image != null || showSkinArt
    Box(Modifier.fillMaxWidth().background(colors.primaryContainer)) {
        if (illustrated) {
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                if (image != null) {
                    Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    SkinArt(skin, Modifier.fillMaxHeight().aspectRatio(348f / 192f, matchHeightConstraintsFirst = true))
                }
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                    0f to colors.primaryContainer, .55f to colors.primaryContainer, .76f to Color.Transparent)))
            }
        }
        Column(Modifier.fillMaxWidth(if (illustrated) .62f else 1f).padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

@Composable
internal fun ThemeAmount(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val width = measurer.measure(text, style, softWrap = false).size.width.coerceAtLeast(1)
        val scale = (constraints.maxWidth.toFloat() / width).coerceAtMost(1f)
        val size = (style.fontSize.value * scale).coerceAtLeast(16f)
        Text(text, style = style, fontSize = size.sp, lineHeight = (size + 5).sp)
    }
}
