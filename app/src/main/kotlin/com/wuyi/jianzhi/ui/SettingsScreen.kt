package com.wuyi.jianzhi.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.wuyi.jianzhi.AppViewModel
import com.wuyi.jianzhi.UiState
import com.wuyi.jianzhi.core.collect.PermissionUtils
import com.wuyi.jianzhi.core.engine.DefaultExclusions

@Composable
fun SettingsScreen(state: UiState, vm: AppViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var newPkg by rememberSaveable { mutableStateOf("") }
    var showClear by rememberSaveable { mutableStateOf(false) }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.refresh()
    }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "设置",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { vm.refresh() }) { Text("刷新") }
        }

        JianzhiCard {
            SectionTitle("权限")
            PermissionRow("使用情况访问", "必需 · 读取应用使用事件", state.permissions.usageAccess) {
                context.startActivity(PermissionUtils.usageSettingsIntent())
            }
            PermissionRow("通知使用权", "后台音频 · 媒体会话采样", state.permissions.notificationListener) {
                context.startActivity(PermissionUtils.notificationListenerSettingsIntent())
            }
            PermissionRow("无障碍（可选）", "窗口校正 · 只读包名/类名", state.permissions.accessibility) {
                context.startActivity(PermissionUtils.accessibilitySettingsIntent())
            }
            PermissionRow("通知", "Android 13+ 显示常驻通知", state.permissions.notifications) {
                if (Build.VERSION.SDK_INT >= 33) {
                    notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    context.startActivity(PermissionUtils.appDetailsIntent(context))
                }
            }
            PermissionRow("电池优化", "建议设为不限制，避免被杀", state.permissions.batteryUnrestricted) {
                context.startActivity(PermissionUtils.batterySettingsIntent())
            }
        }

        JianzhiCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("记录使用时长", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (state.paused) "已暂停"
                        else if (state.serviceRunning) "采集中"
                        else "未运行（打开应用或重新开启）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = !state.paused, onCheckedChange = { vm.toggleCollection() })
            }
        }

        JianzhiCard {
            SectionTitle("数据")
            Spacer(Modifier.height(4.dp))
            Text("原始事件保留", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30 to "30 天", 90 to "90 天", 365 to "365 天", 0 to "永久").forEach { (days, label) ->
                    FilterChip(
                        selected = state.retentionDays == days,
                        onClick = { vm.setRetention(days) },
                        label = { Text(label) },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("导出（近 7 天，保存到 下载/简知）", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.export("CSV") }) { Text("导出 CSV") }
                OutlinedButton(onClick = { vm.export("JSON") }) { Text("导出 JSON") }
            }
            Spacer(Modifier.height(8.dp))
            Text("清空数据", style = MaterialTheme.typography.titleSmall)
            Text(
                "删除本机全部原始事件、已闭合记录和系统数字，不可恢复。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            OutlinedButton(onClick = { showClear = true }) {
                Text("清空全部数据", color = MaterialTheme.colorScheme.error)
            }
        }

        JianzhiCard {
            SectionTitle("排除名单")
            Spacer(Modifier.height(4.dp))
            Text(
                "内置排除系统组件/桌面/推送保活通道 ${DefaultExclusions.PACKAGES.size} 个；可追加包名。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newPkg,
                    onValueChange = { newPkg = it },
                    label = { Text("追加包名，如 com.example.app") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.height(0.dp))
                TextButton(onClick = {
                    if (newPkg.isNotBlank()) {
                        vm.addExclusion(newPkg)
                        newPkg = ""
                    }
                }) { Text("添加") }
            }
            state.extraExclusions.sorted().forEach { pkg ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(pkg, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { vm.removeExclusion(pkg) }) { Text("移除") }
                }
            }
            if (state.extraExclusions.isEmpty()) {
                Text("暂无追加", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (showClear) {
        AlertDialog(
            onDismissRequest = { showClear = false },
            title = { Text("清空全部数据？") },
            text = { Text("将删除本机全部原始事件、已闭合记录、统计数字和系统数字，且不可恢复。设置与排除名单保留。") },
            confirmButton = {
                Button(onClick = {
                    showClear = false
                    vm.clearAllData()
                }) { Text("确认清空") }
            },
            dismissButton = {
                TextButton(onClick = { showClear = false }) { Text("取消") }
            },
        )
    }
}
