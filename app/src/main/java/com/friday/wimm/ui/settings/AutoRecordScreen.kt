package com.friday.wimm.ui.settings

import com.friday.wimm.service.PaymentDiagnostics
import com.friday.wimm.service.ReceiptImport
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.friday.wimm.ui.theme.ThemeTopBar
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoRecordScreen(
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current

    val prefs = remember { context.getSharedPreferences("wimm_prefs", android.content.Context.MODE_PRIVATE) }
    var captureEnabled by remember { mutableStateOf(prefs.getBoolean(ReceiptImport.ENABLE_CAPTURE, false)) }
    val supportsCapture = ReceiptImport.supportsCapture
    var autoCapture by remember { mutableStateOf(supportsCapture && prefs.getBoolean(ReceiptImport.AUTO_CAPTURE, true)) }
    var readPageText by remember { mutableStateOf(prefs.getBoolean(ReceiptImport.READ_PAGE_TEXT, !supportsCapture)) }
    val observing by PaymentDiagnostics.observing.collectAsState()
    val buttonAvailable by PaymentDiagnostics.buttonAvailable.collectAsState()
    val recent by PaymentDiagnostics.recent.collectAsState()
    var accessibilityEnabled by remember { mutableStateOf(false) }

    // 刷新状态的函数
    fun refreshStatus() {
        accessibilityEnabled = PaymentDiagnostics.pageAccess(context)
    }

    // 生命周期监听 - 每次页面可见时刷新
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                refreshStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(observing) {
        refreshStatus()
    }

    // 动画
    var contentVisible by remember { mutableStateOf(false) }
    val contentAlpha by animateFloatAsState(
        targetValue = if (contentVisible) 1f else 0f,
        animationSpec = tween(400), label = "contentAlpha"
    )
    val contentOffsetY by animateFloatAsState(
        targetValue = if (contentVisible) 0f else 40f,
        animationSpec = tween(400, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)),
        label = "contentOffsetY"
    )
    LaunchedEffect(Unit) { contentVisible = true }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            ThemeTopBar(
                title = { Text("自动识别") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { refreshStatus() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新状态")
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .alpha(contentAlpha)
                .offset(y = contentOffsetY.dp)
                .padding(16.dp)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("最近一次识别", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    val reading = recent
                    if (reading == null) {
                        Text("本次启动后暂无识别结果。扫码付款后，在支付成功页稍停片刻，再回来查看。")
                    } else {
                        val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date(reading.time))
                        Text("$time · ${reading.channel} · ${reading.origin}", style = MaterialTheme.typography.bodySmall)
                        Text(reading.result)
                    }
                }
            }

            ServiceCard(
                title = "支付页面识别", granted = accessibilityEnabled, connected = observing,
                action = Settings.ACTION_ACCESSIBILITY_SETTINGS,
                description = "扫码付款时，尝试从微信或支付宝的支付成功页读取实付金额和商户。部分页面可能隐藏这些信息。\n\n在系统无障碍设置的「已下载的应用」中选择本应用，开启服务后返回。\n\n" +
                    (if (buttonAvailable) "点侧边按钮即可读取当前应用的单笔账单，核对后导入。"
                    else "需要手动识别时，请在系统无障碍快捷方式中把本应用分配给无障碍按钮。") +
                    "自动记账会跳过超过 2 分钟的交易。历史账单可点侧边按钮导入。"
            )
            Card(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("自动截图记账", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Switch(checked = autoCapture, enabled = supportsCapture, onCheckedChange = {
                            autoCapture = it
                            prefs.edit().putBoolean(ReceiptImport.AUTO_CAPTURE, it).apply()
                        })
                    }
                    Text("Android 14 及以上默认开启。检测到支持的微信或支付宝支付窗口后，仅截取该窗口，在本机识别并释放图片。最多尝试 5 次，确认支付成功和金额后记账。商户缺失时可用剩余次数补一次。",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            Card(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("自动读取页面文字", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Switch(checked = readPageText, onCheckedChange = {
                            readPageText = it
                            prefs.edit().putBoolean(ReceiptImport.READ_PAGE_TEXT, it).apply()
                        })
                    }
                    Text(if (supportsCapture) "默认关闭。开启后，在不支持自动截图的支付窗口或截图重试用尽时，尝试读取页面提供的文字。"
                        else "此系统不支持单窗口截图，默认使用页面文字识别。",
                        style = MaterialTheme.typography.bodySmall)
                    if (!autoCapture && !readPageText) {
                        Text("两种自动识别方式均已关闭，付款后不会自动记账。")
                    }
                }
            }
            Card(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("侧边按钮截图识别", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Switch(checked = captureEnabled, enabled = supportsCapture, onCheckedChange = {
                            captureEnabled = it
                            prefs.edit().putBoolean(ReceiptImport.ENABLE_CAPTURE, it).apply()
                        })
                    }
                    Text("此开关独立控制手动截图，默认关闭。关闭时点击只读当前应用的可见文字。开启后默认直接截取当前应用窗口，若同时开启文字读取则先读文字。图片仅在本机识别，用后释放。请勿在聊天或密码页使用。",
                        style = MaterialTheme.typography.bodySmall)
                    if (android.os.Build.VERSION.SDK_INT < 34) {
                        Text("此系统不支持指定窗口截图。可从「设置 → 账单管理」选择已有图片。")
                    }
                }
            }
            Card(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("已授权但一直未连接？", style = MaterialTheme.typography.titleSmall)
                    Text("先点右上角刷新。若仍未连接，请检查系统自启动权限和后台省电限制。可在「设置 → 支付诊断」导出日志。",
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = {
                        try {
                            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        } catch (_: Exception) {
                            context.startActivity(Intent(Settings.ACTION_SETTINGS))
                        }
                    }) { Text("打开电池优化设置") }
                }
            }

            // 隐私说明
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "隐私说明",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    Text(
                        text = "仅在本机处理支付页面、点击侧边按钮时读取的当前应用文字和已授权的截图。诊断日志记录窗口名称、字段数量和识别结果。可在支付诊断中分别开启原文记录和截图样本保存。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ServiceCard(title: String, granted: Boolean, connected: Boolean, action: String, description: String) {
    val context = LocalContext.current
    var wasConnected by remember { mutableStateOf(false) }
    LaunchedEffect(granted, connected) {
        if (connected || !granted) wasConnected = connected
    }
    val status = when {
        !granted -> "未授权"
        connected -> "已授权 · 运行中"
        wasConnected -> "已授权 · 连接已断开"
        else -> "已授权 · 等待连接"
    }
    Card(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(status, style = MaterialTheme.typography.bodySmall,
                        color = if (granted && connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                }
                OutlinedButton(onClick = {
                    try {
                        context.startActivity(Intent(action))
                    } catch (_: Exception) {
                        context.startActivity(Intent(Settings.ACTION_SETTINGS))
                    }
                }) { Text("去设置") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
