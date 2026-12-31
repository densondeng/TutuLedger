package com.friday.wimm.ui.theme

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

enum class Skin(val title: String, val radius: Int) {
    PINE("松间", 20), ORBIT("星轨", 24), TICKET("票根", 9),
    PUPPIES("线条小狗", 22), SPONGE("海绵宝宝", 22)
}

enum class DetailLayout(val title: String, val skin: Skin) {
    LIST("A 松间清单", Skin.PINE), QUICK("B 快捷分类", Skin.ORBIT), RECEIPT("C 纸质小票", Skin.TICKET);

    companion object {
        fun fromName(name: String?) = entries.find { it.name == name } ?: QUICK
    }
}

enum class LedgerDisplayMode(val title: String) {
    SYSTEM("跟随系统"), LIGHT("白天"), DARK("黑夜")
}

class Appearance(context: Context) {
    private val prefs = context.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE)
    internal var design by mutableStateOf(
        prefs.getString("custom_theme", null)?.let { runCatching { ThemeDesign.restore(it) }.getOrNull() }
    )
        private set
    internal val customTheme get() = design?.colors
    internal var useCustomTheme by mutableStateOf(design != null && prefs.getBoolean("use_custom_theme", false))
        private set
    internal var simpleEffects by mutableStateOf(prefs.getBoolean("simple_effects", false))
        private set

    internal fun simplify(enabled: Boolean) {
        simpleEffects = enabled
        prefs.edit().putBoolean("simple_effects", enabled).apply()
    }

    internal fun library(): List<ThemeDesign> {
        val saved = prefs.getStringSet("theme_library", emptySet()).orEmpty().mapNotNull {
            runCatching { ThemeDesign.restore(it) }.getOrNull()
        }
        return (listOfNotNull(design) + saved).distinctBy { it.colors.name }
    }

    internal fun removeTheme(item: ThemeDesign) {
        require(item != design)
        val saved = prefs.getStringSet("theme_library", emptySet()).orEmpty()
        prefs.edit().putStringSet("theme_library", saved - item.localText()).apply()
    }

    internal fun applyTheme(theme: ThemeDesign?) {
        val edit = prefs.edit()
        if (theme != null) {
            val saved = prefs.getStringSet("theme_library", emptySet()).orEmpty().toMutableSet()
            design?.let { saved.add(it.localText()) }
            val text = theme.localText()
            val prefix = text.substringBefore("\nlight.") + "\n"
            saved.removeAll { it.startsWith(prefix) }
            saved.add(text)
            edit.putString("custom_theme", text).putStringSet("theme_library", saved)
            design = theme
        }
        useCustomTheme = theme != null
        edit.putBoolean("use_custom_theme", useCustomTheme).apply()
    }

    var skin by mutableStateOf(Skin.entries.find { it.name == prefs.getString("skin", null) } ?: Skin.PINE)
        private set
    var mode by mutableStateOf(LedgerDisplayMode.entries.find { it.name == prefs.getString("mode", null) } ?: LedgerDisplayMode.SYSTEM)
        private set

    var detailLayout by mutableStateOf(DetailLayout.fromName(prefs.getString("detail_layout", null)))
        private set

    fun select(skin: Skin = this.skin, mode: LedgerDisplayMode = this.mode, detailLayout: DetailLayout = this.detailLayout) {
        this.skin = skin
        this.mode = mode
        this.detailLayout = detailLayout
        prefs.edit().putString("skin", skin.name).putString("mode", mode.name)
            .putString("detail_layout", detailLayout.name).apply()
    }
}

val LocalAppearance = staticCompositionLocalOf<Appearance> { error("缺少外观设置") }
val LocalDark = compositionLocalOf { false }

