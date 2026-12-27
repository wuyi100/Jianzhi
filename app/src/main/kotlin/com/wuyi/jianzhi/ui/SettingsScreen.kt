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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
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
import com.wuyi.jianzhi.core.collect.oem.DeviceIdentityReader
import com.wuyi.jianzhi.core.engine.DefaultExclusions
import com.wuyi.jianzhi.core.engine.oem.OemAdapterRegistry
import com.wuyi.jianzhi.util.ProTemplate
import kotlinx.coroutines.delay

@Composable
fun SettingsScreen(state: UiState, vm: AppViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var newPkg by rememberSaveable { mutableStateOf("") }
    var showClear by rememberSaveable { mutableStateOf(false) }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    var showOemGuide by rememberSaveable { mutableStateOf(false) }
    // v0.3.1 AI 导出：普通模式点击先确认开启专业模式；仅该入口触发一次 1.5 秒软提醒。
    var showAiExport by rememberSaveable { mutableStateOf(false) }
    var showProConfirm by rememberSaveable { mutableStateOf(false) }
    var softNotice by remember { mutableStateOf(false) }
    LaunchedEffect(softNotice) {
        if (softNotice) {
            delay(1500)
            softNotice = false
        }
    }
    val oemGuide = OemAdapterRegistry.adapterFor(DeviceIdentityReader.read()).guide()
    // v0.3.0 REQ-009：processor.oem_adaptation 关闭时停用厂商后台适配入口。
    val oemEnabled = ProTemplate.isEnabled(state.proSettings, "processor.oem_adaptation")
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
            // 方案 §7：isIgnoringBatteryOptimizations=true 时显示「不受限制 / 已关闭电池优化」，
            // 语义不再读反；false 时提示去开启。
            PermissionRow(
                title = "电池优化",
                desc = if (state.permissions.batteryUnrestricted) "已关闭电池优化，后台记录不受限制"
                else "建议设为「不限制」，避免后台被杀",
                granted = state.permissions.batteryUnrestricted,
                action = { context.startActivity(PermissionUtils.batterySettingsIntent()) },
                grantedText = "不受限制",
                actionText = "去开启",
            )
        }

        // v0.2.2 REQ-007：统一安卓框架 + 品牌分支引导入口。
        JianzhiCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("后台保活适配", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "当前分支：${oemGuide.displayName} · ${oemGuide.systemName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (oemEnabled) {
                    OutlinedButton(onClick = { showOemGuide = true }) { Text("查看引导") }
                } else {
                    Text(
                        "已停用",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            Text(
                if (oemEnabled) "检测标准权限，并按厂商分支显示自启动 / 后台活动说明与跳转入口。"
                else "已在专业模式配置中停用「厂商后台适配」模块；重新开启后恢复引导入口。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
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
                // 方案 §4：不再显示 90/365/永久，只保留 30 天。
                FilterChip(
                    selected = true,
                    onClick = { vm.setRetention(30) },
                    label = { Text("30 天") },
                )
            }
            Text(
                "考虑到隐私风险，目前最长仅支持 30 天",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text("导出（近 7 天，保存到 下载/简知）", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.export("CSV") }) { Text("导出 CSV") }
                OutlinedButton(onClick = { vm.export("JSON") }) { Text("导出 JSON") }
            }
            Spacer(Modifier.height(12.dp))
            Text("导出 AI", style = MaterialTheme.typography.titleSmall)
            Text(
                "把当前范围的聚合摘要导出给外部 AI 分析（应用不连接大模型）。默认近 7 天 JSON，可选 CSV / JSON + CSV；只含时长与标签统计及系统修正摘要，不含设备型号、系统账户、原始事件等信息。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            OutlinedButton(
                onClick = {
                    if (state.proMode) showAiExport = true else showProConfirm = true
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("导出 AI") }
            Spacer(Modifier.height(12.dp))
            Text("清空数据", style = MaterialTheme.typography.titleSmall)
            Text(
                "删除本机全部原始事件、已闭合记录、系统修正记录和系统数字，不可恢复。",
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
                "内置排除系统组件/桌面/推送保活通道 ${DefaultExclusions.PACKAGES.size} 个；点「从应用列表选择」按图标开关排除项，内置项也可取消。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = { showPicker = true }, modifier = Modifier.fillMaxWidth()) {
                Text("从应用列表选择")
            }
            Spacer(Modifier.height(4.dp))
            val builtinActive = (DefaultExclusions.PACKAGES - state.cancelledBuiltins).size
            val customPkgs = state.extraExclusions.filter { it !in DefaultExclusions.PACKAGES }.sorted()
            Text(
                "当前生效 ${state.excludedPackages.size} 个：内置 $builtinActive/${DefaultExclusions.PACKAGES.size} · 自定义 ${customPkgs.size}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newPkg,
                    onValueChange = { newPkg = it },
                    label = { Text("高级：手动追加包名，如 com.example.app") },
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
            if (state.cancelledBuiltins.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "已取消的内置排除 ${state.cancelledBuiltins.size} 个",
                    style = MaterialTheme.typography.titleSmall,
                )
                state.cancelledBuiltins.sorted().forEach { pkg ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "$pkg · 内置",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = { vm.addExclusion(pkg) }) { Text("恢复") }
                    }
                }
            }
            customPkgs.forEach { pkg ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(pkg, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { vm.removeExclusion(pkg) }) { Text("移除") }
                }
            }
            if (customPkgs.isEmpty()) {
                Text("暂无追加", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (showClear) {
        AlertDialog(
            onDismissRequest = { showClear = false },
            title = { Text("清空全部数据？") },
            text = { Text("将删除本机全部原始事件、已闭合记录、统计数字、系统修正记录和系统数字，且不可恢复。设置与排除名单保留。") },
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

    if (showPicker) {
        ExclusionPicker(state = state, vm = vm, onDismiss = { showPicker = false })
    }

    if (showOemGuide && oemEnabled) {
        OemGuideDialog(
            state = state,
            onDismiss = { showOemGuide = false },
            onRefresh = { vm.refresh() },
        )
    }

    if (showProConfirm) {
        AlertDialog(
            onDismissRequest = { showProConfirm = false },
            title = { Text("开启专业模式") },
            text = { Text("AI 数据导出属于专业模式功能。开启后将进入导出设置。") },
            confirmButton = {
                Button(onClick = {
                    showProConfirm = false
                    vm.setProMode(true)
                    showAiExport = true
                    // 仅通过「导出 AI」入口从普通模式首次开启专业模式时触发一次软提醒。
                    softNotice = true
                }) { Text("开启并继续") }
            },
            dismissButton = {
                TextButton(onClick = { showProConfirm = false }) { Text("取消") }
            },
        )
    }

    if (showAiExport) {
        AiExportDialog(
            vm = vm,
            onDismiss = { showAiExport = false },
            showSoftNotice = softNotice,
        )
    }
}

