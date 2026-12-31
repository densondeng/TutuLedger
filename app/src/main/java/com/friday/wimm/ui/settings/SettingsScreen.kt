package com.friday.wimm.ui.settings

import com.friday.wimm.R
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.friday.wimm.service.PaymentDiagnostics
import com.friday.wimm.MyApplication
import com.friday.wimm.service.ReceiptImport
import com.friday.wimm.ui.transaction.ReceiptReviewActivity
import kotlinx.coroutines.launch
import com.friday.wimm.ui.cards.CategoryManageScreen
import com.friday.wimm.ui.import_screen.ImportScreen
import com.friday.wimm.ui.import_screen.ImportViewModel
import com.friday.wimm.ui.permissions.PermissionsScreen
import com.friday.wimm.ui.theme.*
import java.time.LocalDate

private enum class SettingsPage(val parent: SettingsPage? = null) {
    MAIN, BILLS, APPEARANCE, AUTO, PERMISSIONS, BACKUP, DIAGNOSTICS, SUPPORT, ICONS,
    IMPORT(BILLS), CATEGORIES(BILLS), RULES(BILLS), THEME(APPEARANCE)
}

@Composable
fun SettingsScreen(onSubPageChanged: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val app = context.applicationContext as MyApplication
    val model: ImportViewModel = viewModel(factory = ImportViewModel.Factory(app.transactionRepository))
    val export by model.exportState.collectAsState()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) model.exportToUri(app, uri)
    }
    val scope = rememberCoroutineScope()
    val pending by ReceiptImport.pending.collectAsState()
    var reading by remember { mutableStateOf(false) }
    val picture = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            reading = true
            try {
                ReceiptImport.fromImage(context, uri)
            } finally {
                reading = false
            }
        }
    }
    var page by rememberSaveable { mutableStateOf(SettingsPage.MAIN) }
    val mainScroll = rememberScrollState()
    val billScroll = rememberScrollState()
    val appearanceScroll = rememberScrollState()
    val back = { page = page.parent ?: SettingsPage.MAIN }
    val chooseImage = { picture.launch("image/*") }
    val review = {
        context.startActivity(Intent(context, ReceiptReviewActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    LaunchedEffect(page) { onSubPageChanged(page != SettingsPage.MAIN) }
    LaunchedEffect(export.message) {
        export.message?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            model.clearExportResult()
        }
    }
    when (page) {
        SettingsPage.SUPPORT -> return SupportAuthorScreen(back)
        SettingsPage.ICONS -> return AppIconScreen(onBack = back)
        SettingsPage.THEME -> return CustomThemeScreen(onBack = back)
        SettingsPage.AUTO -> return AutoRecordScreen(onBack = back)
        SettingsPage.PERMISSIONS -> return PermissionsScreen(onAllGranted = back, onBack = back)
        SettingsPage.IMPORT -> return ImportScreen(onBack = back)
        SettingsPage.RULES -> return CategoryRuleScreen(onBack = back)
        SettingsPage.CATEGORIES -> return CategoryManageScreen(onBack = back)
        SettingsPage.BACKUP, SettingsPage.DIAGNOSTICS ->
            return DataTools(app, diagnostics = page == SettingsPage.DIAGNOSTICS, onBack = back)
        SettingsPage.APPEARANCE -> return AppearanceSettings(appearanceScroll, back) { page = SettingsPage.THEME }
        SettingsPage.BILLS -> return SettingsDetail("账单管理", back, billScroll) {
            if (pending != null) PendingBill(review)
            SettingsGroup("导入与导出") {
                SettingsRow("从账单截图导入", if (reading) "正在本机识别…" else "选择一张交易详情图，核对后入账", !reading, onClick = chooseImage)
                HorizontalDivider()
                SettingsRow("导入账单", "微信、支付宝账单文件和导入记录") { page = SettingsPage.IMPORT }
                HorizontalDivider()
                SettingsRow("导出账单", if (export.busy) "正在保存…" else "将全部交易明细保存为 CSV 表格", !export.busy) {
                    launcher.launch("${app.getString(R.string.app_name)}-交易明细-" + LocalDate.now() + ".csv")
                }
            }
            SettingsGroup("分类与规则") {
                SettingsRow("管理分类", "增删分类，设置商户的默认分类") { page = SettingsPage.CATEGORIES }
                HorizontalDivider()
                SettingsRow("自动分类规则", "编辑商户和关键词，导入或导出规则") { page = SettingsPage.RULES }
            }
        }
        SettingsPage.MAIN -> Unit
    }

    val appearance = LocalAppearance.current
    val theme = if (appearance.useCustomTheme) appearance.customTheme?.name else null
    val observing by PaymentDiagnostics.observing.collectAsState()
    var granted by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = PaymentDiagnostics.pageAccess(context) }
    val status = when {
        observing -> "运行中"
        granted -> "等待连接"
        else -> "未授权"
    }
    Column(Modifier.fillMaxSize().verticalScroll(mainScroll).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ThemeMark()
            Text("设置", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            FilledTonalButton(onClick = chooseImage, enabled = !reading) {
                if (reading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (reading) "识别中…" else "截图导入")
            }
        }
        if (pending != null) PendingBill(review)
        SettingsGroup("记账与显示") {
            SettingsRow("自动识别", "支付页面、侧边按钮与截图", icon = Icons.Default.Search, status = status) {
                page = SettingsPage.AUTO
            }
            HorizontalDivider(Modifier.padding(start = 62.dp))
            SettingsRow("账单管理", "导入导出、分类与商户规则", icon = Icons.AutoMirrored.Filled.List) {
                page = SettingsPage.BILLS
            }
            HorizontalDivider(Modifier.padding(start = 62.dp))
            SettingsRow("外观与主题", listOfNotNull(appearance.skin.title, appearance.mode.title, theme).joinToString(" · "),
                icon = Icons.Default.Edit) { page = SettingsPage.APPEARANCE }
            HorizontalDivider(Modifier.padding(start = 62.dp))
            SettingsRow("应用图标", "6 款线条小狗，默认使用兔耳小狗", icon = Icons.Default.Face) {
                page = SettingsPage.ICONS
            }
        }
        SettingsGroup("数据与支持") {
            SettingsRow("备份与恢复", "换机迁移、恢复旧账本", icon = Icons.Default.Refresh) {
                page = SettingsPage.BACKUP
            }
            HorizontalDivider(Modifier.padding(start = 62.dp))
            SettingsRow("权限设置", "无障碍、后台运行与提醒", icon = Icons.Default.Lock) {
                page = SettingsPage.PERMISSIONS
            }
            HorizontalDivider(Modifier.padding(start = 62.dp))
            SettingsRow("支付诊断", "排查漏记、导出识别日志", icon = Icons.Default.Build) {
                page = SettingsPage.DIAGNOSTICS
            }
        }
        TextButton(onClick = { page = SettingsPage.SUPPORT }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Icon(Icons.Default.FavoriteBorder, null, Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("支持作者 · " + stringResource(R.string.app_author))
        }
    }
}

@Composable
private fun SupportAuthorScreen(onBack: () -> Unit) {
    var wechat by rememberSaveable { mutableStateOf(true) }
    val channel = if (wechat) "微信支付" else "支付宝"
    SettingsDetail("支持作者", onBack) {
        Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 340.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.app_name) + " · " + stringResource(R.string.app_author),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("感谢你的支持，赞赏完全自愿。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("微信支付", "支付宝").forEachIndexed { index, title ->
                    SegmentedButton(selected = wechat == (index == 0), onClick = { wechat = index == 0 },
                        shape = SegmentedButtonDefaults.itemShape(index, 2)) { Text(title) }
                }
            }
            Surface(shape = MaterialTheme.shapes.large, color = androidx.compose.ui.graphics.Color.White) {
                Image(painterResource(if (wechat) R.drawable.support_wechat else R.drawable.support_alipay),
                    contentDescription = channel + "收款码", modifier = Modifier.fillMaxWidth().aspectRatio(1f))
            }
            Text("可截图后在" + (if (wechat) "微信" else "支付宝") + "「扫一扫」中从相册选择，付款前请核对收款人。",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PendingBill(onReview: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.large) {
        SettingsRow("确认待导入账单", "有交易等待核对，确认后才会入账", icon = Icons.Default.CheckCircle, onClick = onReview)
    }
}

@Composable
internal fun SettingsDetail(title: String, onBack: () -> Unit,
    scroll: ScrollState = rememberScrollState(),
    backEnabled: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    BackHandler { if (backEnabled) onBack() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, enabled = backEnabled) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
            }
            ThemeMark()
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
    }
}

