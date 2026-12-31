package com.friday.wimm.ui.settings

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

@Composable
internal fun AppIconScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val manager = remember(context) { AppIconManager(context) }
    var current by remember { mutableStateOf(manager.currentIcon()) }
    var selectedName by rememberSaveable { mutableStateOf(current.name) }
    var applying by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val selected = AppIcon.valueOf(selectedName)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { current = manager.currentIcon() }

    SettingsDetail("应用图标", onBack, backEnabled = !applying) {
        Text("挑一只喜欢的小狗，作为手机桌面上的应用图标。",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("当前使用 ${current.name} · ${current.title}", style = MaterialTheme.typography.titleMedium)
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppIcon.entries.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { icon ->
                        val checked = icon == selected
                        Surface(
                            modifier = Modifier.weight(1f).selectable(checked, enabled = !applying,
                                role = Role.RadioButton, onClick = {
                                    selectedName = icon.name
                                    problem = null
                                }),
                            shape = RoundedCornerShape(16.dp),
                            color = if (checked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(if (checked) 2.dp else 1.dp,
                                if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box {
                                    Image(painterResource(icon.preview), contentDescription = null,
                                        modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp)))
                                    if (checked) Icon(Icons.Default.CheckCircle, "已选择",
                                        Modifier.align(Alignment.BottomEnd).size(24.dp), tint = MaterialTheme.colorScheme.primary)
                                }
                                Text("${icon.name} · ${icon.title}", style = MaterialTheme.typography.labelMedium,
                                    textAlign = TextAlign.Center, minLines = 2, fontWeight = FontWeight.SemiBold)
                                Text(when {
                                    icon == current -> "正在使用"
                                    icon == AppIcon.DEFAULT -> "默认图标"
                                    else -> " "
                                }, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(onClick = {
            applying = true
            problem = null
            try {
                manager.select(selected)
                current = manager.currentIcon()
                Toast.makeText(context, "应用图标已更换，桌面可能需要几秒刷新", Toast.LENGTH_LONG).show()
            } catch (_: RuntimeException) {
                current = manager.currentIcon()
                problem = "更换失败，请稍后重试。"
            } finally {
                applying = false
            }
        }, enabled = !applying && selected != current, modifier = Modifier.fillMaxWidth()) {
            Text(if (selected == current) "正在使用此图标" else "使用 ${selected.name} · ${selected.title}")
        }
        Text("默认图标为 E · 兔耳小狗。选择会自动保存，重启应用后仍然生效。部分手机桌面可能需要几秒刷新。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
