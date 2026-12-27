package com.wuyi.jianzhi.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wuyi.jianzhi.AppViewModel
import com.wuyi.jianzhi.UiState
import com.wuyi.jianzhi.core.engine.Comparison
import com.wuyi.jianzhi.core.engine.TimeFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * 实证对照对话框（方案 §6 + v0.3.0 BUG-003）：
 * 1) 单日：自动读取系统 UsageStats（总量 + 分应用）参与对照，确认后写入独立修正记录表；
 * 2) 厂商「屏幕使用时间」仍支持手动输入 / 截图识别；
 * 3) 覆盖前必须展示原值/系统值对比并弹确认框，原始事件与区间明细不改，可恢复原始实测。
 */
@Composable
fun ComparisonDialog(state: UiState, vm: AppViewModel, onDismiss: () -> Unit) {
    val summary = state.summary
    val singleDay = state.isSingleDay
    var systemInput by remember { mutableStateOf(state.systemMinutes?.toString() ?: "") }
    LaunchedEffect(state.rangeEnd, state.systemMinutes) { systemInput = state.systemMinutes?.toString() ?: "" }
    // 截图识别结果回调到对话框输入框。
    LaunchedEffect(state.pendingSystemMinutes) {
        state.pendingSystemMinutes?.let {
            systemInput = it.toString()
            vm.consumePendingSystemMinutes()
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.recognizeScreenshot(uri)
    }

    var confirmOverwrite by remember { mutableStateOf(false) }
    val showResult = singleDay && summary != null && state.systemMinutes != null
    val hasCorrection = state.dayCorrections.isNotEmpty()
    val rawFg = state.rawSummary?.foregroundMs ?: summary?.foregroundMs ?: 0L
    val currentFg = summary?.foregroundMs ?: 0L
    val systemMs = state.usageStatsMs

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    Modifier.padding(20.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "实证对照",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDismiss) { Text("关闭") }
                    }
                    Text(
                        "自动读取系统 UsageStats（总量 + 分应用）做对照；厂商「屏幕使用时间」仍可手动填写或截图识别。系统修正只改展示/汇总口径，不删除原始记录。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (!singleDay) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        ) {
                            Text(
                                "实证对照与系统修正仅支持单日。当前选择：${rangeDisplayTitle(state)}。\n请先在首页「时间范围」切换为单日。",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                            )
                        }
                    } else {
                        // ---- 系统 UsageStats（自动） + 修正记录 ----
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text("系统 UsageStats · ${state.rangeEnd}", style = MaterialTheme.typography.titleSmall)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    if (systemMs > 0L) "前台总量：${TimeFormat.duration(systemMs)}"
                                    else "前台总量：暂无数据（请确认已开启「使用情况访问」，或该日无系统记录）",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (state.systemApps.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "系统侧应用 Top ${minOf(3, state.systemApps.size)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    state.systemApps.entries.take(3).forEach { (pkg, ms) ->
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                rememberAppLabel(pkg),
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(TimeFormat.duration(ms), style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                if (hasCorrection) {
                                    val confirmedAt = state.dayCorrections[""]?.confirmedAt
                                        ?: state.dayCorrections.values.firstOrNull()?.confirmedAt
                                    val timeText = confirmedAt?.let {
                                        SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(it))
                                    }
                                    Text(
                                        "已应用系统修正：原始实测 ${TimeFormat.duration(rawFg)} → 当前前台 ${TimeFormat.duration(currentFg)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    if (timeText != null) {
                                        Text(
                                            "修正确认时间：$timeText（按日期/应用存入修正记录表）",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    TextButton(onClick = { vm.clearSystemCorrection() }) { Text("恢复原始实测") }
                                } else {
                                    Text(
                                        "原始实测前台：${TimeFormat.duration(rawFg)}；系统 UsageStats：${if (systemMs > 0L) TimeFormat.duration(systemMs) else "—"}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = { confirmOverwrite = true },
                            enabled = summary != null && rawFg >= 0L && systemMs > 0L && state.rawSummary != null,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (hasCorrection) "重新用系统数据覆盖" else "用系统数据修正")
                        }
                        if (systemMs <= 0L) {
                            Text(
                                "系统 UsageStats 为 0 时不能覆盖；若刚开启权限，请切回首页/重新打开本窗口刷新。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

                        // ---- 厂商屏幕使用时间（手动 / OCR） ----
                        Text(
                            "厂商「屏幕使用时间」（手动 / 截图识别）",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = systemInput,
                                onValueChange = { v -> systemInput = v.filter { it.isDigit() }.take(5) },
                                label = { Text("系统显示（分钟）") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Button(onClick = {
                                val m = systemInput.toLongOrNull()
                                if (m == null) vm.setMessage("请先输入分钟数") else vm.saveSystemMinutes(m)
                            }) { Text("保存") }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = {
                                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }) { Text("从截图识别") }
                            if (state.systemMinutes != null) {
                                TextButton(onClick = {
                                    vm.clearSystemMinutes()
                                    systemInput = ""
                                }) { Text("清除") }
                            }
                        }

                        // 手动系统数字对比结果：alpha 渐显 + 纵向展开。
                        AnimatedVisibility(
                            visible = showResult,
                            enter = fadeIn(animationSpec = tween(durationMillis = 900)) +
                                expandVertically(animationSpec = tween(durationMillis = 500)),
                            exit = fadeOut(animationSpec = tween(durationMillis = 200)) +
                                shrinkVertically(animationSpec = tween(durationMillis = 200)),
                        ) {
                            if (summary != null && state.systemMinutes != null) {
                                val vendorMs = state.systemMinutes * 60_000L
                                val measured = summary.foregroundMs
                                val diff = measured - vendorMs
                                val cmp = Comparison.compare(vendorMs, summary)
                                Column {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                                    Spacer(Modifier.height(8.dp))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        listOf("当前前台显示", "厂商系统数字", "差值").forEach {
                                            Text(
                                                it,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(
                                            TimeFormat.duration(measured),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            TimeFormat.duration(vendorMs),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            (if (diff >= 0) "+" else "-") + TimeFormat.duration(abs(diff)),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (diff >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                        )
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    cmp.lines.forEach { line ->
                                        Text(
                                            "· $line",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }

                        if (summary != null && state.systemMinutes == null) {
                            Text(
                                "保存厂商系统数字后显示差值与可能原因。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (summary != null && state.usageStatsMs > 0) {
                            Text(
                                "系统 UsageStats 与当前前台显示差：${TimeFormat.duration(abs(state.usageStatsMs - summary.foregroundMs))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmOverwrite && singleDay) {
        AlertDialog(
            onDismissRequest = { confirmOverwrite = false },
            title = { Text("确认用系统数据覆盖？") },
            text = {
                Column {
                    Text("日期：${state.rangeEnd}")
                    Spacer(Modifier.height(6.dp))
                    Text("前台总量：原始实测 ${TimeFormat.duration(rawFg)} → 系统 UsageStats ${TimeFormat.duration(systemMs)}")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "应用排行等前台数据也会按系统分应用列表覆盖（系统侧无记录的应用按 0 计）；后台音频时长不变。"
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("不会删除原始事件与已闭合记录，之后可在本窗口点「恢复原始实测」。")
                }
            },
            confirmButton = {
                Button(onClick = {
                    confirmOverwrite = false
                    vm.applySystemCorrection()
                }) { Text("确认覆盖") }
            },
            dismissButton = {
                TextButton(onClick = { confirmOverwrite = false }) { Text("取消") }
            },
        )
    }
}