@Composable
private fun SettingsGroup(label: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
            Column(content = content)
        }
    }
}

@Composable
private fun AppearanceSettings(scroll: ScrollState, onBack: () -> Unit, onTheme: () -> Unit) {
    val appearance = LocalAppearance.current
    SettingsDetail("外观与主题", onBack, scroll) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("皮肤", style = MaterialTheme.typography.titleMedium)
                Text("选择皮肤后，页面背景和交易详情样式会一起切换。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Skin.entries.chunked(2).forEach { skins ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        skins.forEach { skin ->
                            val selected = !appearance.useCustomTheme && appearance.skin == skin
                            Surface(
                                modifier = Modifier.weight(1f).selectable(selected, role = Role.RadioButton,
                                    onClick = {
                                        if (appearance.useCustomTheme) appearance.applyTheme(null)
                                        appearance.select(skin = skin)
                                    }),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(if (selected) 2.dp else 1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Column {
                                    SkinArt(skin, Modifier.fillMaxWidth().aspectRatio(348f / 192f))
                                    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(skin.title, fontWeight = FontWeight.SemiBold)
                                            Text(skin.detailLayout.title, style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        if (selected) Icon(Icons.Default.Check, "已选", Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
                Text("显示模式", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LedgerDisplayMode.entries.forEach { mode ->
                        val selected = appearance.mode == mode
                        Surface(
                            modifier = Modifier.weight(if (mode == LedgerDisplayMode.SYSTEM) 1.5f else 1f)
                                .selectable(selected, role = Role.RadioButton, onClick = { appearance.select(mode = mode) }),
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.background
                        ) {
                            Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                                Text(mode.title, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            val active = if (appearance.useCustomTheme) appearance.customTheme?.name else null
            SettingsRow("自定义主题", (active ?: "皮肤默认配色") + " · 编辑、导入或导出") {
                onTheme()
            }
            if (active != null) {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    EditorToggle("简化视觉效果", appearance.simpleEffects, appearance::simplify)
                }
                TextButton(onClick = { appearance.applyTheme(null) }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text("恢复默认配色")
                }
            }
        }
    }
}

@Composable
internal fun SettingsRow(title: String, detail: String, enabled: Boolean = true, icon: ImageVector? = null,
    status: String? = null, destructive: Boolean = false, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, color = androidx.compose.ui.graphics.Color.Transparent) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = if (icon != null) 10.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Surface(Modifier.size(36.dp), shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleMedium,
                        color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    if (status != null) {
                        Spacer(Modifier.width(8.dp))
                        Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                            Text(status, Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
