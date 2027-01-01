package com.friday.wimm.service

import com.friday.wimm.R
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import com.friday.wimm.data.model.Transaction
import com.friday.wimm.ui.transaction.ReceiptReviewActivity
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

internal object ReceiptImport {
    const val ENABLE_CAPTURE = "receipt_capture"
    const val AUTO_CAPTURE = "auto_merchant_capture"
    const val READ_PAGE_TEXT = "read_payment_page_text"
    val supportsCapture get() = android.os.Build.VERSION.SDK_INT >= 34

    private const val MAX_PENDING = 5
    data class Review(val bill: Transaction, val trace: Long, val scannedAt: Long = System.currentTimeMillis())
    val pending = PendingReviews()

    // 确认窗口可能被系统拦截。优先展示新扫描，保留少量未处理草稿，不保存原图或识别原文。
    class PendingReviews(private val current: MutableStateFlow<Review?> = MutableStateFlow(null)) : StateFlow<Review?> by current {
        private val waiting = mutableListOf<Review>()

        @Synchronized fun offer(next: Review): Review? {
            val active = current.value
            val previous = active?.takeIf { sameReceipt(it, next) } ?: waiting.singleOrNull { sameReceipt(it, next) }
            if (previous == null && waiting.size >= MAX_PENDING - 1 && active != null) return null
            if (previous != null) waiting.remove(previous)
            if (active != null && active != previous) waiting.add(active)
            // 不跨次拼接字段，重复点击成功页也不能丢掉已读到的详情时间和单号。
            val selected = if (previous != null && (previous.bill.timestamp > 0 && next.bill.timestamp == 0L ||
                    previous.bill.transactionNo != null && next.bill.transactionNo == null)) previous else next
            current.value = selected
            return selected
        }

        // 核对窗口关闭时只移除它实际展示的草稿，随后可在设置中继续核对上一笔。
        @Synchronized fun compareAndSet(expect: Review?, update: Review?): Boolean {
            if (current.value != expect) return false
            current.value = update ?: waiting.removeLastOrNull()
            return true
        }

        private fun sameReceipt(first: Review, second: Review): Boolean {
            val a = first.bill
            val b = second.bill
            if (a.source.isBlank() || a.source != b.source) return false
            if (a.transactionNo != null && b.transactionNo != null) return a.transactionNo == b.transactionNo
            if (a.amount <= 0 || a.amount != b.amount || a.merchant.isBlank() || a.merchant != b.merchant ||
                a.type.isBlank() || a.type != b.type) return false
            if (a.timestamp > 0 && b.timestamp > 0) return ReceiptParser.duplicate(a, b)
            val interval = second.scannedAt - first.scannedAt
            if (a.timestamp == 0L && b.timestamp == 0L) return interval in 0..8000L
            // 仅用读取时刻判断是否可能是刚才的付款，绝不把它写作交易时间。
            val paid = maxOf(a.timestamp, b.timestamp)
            return interval in 0..120000L && second.scannedAt - paid in 0..120000L &&
                paid <= first.scannedAt
        }
    }

    // 用户选择的图片通过系统授予的单个文件地址读取，不申请相册权限。
    suspend fun fromImage(context: Context, uri: Uri) {
        val trace = PaymentDiagnostics.event(context, "账单识别", "手动选择账单图片")
        val bitmap = loadBitmap(context, uri)
        if (bitmap == null) {
            failure(context, null, trace, "图片无法读取，请重新选择账单截图")
            return
        }
        recognize(context, bitmap, null, trace)
    }

