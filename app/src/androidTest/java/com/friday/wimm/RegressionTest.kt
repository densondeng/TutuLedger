package com.friday.wimm

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.friday.wimm.service.*
import com.friday.wimm.ui.settings.RecognitionTuning
import com.friday.wimm.ui.settings.SampleLibrary
import com.friday.wimm.ui.theme.WhereIsMyMoneyTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import java.nio.file.Files

class RegressionTest {
    @get:Rule val compose = createComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = Files.createTempDirectory(app.cacheDir.toPath(), "regression").toFile()
    private val context = object : ContextWrapper(app) {
        override fun getNoBackupFilesDir() = root
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int) = app.getSharedPreferences(root.name, mode)
    }
    private val saved = PaymentDiagnostics.weights(context)

    @After fun cleanup() {
        PaymentDiagnostics.snapshot(context)
        app.deleteSharedPreferences(root.name)
        root.deleteRecursively()
    }

    private fun addSample() {
        val bitmap = Bitmap.createBitmap(1080, 2200, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = Paint.Align.CENTER
                textLocale = java.util.Locale.SIMPLIFIED_CHINESE
                color = Color.rgb(7, 193, 96)
                textSize = 54f
            }
            canvas.drawText("支付成功", 540f, 260f, paint)
            paint.color = Color.BLACK
            paint.textSize = 48f
            canvas.drawText("粮帮主", 540f, 530f, paint)
            paint.textSize = 136f
            canvas.drawText("¥7.50", 540f, 720f, paint)
            paint.textSize = 50f
            paint.color = Color.rgb(7, 193, 96)
            canvas.drawText("完成", 540f, 1950f, paint)
            context.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE).edit()
                .putBoolean(RecognitionSamples.ENABLED, true).apply()
            val analysis = ReceiptImport.analyzeImage(bitmap, context, 1L)
            RecognitionSamples.save(context, 1L, bitmap, analysis, "自动截图第1次", "wechat", null, "未识别")
            RecognitionSamples.annotate(RecognitionSamples.list(context).first(), "7.50", "粮帮主", "expense")
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun mixedSamplesUseSameDenominatorAndSkipUnlabelled() {
        addSample()
        val sample = RecognitionSamples.list(context).single()
        val damaged = sample.copy(dir = root)
        val unmarked = sample.copy(record = org.json.JSONObject())
        val progress = mutableListOf<Int>()
        val results = runBlocking {
            RecognitionRegression.run(listOf(unmarked, damaged, sample), saved, saved) { progress.add(it) }
        }
        check(progress == listOf(1, 2))
        check(results.first().error && results.last().improved)
        check(RecognitionRegression.totals(results, true) == RecognitionRegression.Totals(1, 0, 0, 0, 0, 1))
        check(RecognitionRegression.totals(results, false) == RecognitionRegression.Totals(1, 1, 1, 1, 1, 0))
        check(RecognitionSamples.list(context).single().prediction == null)
    }

    @Test fun trialReportsNewErrorWithoutSaving() {
        addSample()
        compose.setContent { WhereIsMyMoneyTheme { RecognitionTuning(context) {} } }
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        compose.onNodeWithText("批量回归测试").performScrollTo().performClick()
        compose.waitUntil(12000) { compose.onAllNodesWithText("新增错误 1 张", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("商户准确率  100.0% → 0.0%").assertExists()
        compose.onNodeWithText("金额准确率  100.0% → 100.0%").assertExists()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("商户在上方  ·  0 分", substring = true).assertExists()
        check(saved == PaymentDiagnostics.weights(context))
    }

    @Test fun keywordOnlyChangesParticipateInRegressionAndSave() {
        addSample()
        compose.setContent { WhereIsMyMoneyTheme { RecognitionTuning(context) {} } }
        compose.onNodeWithText("编辑商户关键词").performScrollTo().performClick()
        compose.onNodeWithText("扣分词").performScrollTo().performTextReplacement("粮帮主")
        compose.onNodeWithText("批量回归测试").performScrollTo().performClick()
        compose.waitUntil(12000) { compose.onAllNodesWithText("保持正确", substring = true).fetchSemanticsNodes().isNotEmpty() ||
            compose.onAllNodesWithText("新增错误 0 张", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("商户关键词已调整", substring = true).assertExists()
        compose.onNodeWithText("已改对 0 张", substring = true).assertExists()
        compose.onNodeWithContentDescription("返回").performClick()
        check(PaymentDiagnostics.merchantWords(context) == MerchantWords())
        compose.onNodeWithText("保存评分").performScrollTo().performClick()
        check(PaymentDiagnostics.merchantWords(context).penalty == "粮帮主")
        compose.onNodeWithText("恢复默认").performScrollTo().performClick()
        compose.onNodeWithText("保存评分").performScrollTo().performClick()
        check(PaymentDiagnostics.merchantWords(context) == MerchantWords())
    }

    @Test fun libraryCanRerunAfterLabelling() {
        compose.setContent { WhereIsMyMoneyTheme { SampleLibrary(context) {} } }
        compose.waitUntil(5000) { compose.onAllNodesWithText("开启保存后", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("批量回归测试").performScrollTo().performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText("没有已标注样本", substring = true).fetchSemanticsNodes().isNotEmpty() }
        addSample()
        compose.onNodeWithText("重新测试").performScrollTo().performClick()
        compose.waitUntil(12000) { compose.onAllNodesWithText("已改对 1 张", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("未识别  1 → 0 张").assertExists()
    }
}
