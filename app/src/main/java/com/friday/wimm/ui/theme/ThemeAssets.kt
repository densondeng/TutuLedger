package com.friday.wimm.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.util.LruCache
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

// Only content identifiers generated here are used as local filenames.
internal class ThemeAssets(context: Context) {
    private val root = File(context.filesDir, "theme-assets")
    private val staging = File(context.cacheDir, "theme-drafts")

    private fun source(id: String): File {
        val saved = File(root, id)
        return if (saved.isFile) saved else File(staging, id)
    }

    fun prepare(slot: Artwork, bytes: ByteArray): String {
        val data = if (slot == Artwork.FONT) bytes else optimize(slot, bytes)
        require(data.size in 1..ThemePackage.MAX_ASSET) { "单份素材不能超过 4 MB" }
        val id = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
        staging.mkdirs()
        val temp = File.createTempFile("draft", null, staging)
        try {
            temp.writeBytes(data)
            if (slot == Artwork.FONT) require(Typeface.Builder(temp).build() != null) { "无法读取字体" }
            check(temp.renameTo(File(staging, id)))
        } finally {
            temp.delete()
        }
        return id
    }

    @Suppress("DEPRECATION")
    private fun optimize(slot: Artwork, data: ByteArray): ByteArray {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, options)
        val w = options.outWidth
        val h = options.outHeight
        require(w in 1..12000 && h in 1..12000 && w.toLong() * h <= 48000000 &&
            options.outMimeType in setOf("image/png", "image/webp", "image/jpeg")) { "图片无法读取或尺寸过大" }
        val page = slot == Artwork.LIGHT_PAGE || slot == Artwork.DARK_PAGE
        val maxWidth = 1080
        val maxHeight = if (page) 2160 else 600
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (w / options.inSampleSize > maxWidth || h / options.inSampleSize > maxHeight) {
            options.inSampleSize *= 2
        }
        val bitmap = requireNotNull(BitmapFactory.decodeByteArray(data, 0, data.size, options)) { "无效图片" }
        try {
            val out = ByteArrayOutputStream()
            check(bitmap.compress(Bitmap.CompressFormat.WEBP, 90, out))
            return out.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    fun install(style: HomeStyle) {
        root.mkdirs()
        for (id in style.assets.values.distinct()) {
            val file = File(root, id)
            if (file.isFile) continue
            val tmp = File.createTempFile("asset", null, root)
            try {
                require(source(id).isFile) { "草稿素材已过期，请重新选择" }
                source(id).copyTo(tmp, overwrite = true)
                check(tmp.renameTo(file))
            } finally {
                tmp.delete()
            }
        }
    }

    fun prune(keep: Set<String>) {
        root.listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
        val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        staging.listFiles()?.filter { it.name !in keep && it.lastModified() < cutoff }?.forEach { it.delete() }
    }

    fun bytes(id: String): ByteArray = source(id).inputStream().use { it.readLimited(ThemePackage.MAX_ASSET) }

    fun bitmap(id: String): Bitmap? {
        images.get(id)?.let { return it }
        val bitmap = BitmapFactory.decodeFile(source(id).path) ?: return null
        images.put(id, bitmap)
        return bitmap
    }

    fun font(id: String): FontFamily? {
        fonts.get(id)?.let { return it }
        val face = Typeface.Builder(source(id)).build() ?: return null
        return FontFamily(face).also { fonts.put(id, it) }
    }

    companion object {
        private val images = object : LruCache<String, Bitmap>(
            (Runtime.getRuntime().maxMemory() / 12).coerceIn(4L shl 20, 20L shl 20).toInt()
        ) {
            override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
        }
        private val fonts = LruCache<String, FontFamily>(2)
    }
}

@Composable
internal fun themeImage(id: String?): ImageBitmap? {
    if (id == null) return null
    val context = LocalContext.current.applicationContext
    return key(id) {
        val image by produceState<ImageBitmap?>(null) {
            value = withContext(Dispatchers.IO) {
                runCatching { ThemeAssets(context).bitmap(id)?.asImageBitmap() }.getOrNull()
            }
        }
        image
    }
}

@Composable
internal fun amountFont(style: HomeStyle): FontFamily {
    when (style.font) {
        AmountFont.SYSTEM -> return FontFamily.Default
        AmountFont.MONO -> return FontFamily.Monospace
        AmountFont.SERIF -> return FontFamily.Serif
        AmountFont.CUSTOM -> Unit
    }
    val id = style.assets[Artwork.FONT] ?: return FontFamily.Default
    val context = LocalContext.current.applicationContext
    return key(id) {
        val face by produceState<FontFamily>(FontFamily.Default) {
            value = withContext(Dispatchers.IO) {
                runCatching { ThemeAssets(context).font(id) }.getOrNull() ?: FontFamily.Default
            }
        }
        face
    }
}
