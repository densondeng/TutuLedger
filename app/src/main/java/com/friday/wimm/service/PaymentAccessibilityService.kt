package com.friday.wimm.service

import android.accessibilityservice.AccessibilityButtonController
import android.accessibilityservice.AccessibilityService
import android.widget.Toast
import android.graphics.Bitmap
import com.friday.wimm.data.model.Transaction
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CancellationException
import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PaymentAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(Dispatchers.IO)

    companion object {
        private const val WECHAT_PACKAGE = "com.tencent.mm"
        private const val ALIPAY_PACKAGE = "com.eg.android.AlipayGphone"

    }

    private var registeredController: AccessibilityButtonController? = null
    private val buttonCallback = object : AccessibilityButtonController.AccessibilityButtonCallback() {
        override fun onClicked(controller: AccessibilityButtonController) {
            if (capturing) {
                Toast.makeText(this@PaymentAccessibilityService, "正在识别账单，请稍候", Toast.LENGTH_SHORT).show()
                return
            }
            manualRetry?.let { handler.removeCallbacks(it) }
            manualRetry = null
            val trace = PaymentDiagnostics.event(this@PaymentAccessibilityService, "侧边按钮", "点击，开始读取当前应用")
            readCurrentApp(trace)
        }

        override fun onAvailabilityChanged(controller: AccessibilityButtonController, available: Boolean) {
            PaymentDiagnostics.buttonAvailable.value = available
            PaymentDiagnostics.event(this@PaymentAccessibilityService, "侧边按钮", "系统可用=$available")
        }
    }
    private var capturing = false
    private var ocrPage = ""
    private val readPageText get() = prefs.getBoolean(ReceiptImport.READ_PAGE_TEXT, !ReceiptImport.supportsCapture)
    private val autoCapture get() = ReceiptImport.supportsCapture && prefs.getBoolean(ReceiptImport.AUTO_CAPTURE, true)
    private var recordedPage: Pair<String, Transaction>? = null
    private val prefs by lazy { getSharedPreferences("wimm_prefs", MODE_PRIVATE) }
    private var manualRetry: Runnable? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        PaymentDiagnostics.observing.value = true
        PaymentDiagnostics.event(this, "页面", "服务已连接")

        val info = serviceInfo
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        info.packageNames = arrayOf(WECHAT_PACKAGE, ALIPAY_PACKAGE)
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
        info.notificationTimeout = 200
        serviceInfo = info
        val controller = accessibilityButtonController
        registeredController?.unregisterAccessibilityButtonCallback(buttonCallback)
        controller.registerAccessibilityButtonCallback(buttonCallback, handler)
        registeredController = controller
        PaymentDiagnostics.buttonAvailable.value = controller.isAccessibilityButtonAvailable
        PaymentDiagnostics.event(this, "侧边按钮", "已注册 系统可用=" + controller.isAccessibilityButtonAvailable)
    }

    private val className = Regex("[A-Za-z_][A-Za-z0-9_$]*")
    private val resultClass = Regex("PayResult|PaySuccess|TransferResult|Remittance|TransferConfirm|LuckyMoneyDetail|WalletOffline|ScanPay|CashierResult", RegexOption.IGNORE_CASE)
    private val paymentClass = Regex("wallet|(?<!ali)pay|cashier|remit|transfer|qrcollect|collectmoney|scanresult", RegexOption.IGNORE_CASE)
    private var window = ""
    private var pageKey = ""
    private val scans = PaymentScanSchedule()
    private val lastSkipped = mutableMapOf<String, Long>()
    private var lastSnapshot: Int? = null
    private var delayed: Runnable? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        val channel = when (pkg) {
            WECHAT_PACKAGE -> "wechat"
            ALIPAY_PACKAGE -> "alipay"
            else -> return
        }
        if (event.isPassword) {
            stopPage()
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        val state = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (state) {
            val cls = event.className?.toString().orEmpty()
            val simple = cls.substringAfterLast('.').take(96).takeIf { className.matches(it) } ?: "unknown"
            val identity = "$pkg/${event.windowId}/$simple"
            if (identity != window) {
                recordedPage = null
                window = identity
                pageKey = ""
                lastSnapshot = null
                ocrPage = ""
                delayed?.let { handler.removeCallbacks(it) }
                delayed = null
            }
            val direct = resultClass.containsMatchIn(simple) || PaymentPageRules.isAlipayResult(channel, simple)
            // 只在已知结果页或支付相关窗口内取文字，跳过聊天、浏览器和输入窗口。
            if (!direct && (!paymentClass.containsMatchIn(simple) || simple == "AlipayLogin")) {
                val lastSkip = lastSkipped[identity]
                if (lastSkip == null || now - lastSkip > 30000) {
                    if (lastSkipped.size >= 32) lastSkipped.remove(lastSkipped.keys.first())
                    lastSkipped[identity] = now
                    PaymentDiagnostics.event(this, channel, "窗口未命中支付页 窗口=$simple 同类事件限频30秒")
                }
                return
            }
            if (pageKey.isEmpty()) {
                pageKey = "page_" + java.util.UUID.randomUUID()
                val useImage = autoCapture && PaymentCapture.eligible(channel, simple)
                val route = when {
                    useImage -> "自动截图"
                    readPageText -> "读取页面文字"
                    else -> "未开启文字读取或不支持自动截图"
                }
                val trace = PaymentDiagnostics.event(this, channel, "支付窗口=$simple 路径=$route")
                if (useImage && Build.VERSION.SDK_INT >= 34) {
                    ocrPage = pageKey
                    scheduleCapture(event.windowId, pkg, channel, pageKey, trace, 1)
                }
            }
        } else if (event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
            pageKey.isEmpty() || !window.startsWith("$pkg/${event.windowId}/")) return

        if (ocrPage == pageKey || !readPageText) return
        val id = event.windowId
        val key = pageKey
        val immediate = scans.shouldRead(key, now)
        if (immediate) {
            delayed?.let { handler.removeCallbacks(it) }
            delayed = null
            inspect(pkg, channel, id)
        }
        // 限频期间的事件共用一次补读，避免遗漏最后更新的金额或商户。
        if (delayed == null) {
            val task = Runnable {
                delayed = null
                if (key == pageKey && scans.shouldRead(key, android.os.SystemClock.elapsedRealtime())) {
                    inspect(pkg, channel, id)
                }
            }
            delayed = task
            handler.postDelayed(task, if (state && immediate) 650L else 360L)
        }
    }

    @RequiresApi(34)
    private fun scheduleCapture(id: Int, pkg: String, channel: String, key: String, trace: Long, attempt: Int) {
        if (key != pageKey || !autoCapture) return
        val delay = PaymentCapture.delayFor(attempt)
        if (delay == null) {
            val reason = "自动截图重试结束，未识别到有效支付"
            PaymentDiagnostics.event(this, channel, reason, trace)
            PaymentDiagnostics.report(System.currentTimeMillis(), channel, "accessibility", reason)
            if (readPageText) {
                ocrPage = ""
                inspect(pkg, channel, id)
            }
            return
        }
        val task = Runnable {
            delayed = null
            if (key != pageKey || !autoCapture) return@Runnable
            val previous = recordedPage?.takeIf { it.first == key }?.second
            if (previous != null && !previous.merchant.startsWith("未知")) return@Runnable
            val active = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused }
            if (active == null || active.id != id || capturing || manualRetry != null) {
                PaymentDiagnostics.event(this, channel, "OCR 第${attempt}次 窗口未就绪或正在识别", trace)
                // 新窗口可能尚未获得焦点。只等待原编号，绝不改截其他窗口。
                if (previous == null) scheduleCapture(id, pkg, channel, key, trace, attempt + 1)
                return@Runnable
            }
            captureReceipt(id, pkg, channel, key, trace, previous, manual = false, attempt = attempt)
        }
        delayed = task
        PaymentDiagnostics.event(this, channel, "OCR 第${attempt}次 等待=${delay}ms", trace)
        handler.postDelayed(task, delay)
    }

    private fun inspect(pkg: String, channel: String, windowId: Int) {
        val started = android.os.SystemClock.elapsedRealtime()
        if (!readPageText) return
        val node = rootInActiveWindow
        if (node == null || node.windowId != windowId || node.packageName?.toString() != pkg) {
            val reason = when {
                node == null -> "支付窗口暂无可读内容"
                node.windowId != windowId -> "支付窗口编号已变化"
                else -> "前台应用已切换"
            }
            PaymentDiagnostics.event(this, channel, reason)
            if (lastSnapshot == null) PaymentDiagnostics.report(System.currentTimeMillis(), channel, "accessibility", "支付页面不可读或已切换")
            return
        }
        val fields = collectFields(node)
        val text = fields.text
        val captureSafe = PaymentPageRules.allowsCapture(text, fields)
        if (text.isNotEmpty() && lastSnapshot == text.hashCode()) return
        val windowName = window.substringAfterLast('/')
        val event = PaymentDiagnostics.event(this, channel, "支付页面 触发=自动 窗口=$windowName " +
            fields.summary() + " 读取页面文字=true 读取耗时=${android.os.SystemClock.elapsedRealtime() - started}ms")
        if (text.isEmpty()) {
            val reason = fields.emptyReason()
            PaymentDiagnostics.event(this, channel, "跳过：$reason，OCR 未触发", event)
            if (lastSnapshot == null) PaymentDiagnostics.report(System.currentTimeMillis(), channel, "accessibility", reason)
            return
        }
        val key = pageKey
        val time = System.currentTimeMillis()
        val resultWindow = PaymentPageRules.isAlipayResult(channel, windowName)
        lastSnapshot = text.hashCode()
        val skip = when {
            PaymentPageRules.excludesPayment(text) -> "历史账单、未完成付款或敏感页面"
            resultWindow && !fields.complete -> "支付宝结果页含输入框或文字不完整"
            resultWindow && !captureSafe -> "支付宝结果页缺少完成标记"
            else -> null
        }
        if (skip != null) {
            PaymentDiagnostics.event(this, channel, "跳过：$skip，OCR 未触发", event)
            return
        }
        scope.launch {
            val saved = processPaymentPage(channel, time, key, event) {
                PaymentRules.parse(text, channel, "accessibility", time, key)
            } ?: return@launch
            withContext(Dispatchers.Main.immediate) {
                if (key == pageKey) recordedPage = key to saved
            }
        }
    }

    private fun collectFields(node: AccessibilityNodeInfo): PaymentPageFields {
        val fields = PaymentPageFields()
        fun collect(n: AccessibilityNodeInfo, depth: Int) {
            if (depth > 24) {
                fields.limited = true
                return
            }
            fields.visited++
            if (n.isPassword || n.isEditable) {
                fields.skippedInputs++
                return
            }
            if (n.isVisibleToUser) {
                fields.visible++
                fields.add(n.text)
                fields.add(n.contentDescription)
            }
            for (index in 0 until n.childCount) {
                if (fields.visited >= 240) {
                    fields.limited = true
                    break
                }
                val child = n.getChild(index) ?: continue
                collect(child, depth + 1)
            }
        }
        collect(node, 0)
        return fields
    }

    // 侧边栏可能暂时成为活动窗口。只选前台应用，不读取系统浮层、键盘或后台窗口。
    private fun currentApp(): AccessibilityWindowInfo? {
        val apps = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        return apps.singleOrNull { it.isFocused } ?: apps.singleOrNull { it.isActive }
            ?: rootInActiveWindow?.window?.takeIf { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
    }

    private fun readCurrentApp(trace: Long, targetId: Int? = null, attempt: Int = 1) {
        val started = android.os.SystemClock.elapsedRealtime()
        val app = currentApp()
        if (targetId != null && app != null && app.id != targetId) {
            ReceiptImport.failure(this, null, trace, "页面已切换，请重新点击侧边按钮")
            return
        }
        val node = app?.let { target -> target.root ?: rootInActiveWindow?.takeIf { it.windowId == target.id } }
        val enabled = prefs.getBoolean(ReceiptImport.ENABLE_CAPTURE, false)
        // 未授权侧边截图时，点击仍可单次读取文字。已授权时默认直接截图。
        val useText = readPageText || !enabled || !ReceiptImport.supportsCapture
        val fields = if (useText && node != null) collectFields(node) else PaymentPageFields()
        val text = fields.text
        val pkg = node?.packageName?.toString()
        val channel = when (pkg) {
            WECHAT_PACKAGE -> "wechat"
            ALIPAY_PACKAGE -> "alipay"
            else -> null
        }
        PaymentDiagnostics.event(this, "侧边按钮", "第${attempt}次 前台应用=${app != null} " +
            "可读=${node != null} ${fields.summary()} 侧边截图=$enabled 读取耗时=${android.os.SystemClock.elapsedRealtime() - started}ms", trace)
        val delay = if (useText) fields.retryDelay(attempt) else null
        if (delay != null) {
            val id = app?.id ?: targetId
            val task = Runnable {
                manualRetry = null
                readCurrentApp(trace, id, attempt + 1)
            }
            manualRetry = task
            handler.postDelayed(task, delay)
            return
        }
        if (app == null) {
            ReceiptImport.failure(this, null, trace, "未找到前台应用，请收起系统面板后重试")
            return
        }
        val now = System.currentTimeMillis()
        val previous = recordedPage?.takeIf { it.first == pageKey && window.startsWith("$pkg/${app.id}/") }?.second
        if (!useText && previous != null && Build.VERSION.SDK_INT >= 34) {
            if (previous.merchant.startsWith("未知")) {
                captureReceipt(app.id, pkg, channel, pageKey, trace, previous, manual = true)
            } else Toast.makeText(this, "本页已记账，无需重复导入", Toast.LENGTH_SHORT).show()
            return
        }
        if (previous != null && channel != null && PaymentPageRules.allowsCapture(text, fields)) {
            val current = PaymentRules.parse(text, channel, "accessibility", now, pageKey).bill
            if (current != null && previous.amount == current.amount && PaymentRules.compatible(previous, current)) {
                PaymentDiagnostics.event(this, channel, "本页已记账，跳过重复导入", trace)
                if (enabled && previous.merchant.startsWith("未知") && Build.VERSION.SDK_INT >= 34) {
                    captureReceipt(app.id, pkg, channel, pageKey, trace, previous, manual = true)
                } else Toast.makeText(this, "本页已记账，无需重复导入", Toast.LENGTH_SHORT).show()
                return
            }
        }
        val draft = ReceiptParser.draft(text.split(" | ", "\n"), channel, now)
        if (draft != null && draft.amount > 0 && draft.timestamp > 0 && draft.merchant.isNotBlank() &&
            draft.type.isNotBlank() && draft.source.isNotBlank()) {
            PaymentDiagnostics.event(this, "侧边按钮", "页面文字完整，直接预览", trace)
            ReceiptImport.preview(this, draft, trace)
            return
        }
        val reason = when {
            fields.skippedInputs > 0 || text.contains("密码") || text.contains("验证码") || text.contains("安全码") ->
                "当前页面包含输入框或敏感信息，已跳过截图"
            Build.VERSION.SDK_INT < 34 -> "未读到完整账单，可从设置 → 账单管理选择图片"
            !enabled -> "未读到完整账单，可在设置 → 自动识别开启「侧边按钮截图识别」"
            capturing -> "正在识别账单，请稍后重试"
            else -> null
        }
        if (reason != null) {
            PaymentDiagnostics.event(this, "侧边按钮", "OCR 跳过：$reason", trace)
            if (draft != null) ReceiptImport.preview(this, draft, trace)
            else ReceiptImport.failure(this, channel, trace, reason)
            return
        }
        if (Build.VERSION.SDK_INT >= 34) {
            if (ocrPage == pageKey && window.startsWith("$pkg/${app.id}/")) {
                delayed?.let { handler.removeCallbacks(it) }
                delayed = null
            }
            captureReceipt(app.id, pkg, channel, pageKey, trace, null, manual = true, draft = draft)
        }
    }

    @RequiresApi(34)
    private fun captureReceipt(id: Int, pkg: String?, channel: String?, key: String, trace: Long,
        original: Transaction?, manual: Boolean, draft: Transaction? = null, attempt: Int = 1) {
        val setting = if (manual) ReceiptImport.ENABLE_CAPTURE else ReceiptImport.AUTO_CAPTURE
        fun currentWindow(): Boolean {
            if (!prefs.getBoolean(setting, !manual)) return false
            if ((!manual || original != null) && key != pageKey) return false
            if (windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }) return false
            val input = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (input?.windowId == id && (input.isPassword || input.isEditable)) return false
            if (manual) {
                val app = currentApp() ?: return false
                if (app.id != id) return false
                val root = app.root ?: rootInActiveWindow?.takeIf { it.windowId == id }
                return pkg == null || root?.packageName?.toString() == pkg
            }
            // 由支付事件绑定包名和窗口编号。即使微信未提供可读节点也能截取该前台窗口。
            return window.startsWith("$pkg/$id/") && windows.any {
                it.id == id && it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused
            }
        }
        fun retry() {
            if (!manual && original == null && pkg != null && channel != null) scheduleCapture(id, pkg, channel, key, trace, attempt + 1)
        }
        fun failure(reason: String, retryable: Boolean = false) {
            capturing = false
            if (draft != null && currentWindow()) {
                PaymentDiagnostics.event(this, "侧边按钮", "$reason，使用已读取的文字", trace)
                ReceiptImport.preview(this, draft, trace)
            } else if (manual) ReceiptImport.failure(this, channel, trace, reason)
            else {
                PaymentDiagnostics.event(this, channel ?: "页面", "OCR $reason", trace)
                if (retryable) retry()
            }
        }
        if (!currentWindow()) {
            failure("页面或设置已变化，已放弃截图")
            return
        }
        capturing = true
        val trigger = if (manual) "手动" else "自动"
        val purpose = when {
            original != null -> "金额已识别，缺少商户"
            !manual -> "自动记账 第${attempt}次"
            else -> "核对账单"
        }
        PaymentDiagnostics.event(this, channel ?: "侧边按钮", "OCR ${trigger}请求账单窗口截图 原因=$purpose", trace)
        if (manual) Toast.makeText(this, "正在识别当前账单…", Toast.LENGTH_SHORT).show()
        val callback = object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                val buffer = result.hardwareBuffer
                if (!currentWindow()) {
                    buffer.close()
                    failure("页面或设置已变化，已放弃截图")
                    return
                }
                // 回调在主线程，先接管资源，再把像素复制移至后台。取消时也必须释放截图。
                scope.launch(Dispatchers.Main.immediate, start = CoroutineStart.UNDISPATCHED) {
                    var copy: Bitmap? = null
                    try {
                        val started = android.os.SystemClock.elapsedRealtime()
                        buffer.use {
                            withContext(Dispatchers.Default) {
                                val hardware = Bitmap.wrapHardwareBuffer(it, result.colorSpace)
                                try {
                                    copy = hardware?.copy(Bitmap.Config.ARGB_8888, false)
                                } finally {
                                    hardware?.recycle()
                                }
                            }
                        }
                        val bitmap = copy
                        if (bitmap == null || !currentWindow()) {
                            failure(if (bitmap == null) "窗口截图无法读取" else "页面或设置已变化，已放弃截图", bitmap == null)
                            return@launch
                        }
                        PaymentDiagnostics.event(this@PaymentAccessibilityService, "性能",
                            "截图复制耗时=${android.os.SystemClock.elapsedRealtime() - started}ms", trace)
                        if (!manual && original == null) {
                            val source = requireNotNull(channel)
                            val now = System.currentTimeMillis()
                            val start = android.os.SystemClock.elapsedRealtime()
                            val result = withContext(Dispatchers.Default) {
                                val analysis = ReceiptImport.analyzeImage(bitmap, this@PaymentAccessibilityService, trace)
                                val parsed = PaymentCapture.parse(analysis.lines, source, now, key, analysis.layout)
                                RecognitionSamples.save(this@PaymentAccessibilityService, trace, bitmap, analysis,
                                    "自动截图第${attempt}次", source, parsed.bill, parsed.reason)
                                parsed
                            }
                            val elapsed = android.os.SystemClock.elapsedRealtime() - start
                            PaymentDiagnostics.event(this@PaymentAccessibilityService, source,
                                "OCR 自动记账 第${attempt}次 耗时=${elapsed}ms ${result.reason}", trace)
                            if (!currentWindow()) {
                                failure("识别期间窗口或设置变化，放弃结果")
                                return@launch
                            }
                            val bill = result.bill
                            if (bill == null) {
                                if (result.retry) retry()
                                else PaymentDiagnostics.report(now, source, "accessibility", result.reason)
                                return@launch
                            }
                            val saved = withContext(Dispatchers.IO) {
                                processPaymentPage(source, now, key, trace) {
                                    PaymentRules.Decision("OCR 已确认支付成功和金额 商户=${!bill.merchant.startsWith("未知")}", bill)
                                }
                            }
                            if (saved != null && pageKey == key) {
                                recordedPage = key to saved
                                // 已入账时只允许再补一次商户，计入同一窗口的截图次数。
                                if (saved.merchant.startsWith("未知") && PaymentCapture.delayFor(attempt + 1) != null) retry()
                            }
                            return@launch
                        }
                        copy = null // 后续由 recognize 在识别结束时释放。
                        val filled = ReceiptImport.recognize(this@PaymentAccessibilityService, bitmap, channel, trace,
                            original, setting, draft, ::currentWindow)
                        if (filled != null && recordedPage?.first == key) recordedPage = key to filled
                        if (manual && original != null) {
                            val message = if (filled != null) "已补全本笔商户" else "本页已记账，未能补全商户"
                            Toast.makeText(this@PaymentAccessibilityService, message, Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failure("窗口截图处理失败", retryable = true)
                    } finally {
                        copy?.recycle()
                        capturing = false
                    }
                }
            }

            override fun onFailure(errorCode: Int) {
                val message = when (errorCode) {
                    ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> "该页面禁止截图，请使用账单文件导入"
                    ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "点击太快，请稍后再试"
                    ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> "请检查无障碍服务授权"
                    ERROR_TAKE_SCREENSHOT_INVALID_WINDOW -> "窗口已切换，请返回账单详情"
                    else -> "截图失败，请尝试从账单管理选择图片"
                }
                PaymentDiagnostics.event(this@PaymentAccessibilityService, channel ?: "侧边按钮", "截图失败 代码=$errorCode", trace)
                failure(message, errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT ||
                    errorCode == ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR)
            }
        }
        try {
            takeScreenshotOfWindow(id, mainExecutor, callback)
        } catch (_: Exception) {
            callback.onFailure(ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR)
        }
    }

    private fun stopPage() {
        pageKey = ""
        window = ""
        ocrPage = ""
        recordedPage = null
        manualRetry?.let { handler.removeCallbacks(it) }
        manualRetry = null
        delayed?.let { handler.removeCallbacks(it) }
        delayed = null
    }

    override fun onInterrupt() {
        stopPage()
        PaymentDiagnostics.event(this, "页面", "服务中断")
    }

    override fun onDestroy() {
        stopPage()
        scope.cancel()
        registeredController?.unregisterAccessibilityButtonCallback(buttonCallback)
        registeredController = null
        PaymentDiagnostics.buttonAvailable.value = false
        PaymentDiagnostics.observing.value = false
        PaymentDiagnostics.event(this, "页面", "服务销毁")
        super.onDestroy()
    }
}