internal fun palette(skin: Skin, dark: Boolean): ColorScheme {
    val values = when (skin) {
        Skin.PINE -> if (dark) listOf(0xFF0D1D1C, 0xFF172D2B, 0xFFE0F6ED, 0xFF8AE2C7, 0xFF23453C)
            else listOf(0xFFF2F6F4, 0xFFFFFFFF, 0xFF143832, 0xFF0D7663, 0xFFD9EEE6)
        Skin.ORBIT -> if (dark) listOf(0xFF141421, 0xFF212037, 0xFFF2EFFF, 0xFFB8ADFF, 0xFF3A335E)
            else listOf(0xFFF4F4FC, 0xFFFFFFFF, 0xFF211E40, 0xFF5A49CD, 0xFFE5E1FF)
        Skin.TICKET -> if (dark) listOf(0xFF201E1C, 0xFF2E2A26, 0xFFFBF0DC, 0xFFFFB277, 0xFF4B3927)
            else listOf(0xFFFBF5E9, 0xFFFFFDF7, 0xFF332A23, 0xFFA04323, 0xFFF8DFB1)
        Skin.PUPPIES -> if (dark) listOf(0xFF102946, 0xFF1C3858, 0xFFE5F3FF, 0xFF90C8FF, 0xFF325179)
            else listOf(0xFFE3F4FF, 0xFFFFFFFF, 0xFF234568, 0xFF225F95, 0xFFB6DFFF)
        Skin.SPONGE -> if (dark) listOf(0xFF2B2421, 0xFF43362C, 0xFFFFF2CA, 0xFFE6BD67, 0xFF634D33)
            else listOf(0xFFFFF6DA, 0xFFFFFDF6, 0xFF453323, 0xFF894C1D, 0xFFF4D786)
    }.map { Color(it) }
    return scheme(dark, values)
}

internal fun CustomTheme.previewColors(skin: Skin, dark: Boolean): ColorScheme {
    val values = if (dark) this.dark else light
    return scheme(dark, ThemeRole.entries.map { values[it]?.themeColor() ?: return palette(skin, dark) }, true)
}

private fun scheme(dark: Boolean, colors: List<Color>, custom: Boolean = false): ColorScheme {
    val (bg, paper, ink, accent, tint) = colors
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = accent, onPrimary = paper, primaryContainer = tint, onPrimaryContainer = ink,
        secondary = accent, onSecondary = paper, secondaryContainer = tint, onSecondaryContainer = ink,
        tertiary = accent, onTertiary = paper, tertiaryContainer = tint, onTertiaryContainer = ink,
        background = bg, onBackground = ink, surface = paper, onSurface = ink,
        surfaceVariant = androidx.compose.ui.graphics.lerp(paper, tint, .18f), onSurfaceVariant = if (custom) ink else androidx.compose.ui.graphics.lerp(ink, paper, .27f),
        surfaceContainer = paper, surfaceContainerLow = paper, surfaceContainerHigh = paper,
        surfaceContainerHighest = paper, surfaceContainerLowest = bg, surfaceTint = accent,
        outlineVariant = androidx.compose.ui.graphics.lerp(ink, paper, .82f)
    )
}

@Composable
fun WhereIsMyMoneyTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val appearance = remember { Appearance(context.applicationContext) }
    val dark = when (appearance.mode) {
        LedgerDisplayMode.SYSTEM -> isSystemInDarkTheme()
        LedgerDisplayMode.LIGHT -> false
        LedgerDisplayMode.DARK -> true
    }
    val view = LocalView.current
    if (context is Activity && !view.isInEditMode) {
        SideEffect {
            val bars = WindowCompat.getInsetsController(context.window, view)
            bars.isAppearanceLightStatusBars = !dark
            bars.isAppearanceLightNavigationBars = !dark
        }
    }
    val skin = appearance.skin
    val custom = if (appearance.useCustomTheme) appearance.customTheme else null
    val style = if (appearance.useCustomTheme) appearance.design?.home else null
    val home = remember(style, appearance.simpleEffects) {
        val selected = style ?: HomeStyle()
        if (appearance.simpleEffects) selected.copy(shadow = 0, gradient = false, opacity = 100,
            assets = selected.assets.filterKeys { it == Artwork.FONT }) else selected
    }
    val shape = RoundedCornerShape(skin.radius.dp)
    CompositionLocalProvider(LocalAppearance provides appearance, LocalDark provides dark, LocalHomeStyle provides home) {
        MaterialTheme(
            colorScheme = remember(skin, dark, custom) { custom?.previewColors(skin, dark) ?: palette(skin, dark) },
            shapes = Shapes(medium = shape, large = shape),
            typography = Typography,
            content = content
        )
    }
}
