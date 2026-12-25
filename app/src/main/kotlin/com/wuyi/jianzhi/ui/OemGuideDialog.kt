package com.wuyi.jianzhi.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wuyi.jianzhi.UiState
import com.wuyi.jianzhi.core.collect.oem.DeviceIdentityReader
import com.wuyi.jianzhi.core.collect.oem.OemSettingsNavigator
import com.wuyi.jianzhi.core.engine.oem.OemAdapterRegistry
import com.wuyi.jianzhi.core.engine.oem.OemSettingsTarget

/**
 * 厂商后台保活适配引导页（v0.2.2 / REQ-007，覆盖 BUG-001、BUG-002）。
 * 只检测可检测的 Android 标准权限；厂商自启动 / 后台活动等开关只提供手动说明和跳转。
 */
@Composable
fun OemGuideDialog(state: UiState, onDismiss: () -> Unit, onRefresh: () -> Unit) {
    val context = LocalContext.current
    val identity = DeviceIdentityReader.read()
    val adapter = OemAdapterRegistry.adapterFor(identity)
    val brand = adapter.brand
    val guide = adapter.guide()
    val p = state.permissions

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.9f),
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp, top = 10.dp, bottom = 4.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("后台保活适配", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            "当前分支：${guide.displayName} · ${guide.systemName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onRefresh) { Text("刷新状态") }
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "关闭") }
                }

                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!guide.supported) {
                        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.errorContainer) {
                            Text(
                                guide.unsupportedNote ?: "当前系统暂未适配。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                        return@Column
                    }

                    Text(
                        "可检测的 Android 标准权限",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    StandardPermissionRow(
                        title = "使用情况访问",
                        ok = p.usageAccess,
                        okText = "已开启",
                        badText = "未开启（必须）",
                        onOpen = { OemSettingsNavigator.open(context, brand, OemSettingsTarget.USAGE_ACCESS) },
                    )
                    StandardPermissionRow(
                        title = "通知使用权",
                        ok = p.notificationListener,
                        okText = "已开启",
                        badText = "未开启（后台音频需要）",
                        onOpen = { OemSettingsNavigator.open(context, brand, OemSettingsTarget.NOTIFICATION_ACCESS) },
                    )
                    StandardPermissionRow(
                        title = "通知权限",
                        ok = p.notifications,
                        okText = "已开启",
                        badText = "已关闭",
                        onOpen = { OemSettingsNavigator.open(context, brand, OemSettingsTarget.APP_DETAILS) },
                    )
                    StandardPermissionRow(
                        title = "电池优化",
                        ok = p.batteryUnrestricted,
                        okText = "不受限制",
                        badText = "仍受限制",
                        onOpen = { OemSettingsNavigator.open(context, brand, OemSettingsTarget.BATTERY_OPTIMIZATION) },
                    )

                    Spacer(Modifier.height(4.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${guide.displayName} · ${guide.systemName} 操作引导",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        guide.manualCheckNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    guide.steps.forEachIndexed { index, step ->
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Text(
                                    "${index + 1}. ${step.title}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(step.description, style = MaterialTheme.typography.bodySmall)
                                val target = step.target
                                if (target != null) {
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedButton(onClick = {
                                        OemSettingsNavigator.open(context, brand, target)
                                    }) {
                                        Text(step.targetLabel.ifBlank { "去设置" })
                                    }
                                }
                            }
                        }
                    }
                    Text(
                        "不同机型 / 系统版本的菜单名称可能不同；如果跳转失败会回退到应用详情页。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun StandardPermissionRow(
    title: String,
    ok: Boolean,
    okText: String,
    badText: String,
    onOpen: () -> Unit,
) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (ok) okText else badText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            Button(onClick = onOpen) { Text(if (ok) "设置" else "去开启") }
        }
    }
}