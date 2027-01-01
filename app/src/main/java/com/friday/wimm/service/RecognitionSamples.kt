package com.friday.wimm.service

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.friday.wimm.data.model.Transaction
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.OffsetDateTime
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// 图片、当次实际预测和人工标注分开保存，纠正样本不改变记账结果。
internal object RecognitionSamples {
    const val ENABLED = "save_recognition_samples"
    private const val MAX_COUNT = 50
    private const val MAX_BYTES = 100L * 1024 * 1024
    private val sensitive = Regex("密码|验证码|安全码|动态码|校验码|口令|付款码|收款码|支付码|二维码|刷脸|指纹验证")

    data class Sample(val dir: File, val record: JSONObject) {
        val image get() = File(dir, "image.png")
        val expected get() = record.optJSONObject("expected")
        val prediction get() = record.optJSONObject("prediction")
    }

    fun sensitivePage(raw: List<ReceiptParser.Line>): Boolean {
        val text = raw.joinToString("") { it.text }.filterNot(Char::isWhitespace)
        return sensitive.containsMatchIn(text) ||
            sensitive.containsMatchIn(ReceiptParser.readingOrder(raw).joinToString("").filterNot(Char::isWhitespace))
    }

    private fun directory(context: Context) = File(context.noBackupFilesDir, "recognition-samples")

    @Synchronized fun list(context: Context): List<Sample> {
        return directory(context).listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }
            .mapNotNull { dir ->
                runCatching {
                    val record = JSONObject(File(dir, "record.json").readText())
                    Sample(dir, record).takeIf { it.image.isFile }
                }.getOrNull()
            }.sortedByDescending { it.dir.name }
    }

    // 在同一个后台线程完成压缩，调用者返回后即可释放原图。调试保存失败不能中断正常记账。
    @Synchronized fun save(context: Context, trace: Long, bitmap: Bitmap, analysis: ReceiptImport.Analysis,
        mode: String, channel: String?, bill: Transaction?, reason: String) {
        val prefs = context.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean(ENABLED, false)) return
        if (sensitivePage(analysis.raw)) {
            PaymentDiagnostics.event(context, "识别样本", "敏感页面，跳过截图", trace)
            return
        }
        val id = "${System.currentTimeMillis()}-${UUID.randomUUID()}"
        val root = directory(context)
        val tmp = File(root, ".$id")
        try {
            root.listFiles()?.filter { it.isDirectory && it.name.startsWith(".") }?.forEach { it.deleteRecursively() }
            check(tmp.mkdirs())
            val record = JSONObject().put("version", 1).put("id", id).put("trace", trace.toString())
                .put("time", OffsetDateTime.now().toString()).put("mode", mode).put("channel", channel.orEmpty())
                .put("image", "images/$id.png").put("width", bitmap.width).put("height", bitmap.height)
                .put("reason", reason).put("layoutReason", analysis.layout.reason)
                .put("weights", JSONObject(analysis.weights.mapKeys { it.key.name }))
                .put("bonusWords", analysis.words.bonus).put("penaltyWords", analysis.words.penalty)
                .put("prediction", if (bill == null) JSONObject.NULL else JSONObject()
                    .put("amount", bill.amount).put("merchant", bill.merchant).put("type", bill.type).put("source", bill.source))
            if (prefs.getBoolean(PaymentDiagnostics.LOG_OCR, false)) {
                val lines = JSONArray()
                for (line in analysis.raw.take(500)) {
                    lines.put(JSONObject().put("text", line.text.take(512)).put("left", line.left)
                        .put("center", line.center).put("height", line.height).put("right", line.right))
                }
                record.put("lines", lines)
            }
            File(tmp, "image.png").outputStream().buffered().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            File(tmp, "record.json").writeText(record.toString())
            if (!prefs.getBoolean(ENABLED, false)) return
            if (tmp.walkTopDown().filter { it.isFile }.sumOf { it.length() } > MAX_BYTES) {
                PaymentDiagnostics.event(context, "识别样本", "单张样本超出容量", trace)
                return
            }
            val existing = list(context)
            var bytes = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            var count = existing.size + 1
            // 先淘汰未标注的旧图。全部标注时暂停收集，防止覆盖用户整理好的样本。
            for (sample in existing.asReversed().filter { it.expected == null }) {
                if (count <= MAX_COUNT && bytes <= MAX_BYTES) break
                val size = sample.dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                check(sample.dir.deleteRecursively())
                bytes -= size
                count--
            }
            if (count > MAX_COUNT || bytes > MAX_BYTES) {
                PaymentDiagnostics.event(context, "识别样本", "样本空间不足，请导出并清理", trace)
                return
            }
            check(tmp.renameTo(File(root, id)))
            PaymentDiagnostics.event(context, "识别样本", "已保存 $mode 图片=images/$id.png", trace)
        } catch (e: Exception) {
            PaymentDiagnostics.event(context, "识别样本", "保存失败 " + e.javaClass.simpleName, trace)
        } finally {
            tmp.deleteRecursively()
        }
    }

    fun validLabel(amount: String, merchant: String, type: String): Boolean =
        amount.matches(Regex("""[0-9]{1,12}(?:\.[0-9]{1,2})?""")) && amount.toDouble() > 0 &&
            merchant.isNotBlank() && merchant.length <= 120 && type in listOf("expense", "income")

    @Synchronized fun annotate(sample: Sample, amount: String, merchant: String, type: String) {
        require(validLabel(amount, merchant, type))
        val record = JSONObject(sample.record.toString()).put("expected", JSONObject()
            .put("amount", amount.toDouble()).put("merchant", merchant.trim()).put("type", type))
        val tmp = File(sample.dir, ".annotation")
        tmp.writeText(record.toString())
        check(tmp.renameTo(File(sample.dir, "record.json")))
    }

    @Synchronized fun delete(sample: Sample) {
        check(sample.dir.deleteRecursively())
    }

    @Synchronized fun clear(context: Context) {
        val dir = directory(context)
        check(!dir.exists() || dir.deleteRecursively())
    }

    @Synchronized fun export(context: Context, uri: Uri) {
        val samples = list(context)
        require(samples.isNotEmpty())
        val log = PaymentDiagnostics.snapshot(context)
        ZipOutputStream(requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("payment.log"))
            zip.write(log.toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("samples.jsonl"))
            for (sample in samples) zip.write((sample.record.toString() + "\n").toByteArray())
            zip.closeEntry()
            for (sample in samples) {
                zip.putNextEntry(ZipEntry("images/${sample.dir.name}.png"))
                sample.image.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }
}
