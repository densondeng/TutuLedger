package com.friday.wimm

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.friday.wimm.service.*
import com.friday.wimm.ui.settings.SampleLibrary
import com.friday.wimm.ui.theme.WhereIsMyMoneyTheme
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile

class RecognitionSamplesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun savesFailuresAndLabelsIndependentlyAndExportsMatchingImages() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val root = Files.createTempDirectory(app.cacheDir.toPath(), "sample-test").toFile()
        val context = object : ContextWrapper(app) {
            override fun getNoBackupFilesDir() = root
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) = app.getSharedPreferences(root.name, mode)
        }
        val prefs = context.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE)
        val image = Bitmap.createBitmap(128, 256, Bitmap.Config.ARGB_8888)
        val trace = System.currentTimeMillis()
        val raw = listOf("支付成功", "粮帮主", "¥7.50", "完成").mapIndexed { i, text ->
            ReceiptParser.Line(text, 12, 30 + 50 * i, 20, 116)
        }
        val analysis = ReceiptImport.Analysis(raw, PaymentLayout.analyze(raw), raw, PaymentDiagnostics.weights(context))
        val bill = requireNotNull(ReceiptParser.imageDraft(raw, "wechat", trace))
        try {
            RecognitionSamples.save(context, trace, image, analysis, "关闭", "wechat", bill, "成功")
            check(RecognitionSamples.list(context).isEmpty())
            prefs.edit().putBoolean(RecognitionSamples.ENABLED, true).apply()
            RecognitionSamples.save(context, trace, image, analysis.copy(raw = raw + raw.first().copy(text = "支付密码")),
                "敏感", "wechat", null, "拒绝")
            check(RecognitionSamples.list(context).isEmpty())
            image.eraseColor(android.graphics.Color.WHITE)
            check(ReceiptImport.readImage(image, "wechat", trace, context = context, trace = trace) == null)
            check(RecognitionSamples.list(context).single().prediction == null)
            prefs.edit().putBoolean(PaymentDiagnostics.LOG_OCR, true).apply()
            image.eraseColor(android.graphics.Color.GREEN)
            RecognitionSamples.save(context, trace, image, analysis, "自动截图第2次", "wechat", bill, "成功")
            compose.setContent { WhereIsMyMoneyTheme { SampleLibrary(context) {} } }
            compose.waitUntil(5000) { compose.onAllNodesWithText("待核对", substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("待核对", substring = true).performScrollTo().performClick()
            compose.onNodeWithText("正确商户").performTextReplacement("粮帮主分店")
            compose.onNodeWithText("确认并保存标注").performScrollTo().performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithText("已标注 1 张", substring = true).fetchSemanticsNodes().isNotEmpty() }
            val file = File(root, "samples.zip")
            RecognitionSamples.export(context, Uri.fromFile(file))
            ZipFile(file).use { zip ->
                val log = zip.getInputStream(zip.getEntry("payment.log")).bufferedReader().readText()
                val rows = zip.getInputStream(zip.getEntry("samples.jsonl")).bufferedReader().readLines().map { JSONObject(it) }
                check(rows.size == 2 && rows.distinctBy { it.getString("id") }.size == 2)
                for (record in rows) {
                    val path = record.getString("image")
                    check(log.contains(path) && record.getString("trace") == trace.toString())
                    val decoded = BitmapFactory.decodeStream(zip.getInputStream(zip.getEntry(path)))
                    if (record.isNull("prediction")) {
                        check(!record.has("expected") && !record.has("lines") && decoded.getPixel(0, 0) == android.graphics.Color.WHITE)
                    } else {
                        check(record.getJSONObject("prediction").getString("merchant") == "粮帮主")
                        check(record.getJSONObject("expected").getString("merchant") == "粮帮主分店")
                        check(record.getJSONArray("lines").length() == 4 && decoded.getPixel(0, 0) == android.graphics.Color.GREEN)
                    }
                    decoded.recycle()
                }
            }
            RecognitionSamples.delete(RecognitionSamples.list(context).last())
            check(RecognitionSamples.list(context).size == 1)
            RecognitionSamples.clear(context)
            check(RecognitionSamples.list(context).isEmpty() && file.exists())
        } finally {
            image.recycle()
            app.deleteSharedPreferences(root.name)
            root.deleteRecursively()
        }
    }
}
