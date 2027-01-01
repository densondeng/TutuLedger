package com.friday.wimm

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import com.friday.wimm.data.model.Transaction
import com.friday.wimm.service.PaymentDiagnostics
import com.friday.wimm.ui.theme.Appearance
import com.friday.wimm.ui.theme.DetailLayout
import com.friday.wimm.ui.transaction.ReceiptReviewActivity
import org.junit.Rule
import com.friday.wimm.service.ReceiptImport
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class ReceiptRecognitionTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun bundledModelReadsCompactWechatPayment() {
        val image = Bitmap.createBitmap(1080, 2200, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(image)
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
            val bill = requireNotNull(ReceiptImport.readImage(image, "wechat", 1767225600000L))
            assertEquals(7.50, bill.amount, 0.0)
            assertEquals("粮帮主", bill.merchant)
            assertEquals("expense", bill.type)
        } finally {
            image.recycle()
        }
    }

    @Test fun bundledModelReadsChineseReceipt() {
        val image = Bitmap.createBitmap(1080, 1600, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(image)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 54f
                textLocale = java.util.Locale.SIMPLIFIED_CHINESE
            }
            canvas.drawText("账单详情", 400f, 120f, paint)
            canvas.drawText("东门便利店", 380f, 320f, paint)
            paint.textSize = 90f
            canvas.drawText("-12.30", 400f, 480f, paint)
            paint.textSize = 46f
            canvas.drawText("当前状态", 60f, 720f, paint)
            canvas.drawText("支付成功", 740f, 720f, paint)
            canvas.drawText("支付时间", 60f, 850f, paint)
            canvas.drawText("2025-12-09 18:05:01", 450f, 850f, paint)
            canvas.drawText("交易单号", 60f, 980f, paint)
            canvas.drawText("4200123456789", 450f, 980f, paint)
            val bill = requireNotNull(ReceiptImport.readImage(image, "wechat", 1767225600000L))
            assertEquals(12.30, bill.amount, 0.0)
            assertEquals("expense", bill.type)
            assertEquals(LocalDateTime.of(2025,12,9,18,5,1).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), bill.timestamp)
            assertEquals("4200123456789", bill.transactionNo)
            assertEquals("东门便利店", bill.merchant)
        } finally {
            image.recycle()
        }
    }

    @Test fun previewRequiresConfirmationAndRejectsSecondImport() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as MyApplication
        val order = java.util.UUID.randomUUID().toString()
        val row = Transaction(amount = 12.3, merchant = "样例商店-$order", source = "wechat",
            note = "长备注".repeat(50), transactionNo = order, timestamp = 1731111111000L, dataSource = "ocr")
        val db = app.databaseHelper
        fun preview() {
            instrumentation.runOnMainSync {
                ReceiptImport.preview(app, row, PaymentDiagnostics.event(app, "测试", "核对导入"))
            }
            compose.waitUntil(10000) {
                runCatching {
                    compose.onAllNodes(androidx.compose.ui.test.hasText("确认导入")).fetchSemanticsNodes().isNotEmpty()
                }.getOrDefault(false)
            }
        }
        fun stored() = db.getAllTransactions().filter { it.transactionNo == order }
        try {
            val monitor = instrumentation.addMonitor(ReceiptReviewActivity::class.java.name, null, false)
            val first = try {
                preview()
                requireNotNull(monitor.waitForActivityWithTimeout(5000))
            } finally {
                instrumentation.removeMonitor(monitor)
            }
            compose.onNodeWithText("取消").performClick()
            compose.waitUntil(10000) { first.isDestroyed && ReceiptImport.pending.value == null }
            assertTrue(stored().isEmpty())
            preview()
            if (Appearance(app).detailLayout != DetailLayout.QUICK) {
                compose.onNodeWithText("单笔分类").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            }
            compose.waitUntil(5000) {
                compose.onAllNodes(androidx.compose.ui.test.hasText("食品")).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("食品").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            val confirm = compose.onNodeWithText("确认导入")
            val before = confirm.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            compose.onNodeWithText(row.note).performScrollTo()
            assertEquals(before, confirm.assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
            confirm.performClick()
            compose.waitUntil(5000) { ReceiptImport.pending.value == null }
            val saved = stored().single()
            val food = db.getAllCategories().single { it.name == "食品" }
            assertEquals(row.copy(id = saved.id, categoryId = food.id), saved)
            assertEquals("食品", db.merchantLabels()[row.merchant])
            assertThrows(IllegalArgumentException::class.java) { db.importReceipt(row, null) }
            assertEquals(1, stored().size)
        } finally {
            stored().forEach { db.deleteTransaction(it.id) }
            db.setMerchantCategory(row.merchant, null)
        }
    }
}
