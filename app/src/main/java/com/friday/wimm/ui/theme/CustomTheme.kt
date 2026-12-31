package com.friday.wimm.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import java.io.InputStream
import java.io.Serializable

internal enum class ThemeRole(val key: String, val title: String) {
    BACKGROUND("background", "背景"), SURFACE("surface", "卡片"), TEXT("text", "正文"),
    PRIMARY("primary", "主色"), TINT("tint", "底色")
}

private val hex = Regex("#[0-9A-Fa-f]{6}")
private const val header = "WIMM-THEME 1"
private const val maxBytes = 8192

internal fun String.themeColor(): Color? =
    if (hex.matches(this)) Color(0xff000000L + drop(1).toLong(16)) else null

internal data class CustomTheme(
    val name: String,
    val light: Map<ThemeRole, String>,
    val dark: Map<ThemeRole, String>
) : Serializable {
    fun problem(): String? {
        if (name.length !in 1..24 || name.isBlank() || name.any { it.isISOControl() || it.category == CharCategory.FORMAT })
            return "名称需为 1 到 24 个可见字符"
        for (night in listOf(false, true)) {
            val mode = if (night) "黑夜" else "白天"
            val values = if (night) dark else light
            val brightness = ThemeRole.entries.associateWith { role ->
                val title = role.title
                values[role]?.themeColor()?.luminance() ?: return "$mode · $title 请使用 # 加六位色值"
            }
            for (base in listOf(ThemeRole.BACKGROUND, ThemeRole.SURFACE, ThemeRole.TINT)) {
                val bg = brightness.getValue(base)
                val label = mode + " · " + base.title
                if (base != ThemeRole.TINT && (bg < .18f) != night)
                    return "$label 请选" + if (night) "深色" else "浅色"
                for (role in listOf(ThemeRole.TEXT, ThemeRole.PRIMARY)) {
                    val fg = brightness.getValue(role)
                    val ratio = (maxOf(bg, fg) + .05f) / (minOf(bg, fg) + .05f)
                    val minimum = if (role == ThemeRole.PRIMARY && base == ThemeRole.TINT) 3f else 4.5f
                    if (ratio < minimum) return label + "与" + role.title + "对比不足，请拉开明暗差距"
                }
            }
        }
        return null
    }

    fun encode(): String {
        problem()?.let { throw IllegalArgumentException(it) }
        return buildString {
            appendLine(header)
            appendLine("name=$name")
            for ((mode, values) in listOf("light" to light, "dark" to dark)) {
                for (role in ThemeRole.entries) {
                    appendLine(mode + "." + role.key + "=" + values.getValue(role))
                }
            }
        }
    }

    companion object {
        fun fromSkin(skin: Skin): CustomTheme {
            fun colors(dark: Boolean) = with(palette(skin, dark)) {
                mapOf(ThemeRole.BACKGROUND to background, ThemeRole.SURFACE to surface,
                    ThemeRole.TEXT to onSurface, ThemeRole.PRIMARY to primary, ThemeRole.TINT to primaryContainer)
                    .mapValues { "#%06X".format(it.value.toArgb() and 0xffffff) }
            }
            return CustomTheme("我的" + skin.title, colors(false), colors(true))
        }

        fun read(input: InputStream): CustomTheme {
            val bytes = ByteArray(maxBytes + 1)
            var count = 0
            while (count < bytes.size) {
                val n = input.read(bytes, count, bytes.size - count)
                if (n < 0) break
                require(n > 0) { "文件读取中断" }
                count += n
            }
            require(count <= maxBytes) { "主题文件不能超过 8 KB" }
            val content = bytes.decodeToString(0, count, throwOnInvalidSequence = true)
            val lines = content.removePrefix("\uFEFF").lines()
            require(lines.first() == header) { "请选择图图记账本第 1 版主题文件" }
            val fields = mutableMapOf<String, String>()
            for (line in lines.drop(1).filter { it.isNotBlank() }) {
                val key = line.substringBefore('=')
                require('=' in line && fields.put(key, line.substringAfter('=')) == null) { "主题有重复项或格式错误" }
            }
            fun take(key: String) = requireNotNull(fields.remove(key)) { "主题缺少 $key" }
            fun colors(mode: String) = ThemeRole.entries.associateWith { take(mode + "." + it.key) }
            val theme = CustomTheme(take("name"), colors("light"), colors("dark"))
            require(fields.isEmpty()) { "主题包含无法识别的内容" }
            theme.problem()?.let { throw IllegalArgumentException(it) }
            return theme
        }
    }
}
