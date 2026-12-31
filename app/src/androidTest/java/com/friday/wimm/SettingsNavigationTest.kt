package com.friday.wimm

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.friday.wimm.data.model.Transaction
import com.friday.wimm.service.ReceiptImport
import com.friday.wimm.ui.settings.SettingsScreen
import com.friday.wimm.ui.theme.WhereIsMyMoneyTheme
import org.junit.Rule
import org.junit.Test

class SettingsNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun settingsKeepsActionsInTheirOwnSectionAndReturnsOneLevel() {
        var inDetail = false
        compose.setContent { WhereIsMyMoneyTheme { SettingsScreen { inDetail = it } } }
        fun click(label: String) = compose.onNodeWithText(label).performScrollTo().performClick()
        fun back() = compose.onNodeWithContentDescription("返回").performClick()

        compose.onNodeWithText("截图导入").assertIsDisplayed()
        compose.onNodeWithText("恢复备份").assertDoesNotExist()
        compose.onNodeWithText("清空支付诊断日志").assertDoesNotExist()
        click("账单管理")
        click("自动分类规则")
        back()
        compose.onNodeWithText("导入账单").assertIsDisplayed()
        compose.runOnIdle { check(inDetail) }
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        compose.onNodeWithText("截图导入").assertIsDisplayed()
        compose.runOnIdle { check(!inDetail) }

        click("备份与恢复")
        compose.onNodeWithText("完整备份").assertIsDisplayed()
        compose.onNodeWithText("恢复备份").assertIsDisplayed()
        compose.onNodeWithText("清空支付诊断日志").assertDoesNotExist()
        back()
        click("支付诊断")
        compose.onNodeWithText("导出支付诊断日志").assertIsDisplayed()
        compose.onNodeWithText("恢复备份").assertDoesNotExist()
        click("清空支付诊断日志")
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithText("清空本机诊断记录？").assertDoesNotExist()
        back()
        click("外观与主题")
        click("自定义主题")
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithText("皮肤").assertIsDisplayed()
        back()
        compose.onNodeWithText("截图导入").assertIsDisplayed()
    }

    @Test fun supportShowsOnlyTheSelectedPaymentCode() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        check(app.applicationInfo.loadLabel(app.packageManager).toString() == "图图记账本")
        compose.setContent { WhereIsMyMoneyTheme { SettingsScreen() } }
        compose.onNodeWithText("支持作者 · tutu").performScrollTo().performClick()
        compose.onNodeWithText("图图记账本 · tutu").assertIsDisplayed()
        compose.onNodeWithContentDescription("微信支付收款码").assertIsDisplayed()
        compose.onNodeWithContentDescription("支付宝收款码").assertDoesNotExist()
        compose.onNodeWithText("支付宝").performClick()
        compose.onNodeWithContentDescription("支付宝收款码").assertIsDisplayed()
        compose.onNodeWithContentDescription("微信支付收款码").assertDoesNotExist()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("支持作者 · tutu").assertIsDisplayed()
    }

    @Test fun pendingReviewStillAllowsAnotherImage() {
        val row = Transaction(amount = 12.0, merchant = "示例", source = "wechat", timestamp = 0L)
        val review = ReceiptImport.Review(row, 123L)
        check(ReceiptImport.pending.value == null)
        try {
            ReceiptImport.pending.offer(review)
            compose.setContent { WhereIsMyMoneyTheme { SettingsScreen() } }
            compose.onNodeWithText("确认待导入账单").assertIsDisplayed()
            compose.onNodeWithText("截图导入").assertIsEnabled()
            compose.onNodeWithText("账单管理").performScrollTo().performClick()
            compose.onNodeWithText("确认待导入账单").assertIsDisplayed()
            compose.onNodeWithText("从账单截图导入").assertIsEnabled()
            ReceiptImport.pending.compareAndSet(review, null)
            compose.waitUntil(5000) { compose.onAllNodesWithText("确认待导入账单").fetchSemanticsNodes().isEmpty() }
        } finally {
            ReceiptImport.pending.compareAndSet(review, null)
        }
    }
}