    internal suspend fun loadBitmap(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            if (options.outWidth <= 0 || options.outHeight <= 0) return@withContext null
            options.inJustDecodeBounds = false
            while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 4096) {
                options.inSampleSize = options.inSampleSize * 2
            }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        } catch (_: Exception) {
            null
        }
    }

    internal fun readImage(bitmap: Bitmap, channel: String?, now: Long, liveOnly: Boolean = false,
        context: Context? = null, trace: Long = 0, mode: String = "图片导入", onRejected: ((String) -> Unit)? = null): Transaction? {
        val analysis = analyzeImage(bitmap, context, trace)
        val (lines, layout) = analysis
        val bill = ReceiptParser.imageDraft(lines, channel, now, liveOnly, layout)
        if (context != null) RecognitionSamples.save(context, trace, bitmap, analysis, mode, channel, bill,
            if (bill == null) "未生成账单" else "生成识别草稿")
        if (bill == null && onRejected != null) {
            val text = ReceiptParser.normalize(lines.map { it.text }).joinToString(" | ")
            val hasDecimal = Regex("""\d+\.\d{2}(?!\d)""").containsMatchIn(text)
            onRejected("文字块数=${lines.size} 支付完成页=${PaymentPageRules.liveResult(text)} " +
                "含两位小数=$hasDecimal 金额有歧义=${layout.ambiguous}")
        }
        return bill
    }

    internal data class Analysis(val lines: List<ReceiptParser.Line>, val layout: PaymentLayout,
        val raw: List<ReceiptParser.Line>, val weights: ScoreWeights, val words: MerchantWords = MerchantWords())

    internal fun analyzeImage(bitmap: Bitmap, context: Context?, trace: Long): Analysis {
        val raw = readLines(bitmap)
        val lines = ReceiptParser.correctImageLines(raw)
        val weights = if (context != null) PaymentDiagnostics.weights(context) else emptyMap()
        val words = context?.let { PaymentDiagnostics.merchantWords(it) } ?: MerchantWords()
        val layout = PaymentLayout.analyze(lines, weights, words)
        if (context != null) PaymentDiagnostics.recordImage(context, trace, raw, layout)
        return Analysis(lines, layout, raw, weights, words)
    }

    fun readLines(bitmap: Bitmap): List<ReceiptParser.Line> {
        val client = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        try {
            val text = Tasks.await(client.process(InputImage.fromBitmap(bitmap, 0)))
            val lines = text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                line.boundingBox?.let { box -> ReceiptParser.Line(line.text, box.left, box.centerY(), box.height(), box.right) }
            }
            return lines
        } finally {
            client.close()
        }
    }

    suspend fun recognize(context: Context, bitmap: Bitmap, channel: String?, trace: Long,
        original: Transaction? = null, captureSetting: String? = null, draft: Transaction? = null,
        currentWindow: (() -> Boolean)? = null): Transaction? {
        val started = android.os.SystemClock.elapsedRealtime()
        val mode = if (original != null) "补全商户" else "导入核对"
        PaymentDiagnostics.event(context, "账单识别", "OCR 开始 用途=$mode", trace)
        var failureReason = "未识别到单笔账单，请打开完整交易详情"
        val result = try {
            withContext(Dispatchers.IO) {
                readImage(bitmap, channel, System.currentTimeMillis(), liveOnly = original != null, context = context, trace = trace,
                    mode = when {
                        original != null -> "补全商户"
                        captureSetting == ENABLE_CAPTURE -> "侧边截图"
                        else -> "图片导入"
                    }) { summary ->
                    PaymentDiagnostics.event(context, "账单识别", "OCR 未生成账单 $summary", trace)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failureReason = "本地文字识别失败，请重试"
            PaymentDiagnostics.event(context, "账单识别", "OCR 异常 " + e.javaClass.simpleName, trace)
            null
        } finally {
            bitmap.recycle()
        }
        if (currentWindow?.invoke() == false || captureSetting != null && !context.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE)
                .getBoolean(captureSetting, captureSetting == AUTO_CAPTURE)) {
            PaymentDiagnostics.event(context, "账单识别", "OCR 窗口或设置已变化，放弃结果", trace)
            return null
        }
        PaymentDiagnostics.event(context, "账单识别",
            "OCR 结束 用途=$mode 耗时=${android.os.SystemClock.elapsedRealtime() - started}ms 金额=${(result?.amount ?: 0.0) > 0} 商户=${!result?.merchant.isNullOrBlank()} 方向=${!result?.type.isNullOrBlank()}", trace)
        if (original != null) {
            val merchant = PaymentPageRules.confirmedMerchant(original, result)
            if (merchant == null) {
                PaymentDiagnostics.event(context, "账单识别", "OCR 缺少商户或交易校验未通过，保留原记录", trace)
                return null
            }
            try {
                val repository = (context.applicationContext as com.friday.wimm.MyApplication).transactionRepository
                val updated = repository.fillMissingMerchant(original, merchant)
                val message = if (updated) "OCR 已补全商户" else "记录已变化，跳过补全"
                PaymentDiagnostics.event(context, "账单识别", "$message 记录编号=${original.id}", trace)
                if (updated) {
                    PaymentDiagnostics.report(original.timestamp, original.source, "accessibility", message)
                    return original.copy(merchant = merchant)
                }
            } catch (e: android.database.SQLException) {
                PaymentDiagnostics.event(context, "账单识别", "OCR 写入商户失败，保留原记录", trace)
            }
        } else {
            val bill = ReceiptParser.combine(draft, result)
            if (bill == null) failure(context, channel, trace, failureReason)
            else preview(context, bill, trace)
        }
        return null
    }

    fun preview(context: Context, bill: Transaction, trace: Long) {
        val review = pending.offer(Review(bill, trace))
        if (review == null) {
            failure(context, null, trace, "已有 $MAX_PENDING 笔待核对，请先在设置 → 账单管理中处理")
            return
        }
        if (review.trace != trace) PaymentDiagnostics.event(context, "账单识别", "复用已有待确认详情", trace)
        val selected = review.bill
        PaymentDiagnostics.event(context, "账单识别", "等待确认 金额=${selected.amount > 0} 商户=${selected.merchant.isNotBlank()} " +
            "时间=${selected.timestamp > 0} 单号=${selected.transactionNo != null}", trace)
        if (selected.source.isNotBlank()) {
            PaymentDiagnostics.report(System.currentTimeMillis(), selected.source, "manual", "等待确认导入，请在设置中查看")
        }
        try {
            context.startActivity(Intent(context, ReceiptReviewActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        } catch (_: Exception) {
            Toast.makeText(context, "请在${context.getString(R.string.app_name)}的设置中确认账单", Toast.LENGTH_LONG).show()
        }
    }

    fun failure(context: Context, channel: String?, trace: Long, reason: String) {
        PaymentDiagnostics.event(context, "账单识别", reason, trace)
        if (channel != null) PaymentDiagnostics.report(System.currentTimeMillis(), channel, "manual", reason)
        Toast.makeText(context, reason, Toast.LENGTH_LONG).show()
    }
}
