package com.friday.wimm.ui.transaction

import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.friday.wimm.service.PaymentDiagnostics
import com.friday.wimm.service.ReceiptImport
import com.friday.wimm.ui.theme.WhereIsMyMoneyTheme

class ReceiptReviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val item = ReceiptImport.pending.value
        if (item == null) {
            finish()
            return
        }
        fun close(message: String) {
            PaymentDiagnostics.event(this, "账单识别", message, item.trace)
            if (item.bill.source.isNotBlank()) {
                PaymentDiagnostics.report(System.currentTimeMillis(), item.bill.source, "manual", message)
            }
            ReceiptImport.pending.compareAndSet(item, null)
            finish()
        }
        setContent {
            WhereIsMyMoneyTheme {
                TransactionEditor(item.bill, onDismiss = { close("已取消导入") }, onChanged = {
                    Toast.makeText(this, "已导入一笔账单", Toast.LENGTH_SHORT).show()
                    close("已确认导入")
                })
            }
        }
    }
}
