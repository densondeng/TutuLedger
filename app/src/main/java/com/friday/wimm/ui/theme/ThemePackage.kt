package com.friday.wimm.ui.theme

import java.io.*
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal enum class BannerLayout(val title: String) {
    SKIN("皮肤插画"), LEDGER("左对齐"), CENTER("居中"), BALANCE("结余优先")
}

internal enum class AmountFont(val title: String) {
    SYSTEM("默认"), SERIF("衬线"), MONO("等宽"), CUSTOM("本地字体")
}

internal enum class Artwork(val file: String, val title: String) {
    LIGHT_PAGE("light-page.webp", "白天背景"), DARK_PAGE("dark-page.webp", "黑夜背景"),
    LIGHT_CARD("light-card.webp", "白天卡片"), DARK_CARD("dark-card.webp", "黑夜卡片"),
    FONT("amount.ttf", "金额字体");

    companion object {
        fun page(dark: Boolean) = if (dark) DARK_PAGE else LIGHT_PAGE
        fun card(dark: Boolean) = if (dark) DARK_CARD else LIGHT_CARD
    }
}

private val assetId = Regex("[0-9a-f]{64}")

internal data class HomeStyle(
    val layout: BannerLayout = BannerLayout.SKIN,
    val detailLayout: DetailLayout? = null,
    val font: AmountFont = AmountFont.SYSTEM,
    val radius: Int? = null,
    val shadow: Int = 0,
    val opacity: Int = 100,
    val gradient: Boolean = false,
    val spacing: Int = 12,
    val compact: Boolean = false,
    val statsFirst: Boolean = false,
    val showStats: Boolean = true,
    val showBanner: Boolean = true,
    val assets: Map<Artwork, String> = emptyMap()
) : Serializable {
    init {
        require((radius == null || radius in 0..36) && shadow in 0..12 && opacity in 50..100 && spacing in 4..24) {
            "圆角、阴影、不透明度或间距超出范围"
        }
        require(assets.values.all { assetId.matches(it) }) { "素材编号无效" }
    }

    fun settings(local: Boolean): String = buildString {
        appendLine("WIMM-STYLE 2")
        appendLine("layout=$layout")
        if (detailLayout != null) appendLine("detailLayout=$detailLayout")
        appendLine("font=$font")
        if (radius != null) appendLine("radius=$radius")
        appendLine("shadow=$shadow")
        appendLine("opacity=$opacity")
        appendLine("gradient=$gradient")
        appendLine("spacing=$spacing")
        appendLine("compact=$compact")
        appendLine("statsFirst=$statsFirst")
        appendLine("showStats=$showStats")
        appendLine("showBanner=$showBanner")
        if (local) assets.forEach { (slot, id) -> appendLine(slot.file + "=" + id) }
    }

    companion object {
        fun parse(text: String, local: Boolean): HomeStyle {
            val lines = text.lines()
            require(lines.first() == "WIMM-STYLE 2") { "不支持此版本的主题布局" }
            val fields = mutableMapOf<String, String>()
            for (line in lines.drop(1).filter { it.isNotBlank() }) {
                require('=' in line && fields.put(line.substringBefore('='), line.substringAfter('=')) == null) {
                    "布局有重复项或格式错误"
                }
            }
            val assets = mutableMapOf<Artwork, String>()
            if (local) Artwork.entries.forEach { slot -> fields.remove(slot.file)?.let { assets[slot] = it } }
            val style = try {
                HomeStyle(
                    layout = BannerLayout.valueOf(fields.remove("layout") ?: "SKIN"),
                    detailLayout = fields.remove("detailLayout")?.let { DetailLayout.valueOf(it) },
                    font = AmountFont.valueOf(fields.remove("font") ?: "SYSTEM"),
                    radius = fields.remove("radius")?.toInt(),
                    shadow = fields.remove("shadow")?.toInt() ?: 0,
                    opacity = fields.remove("opacity")?.toInt() ?: 100,
                    gradient = fields.remove("gradient")?.toBooleanStrict() ?: false,
                    spacing = fields.remove("spacing")?.toInt() ?: 12,
                    compact = fields.remove("compact")?.toBooleanStrict() ?: false,
                    statsFirst = fields.remove("statsFirst")?.toBooleanStrict() ?: false,
                    showStats = fields.remove("showStats")?.toBooleanStrict() ?: true,
                    showBanner = fields.remove("showBanner")?.toBooleanStrict() ?: true,
                    assets = assets
                )
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException("主题布局参数无效，请检查模板和数值范围", e)
            }
            require(fields.isEmpty()) { "主题包含未知布局选项" }
            return style
        }
    }
}

internal data class ThemeDesign(val colors: CustomTheme, val home: HomeStyle = HomeStyle()) : Serializable {
    fun localText() = colors.encode() + home.settings(local = true)

    companion object {
        fun restore(text: String): ThemeDesign {
            val separator = "\nWIMM-STYLE "
            val colors = CustomTheme.read(text.substringBefore(separator).byteInputStream())
            return if (separator in text) ThemeDesign(colors, HomeStyle.parse("WIMM-STYLE " + text.substringAfter(separator), true))
                else ThemeDesign(colors)
        }
    }
}

internal fun InputStream.readLimited(limit: Int): ByteArray {
    val buffer = ByteArray(8192)
    val output = ByteArrayOutputStream()
    while (true) {
        val n = read(buffer)
        if (n < 0) return output.toByteArray()
        require(n > 0 && output.size() + n <= limit) { "文件过大或读取中断" }
        output.write(buffer, 0, n)
    }
}

internal object ThemePackage {
    private const val COLORS = "colors.txt"
    private const val STYLE = "style.txt"
    const val MAX_ASSET = 4 * 1024 * 1024

    fun read(source: InputStream, prepare: (Artwork, ByteArray) -> String): ThemeDesign {
        val input = source.buffered()
        input.mark(2)
        val archive = input.read() == 80 && input.read() == 75
        input.reset()
        if (!archive) return ThemeDesign(CustomTheme.read(input))

        val names = mutableSetOf<String>()
        var colors: CustomTheme? = null
        var style: HomeStyle? = null
        val assets = mutableMapOf<Artwork, String>()
        ZipInputStream(input).use { zip ->
            while (true) {
                val name = zip.nextEntry?.name ?: break
                require(names.add(name)) { "主题包存在重复文件" }
                when (name) {
                    COLORS -> colors = CustomTheme.read(zip)
                    STYLE -> style = HomeStyle.parse(zip.readLimited(4096).decodeToString(throwOnInvalidSequence = true), false)
                    else -> {
                        val slot = requireNotNull(Artwork.entries.find { it.file == name }) { "主题包含未知文件" }
                        assets[slot] = prepare(slot, zip.readLimited(MAX_ASSET))
                    }
                }
                zip.closeEntry()
            }
        }
        val home = requireNotNull(style) { "主题缺少 style.txt" }
        require(home.font != AmountFont.CUSTOM || Artwork.FONT in assets) { "主题缺少金额字体" }
        return ThemeDesign(requireNotNull(colors) { "主题缺少 colors.txt" }, home.copy(assets = assets))
    }

    fun write(target: OutputStream, design: ThemeDesign, load: (String) -> ByteArray) {
        ZipOutputStream(target.buffered()).use { zip ->
            fun entry(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            entry(COLORS, design.colors.encode().toByteArray())
            entry(STYLE, design.home.settings(local = false).toByteArray())
            design.home.assets.forEach { (slot, id) -> entry(slot.file, load(id)) }
        }
    }
}
