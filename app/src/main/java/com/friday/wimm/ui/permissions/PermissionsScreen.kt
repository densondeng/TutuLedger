package com.friday.wimm.ui.permissions

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.friday.wimm.ui.theme.ThemeTopBar
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.friday.wimm.service.PaymentDiagnostics

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionsScreen(onAllGranted: () -> Unit, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isMiui = remember { isMiui() }

    // 返回键处理
    BackHandler {
        if (onBack != null) onBack() else onAllGranted()
    }

    // 可检测的权限状态
    val reminders = remember { context.getSystemService(android.app.NotificationManager::class.java) }
    var notificationGranted by remember { mutableStateOf(reminders.areNotificationsEnabled()) }
    var pageEnabled by remember { mutableStateOf(PaymentDiagnostics.pageAccess(context)) }

    // 仅在用户选择开启重启提醒时请求发送权限。
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationGranted = granted
    }

    // 从设置返回时刷新状态
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationGranted = reminders.areNotificationsEnabled()
                pageEnabled = PaymentDiagnostics.pageAccess(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 首次弹窗提示
    var showTipDialog by remember { mutableStateOf(onBack == null) }

    // 动画状态
    var contentVisible by remember { mutableStateOf(false) }
    val contentAlpha by animateFloatAsState(
        targetValue = if (contentVisible) 1f else 0f,
        animationSpec = tween(500, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)),
        label = "contentAlpha"
    )
    val contentOffsetY by animateFloatAsState(
        targetValue = if (contentVisible) 0f else 60f,
        animationSpec = tween(600, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)),
        label = "contentOffsetY"
    )

    LaunchedEffect(Unit) {
        contentVisible = true
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            ThemeTopBar(
                title = { Text("权限设置") },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
                .alpha(contentAlpha)
                .offset(y = contentOffsetY.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "自动记账需要开启支付页面识别。只导入账单文件或图片时，可以跳过。",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(bottom = 8.dp)
            )

            // 重要提示
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer
                )
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        Icons.Default.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            "重要提示",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "开启无障碍服务后，付款时请在微信或支付宝的支付成功页稍停片刻。若未入账，可点侧边按钮识别，或在账单管理中导入截图。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }

            PermissionItem(
                title = "支付页面识别",
                description = "在系统无障碍设置中选择本应用，读取支付结果",
                granted = pageEnabled,
                onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            )

            PermissionItem(
                title = "重启提醒（可选）",
                description = "设备重启后，若无障碍服务已关闭，发送提醒",
                granted = notificationGranted,
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    }
                }
            )

            // MIUI 专属权限（无法自动检测，只能引导跳转）
            if (isMiui) {
                Text(
                    "后台保活设置",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp)
                )

                // 自启动
                MiuiPermissionItem(
                    title = "自启动权限",
                    description = "允许app在后台自动启动",
                    onClick = { openMiuiAutoStart(context) }
                )

                // 后台弹出界面
                MiuiPermissionItem(
                    title = "后台弹出界面",
                    description = "允许点击侧边按钮后打开账单核对页",
                    onClick = { openMiuiPermissionDetail(context) }
                )

                // 省电策略
                MiuiPermissionItem(
                    title = "省电策略",
                    description = "设置为无限制，防止被系统杀后台",
                    onClick = { openMiuiBatterySettings(context) }
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            if (onBack != null) {
                // 从设置页面进入，只显示返回按钮
                Button(
                    onClick = onBack,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("返回设置")
                }
            } else {
                // 首次进入
                Button(
                    onClick = onAllGranted,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("完成，进入应用")
                }

                OutlinedButton(
                    onClick = onAllGranted,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("稍后设置，先看看")
                }
            }
        }
    }

    // 首次进入弹窗提示
    if (showTipDialog) {
        AlertDialog(
            onDismissRequest = { showTipDialog = false },
            icon = { Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary) },
            title = { Text("自动记账说明") },
            text = {
                Text(
                    "开启无障碍服务后，Android 14 及以上默认在检测到指定微信或支付宝支付窗口时截取该窗口，最多尝试 5 次。在本机确认支付成功和金额后记账，默认不保存截图，可在支付诊断中开启样本保存。旧系统默认读取页面文字。可在「设置 → 自动识别」关闭。\n\n" +
                    "点击侧边按钮时，会读取当前应用的可见文字，生成账单供你核对。侧边按钮截图识别需在「设置 → 自动识别」中另行开启。"
                )
            },
            confirmButton = {
                TextButton(onClick = { showTipDialog = false }) {
                    Text("知道了")
                }
            }
        )
    }
}

@Composable
private fun PermissionItem(
    title: String,
    description: String,
    granted: Boolean,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (granted)
                MaterialTheme.colorScheme.primaryContainer
            else
                MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Medium, fontSize = 16.sp)
                Spacer(modifier = Modifier.height(4.dp))
                Text(description, style = MaterialTheme.typography.bodySmall)
            }
            if (granted) {
                Icon(Icons.Default.Check, "已开启", tint = MaterialTheme.colorScheme.primary)
            } else {
                Button(onClick = onClick) { Text("去开启") }
            }
        }
    }
}

@Composable
private fun MiuiPermissionItem(
    title: String,
    description: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Medium, fontSize = 16.sp)
                Spacer(modifier = Modifier.height(4.dp))
                Text(description, style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(onClick = onClick) { Text("去设置") }
        }
    }
}

// ============ 工具方法 ============

private fun isMiui(): Boolean {
    return try {
        val clazz = Class.forName("android.os.SystemProperties")
        val method = clazz.getMethod("get", String::class.java, String::class.java)
        val value = method.invoke(null, "ro.miui.ui.version.name", "") as String
        value.isNotEmpty()
    } catch (e: Exception) {
        false
    }
}

private fun openMiuiAutoStart(context: Context) {
    try {
        val intent = Intent().apply {
            component = ComponentName(
                "com.miui.securitycenter",
                "com.miui.securitycenter.ui.settings.AppStartupSettingsActivity"
            )
            putExtra("package", context.packageName)
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        try {
            val intent = Intent("miui.intent.action.OP_AUTO_START").apply {
                putExtra("package", context.packageName)
            }
            context.startActivity(intent)
        } catch (e2: Exception) {
            openAppDetails(context)
        }
    }
}

private fun openMiuiPermissionDetail(context: Context) {
    try {
        val intent = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
            component = ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.permissions.PermissionAppsModifyActivity"
            )
            putExtra("packageName", context.packageName)
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        openAppDetails(context)
    }
}

private fun openMiuiBatterySettings(context: Context) {
    try {
        val intent = Intent().apply {
            component = ComponentName(
                "com.miui.securitycenter",
                "com.miui.power.ui.PowerSettingsActivity"
            )
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        openAppDetails(context)
    }
}

private fun openAppDetails(context: Context) {
    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.parse("package:${context.packageName}")
    })
}
