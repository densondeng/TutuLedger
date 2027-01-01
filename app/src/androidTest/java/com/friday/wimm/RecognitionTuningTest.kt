package com.friday.wimm

import android.content.Context
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.friday.wimm.service.*
import com.friday.wimm.ui.settings.RecognitionTuning
import com.friday.wimm.ui.theme.WhereIsMyMoneyTheme
import org.junit.Rule
import org.junit.Test
import java.io.File

class RecognitionTuningTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val raw = listOf("支付或功", "粮帮主", "¥7.50", "完成").mapIndexed { i, text ->
        ReceiptParser.Line(text, 100, i * 95, 42, 300)
    }

    @Test fun logAndReplayUseRawTextAndSavedWeights() {
        val prior = PaymentDiagnostics.weights(context)
        val enabled = context.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE).getBoolean(PaymentDiagnostics.LOG_OCR, false)
        val log = File.createTempFile("receipt", ".txt", context.cacheDir)
        val trace = System.currentTimeMillis()
        try {
            val layout = PaymentLayout.analyze(ReceiptParser.correctImageLines(raw))
            PaymentDiagnostics.saveWeights(context, emptyMap())
            PaymentDiagnostics.enableImageLog(context, false)
            PaymentDiagnostics.recordImage(context, trace, raw, layout)
            check(PaymentDiagnostics.lastImageLines.isEmpty())
            PaymentDiagnostics.enableImageLog(context, true)
            PaymentDiagnostics.recordImage(context, trace + 1, raw + raw.first().copy(text = "验证码1234"), layout)
            check(PaymentDiagnostics.lastImageLines.isEmpty())
            PaymentDiagnostics.recordImage(context, trace + 2, raw, layout)
            PaymentDiagnostics.export(context, Uri.fromFile(log))
            val logged = log.readLines()
            check(logged.none { it.contains("\t$trace\t") && it.contains("粮帮主") })
            check(logged.none { it.contains("\t${trace + 1}\t") && it.contains("1234") })
            check(logged.any { it.contains("\t${trace + 2}\t") && it.contains("支付或功") && it.contains("粮帮主") })
            compose.setContent { WhereIsMyMoneyTheme { RecognitionTuning(context) {} } }
            compose.onNodeWithText("回放最近一次").performClick()
            compose.onNodeWithText("商户  粮帮主", substring = true).assertExists()
            compose.onNode(hasSetTextAction()).performTextReplacement("支付成功\n另一家\n¥7.50\n完成")
            compose.onNodeWithText("商户  另一家", substring = true).assertExists()
            compose.onNode(hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo(35f, 0f..100f, 99)))
                .performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
            compose.onNodeWithText("商户  未确定", substring = true).assertExists()
            compose.onNodeWithText("保存评分").performScrollTo().performClick()
            check(PaymentDiagnostics.weights(context)[ScoreRule.ABOVE] == 0)
            compose.onNodeWithText("恢复默认").performScrollTo().performClick()
            compose.onNodeWithText("保存评分").performScrollTo().performClick()
            check(PaymentDiagnostics.weights(context)[ScoreRule.ABOVE] == 35)
        } finally {
            PaymentDiagnostics.enableImageLog(context, enabled)
            PaymentDiagnostics.saveWeights(context, prior)
            log.delete()
        }
    }
}
