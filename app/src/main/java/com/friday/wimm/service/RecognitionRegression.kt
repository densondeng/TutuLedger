package com.friday.wimm.service

import android.graphics.BitmapFactory
import com.friday.wimm.service.RecognitionSamples.Sample
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.OffsetDateTime

internal object RecognitionRegression {
    data class Fields(val amount: Double, val merchant: String, val type: String) {
        constructor(data: JSONObject) : this(data.optDouble("amount", 0.0), data.optString("merchant").trim(), data.optString("type"))
    }

    data class Result(val sample: Sample, val expected: Fields, val before: Fields?, val after: Fields?,
        val reason: String, val error: Boolean = false) {
        val improved get() = !error && before != expected && after == expected
        val regressed get() = !error && before == expected && after != expected
        val status get() = when {
            error -> "无法测试"
            regressed -> "新增错误"
            improved -> "已改对"
            after == null -> "未识别"
            after != expected -> "仍有错误"
            else -> "保持正确"
        }
    }

    data class Totals(val count: Int, val amount: Int, val merchant: Int, val direction: Int, val correct: Int, val missed: Int)

    fun totals(results: List<Result>, before: Boolean): Totals {
        val valid = results.filterNot { it.error }
        fun value(row: Result) = if (before) row.before else row.after
        return Totals(valid.size, valid.count { value(it)?.amount == it.expected.amount },
            valid.count { value(it)?.merchant == it.expected.merchant }, valid.count { value(it)?.type == it.expected.type },
            valid.count { value(it) == it.expected }, valid.count { value(it) == null })
    }

    // 按原截图的时间和入口重放，避免历史样本触发自动付款的两分钟限制。只调用纯解析逻辑。
    private fun evaluate(sample: Sample, lines: List<ReceiptParser.Line>, weights: ScoreWeights, words: MerchantWords): Pair<Fields?, String> {
        val data = sample.record
        val now = OffsetDateTime.parse(data.getString("time")).toInstant().toEpochMilli()
        val channel = data.optString("channel")
        val mode = data.getString("mode")
        val layout = PaymentLayout.analyze(lines, weights, words)
        val automatic = if (mode.startsWith("自动截图")) {
            PaymentCapture.parse(lines, channel, now, "page_regression", layout)
        } else null
        val bill = if (automatic != null) automatic.bill else
            ReceiptParser.imageDraft(lines, channel, now, liveOnly = mode == "补全商户", layout = layout)
        val reason = if (bill == null) automatic?.reason ?: layout.reason.ifBlank { "未生成账单" }
            else if (bill.merchant.isBlank() || bill.merchant.startsWith("未知")) layout.reason else ""
        return bill?.let { Fields(it.amount, it.merchant.trim(), it.type) } to reason
    }

    suspend fun run(samples: List<Sample>, saved: ScoreWeights, trial: ScoreWeights,
        savedWords: MerchantWords = MerchantWords(), trialWords: MerchantWords = savedWords,
        onProgress: (Int) -> Unit): List<Result> {
        val results = mutableListOf<Result>()
        for (sample in samples) {
            val expected = sample.expected?.let { Fields(it) } ?: continue
            currentCoroutineContext().ensureActive()
            val result = try {
                withContext(Dispatchers.IO) {
                    val image = requireNotNull(BitmapFactory.decodeFile(sample.image.path))
                    val raw = try {
                        ReceiptImport.readLines(image)
                    } finally {
                        image.recycle()
                    }
                    val lines = ReceiptParser.correctImageLines(raw)
                    // 调参对比共用同一次文字识别，未改参数时直接与采集时的真实预测对比。
                    val before = if (saved == trial && savedWords == trialWords) sample.prediction?.let { Fields(it) }
                        else evaluate(sample, lines, saved, savedWords).first
                    val (after, reason) = evaluate(sample, lines, trial, trialWords)
                    Result(sample, expected, before, after, reason)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result(sample, expected, null, null, "读取或解析失败（${e.javaClass.simpleName}）", error = true)
            }
            results.add(result)
            onProgress(results.size)
        }
        return results
    }
}
