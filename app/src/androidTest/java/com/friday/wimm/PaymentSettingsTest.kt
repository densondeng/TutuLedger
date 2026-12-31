package com.friday.wimm

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.friday.wimm.service.PaymentAccessibilityService
import com.friday.wimm.ui.permissions.PermissionsScreen
import com.friday.wimm.service.ReceiptImport
import com.friday.wimm.ui.settings.AutoRecordScreen
import com.friday.wimm.ui.theme.WhereIsMyMoneyTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PaymentSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun onlyPaymentPageRecognitionIsOffered() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val services = app.packageManager.getPackageInfo(app.packageName, android.content.pm.PackageManager.GET_SERVICES)
            .services.orEmpty()
        assertTrue(services.any { it.name == PaymentAccessibilityService::class.java.name })
        assertFalse(services.any { it.permission == "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" })
        compose.setContent { WhereIsMyMoneyTheme { PermissionsScreen(onAllGranted = {}, onBack = {}) } }
        compose.onNodeWithText("支付页面识别").assertExists()
        compose.onNodeWithText("通知监听").assertDoesNotExist()
        compose.onNodeWithText("重启提醒（可选）").assertExists()
    }

    @Test @SdkSuppress(minSdkVersion = 34)
    fun automaticScreenshotIsDefaultAndTextAndManualAreIndependent() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = app.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE)
        val keys = listOf(ReceiptImport.AUTO_CAPTURE, ReceiptImport.READ_PAGE_TEXT, ReceiptImport.ENABLE_CAPTURE)
        val original = prefs.all.filterKeys { it in keys }
        try {
            prefs.edit().apply { keys.forEach { remove(it) } }.apply()
            compose.setContent { WhereIsMyMoneyTheme { AutoRecordScreen {} } }
            val switches = compose.onAllNodes(isToggleable())
            compose.onNodeWithText("通知监听").assertDoesNotExist()
            compose.onNodeWithText("脱敏通知诊断").assertDoesNotExist()
            switches.assertCountEquals(3)
            switches[0].assertIsOn()
            switches[1].assertIsOff()
            switches[2].assertIsOff()
            switches[1].performScrollTo().performClick()
            assertTrue(prefs.getBoolean(ReceiptImport.READ_PAGE_TEXT, false))
            switches[0].performScrollTo().performClick()
            assertFalse(prefs.getBoolean(ReceiptImport.AUTO_CAPTURE, true))
            switches[2].performScrollTo().performClick()
            assertTrue(prefs.getBoolean(ReceiptImport.ENABLE_CAPTURE, false))
            switches[0].assertIsOff()
            switches[1].assertIsOn()
        } finally {
            prefs.edit().apply {
                keys.forEach { remove(it) }
                original.forEach { (key, value) -> putBoolean(key, value as Boolean) }
            }.apply()
        }
    }
}
