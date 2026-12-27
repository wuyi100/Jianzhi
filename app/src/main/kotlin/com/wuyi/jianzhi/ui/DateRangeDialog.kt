package com.wuyi.jianzhi.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.wuyi.jianzhi.AppViewModel
import com.wuyi.jianzhi.MAX_RANGE_DAYS
import com.wuyi.jianzhi.RangePreset
import com.wuyi.jianzhi.UiState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** 首页顶部展示的当前范围标题；单日保留星期，跨多日显示起止 + 天数。 */
fun rangeDisplayTitle(state: UiState): String {
    val fmt = DateTimeFormatter.ofPattern("M月d日 EEE", Locale.CHINA)
    val today = LocalDate.now()
    return when {
        state.isSingleDay && state.rangeEnd == today ->
            "今天 · ${state.rangeEnd.format(fmt)}"
        state.isSingleDay ->
            state.rangeEnd.format(fmt)
        else ->
            "${state.rangeStart.format(fmt)} ~ ${state.rangeEnd.format(fmt)} · 共${state.rangeDays}天"
    }
}

/**
 * v0.3.0 REQ-008：时间范围弹窗。
 * 固定快捷项：今天 / 近 3 天 / 近 7 天；同一个弹窗内提供「自定义」按钮，
 * 自定义最长 30 天（MAX_RANGE_DAYS），校验不通过不允许应用，选择后关闭弹窗。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateRangeDialog(state: UiState, vm: AppViewModel, onDismiss: () -> Unit) {
    val today = LocalDate.now()
    var showCustom by remember { mutableStateOf(state.rangePreset == RangePreset.CUSTOM) }
    var start by remember { mutableStateOf(state.rangeStart) }
    var end by remember { mutableStateOf(state.rangeEnd) }
    var pickerTarget by remember { mutableStateOf<String?>(null) }

    val span = ChronoUnit.DAYS.between(start, end).toInt() + 1
    val validation = when {
        end.isBefore(start) -> "结束日期不能早于开始日期"
        start.isAfter(today) || end.isAfter(today) -> "不能选择未来日期"
        span > MAX_RANGE_DAYS -> "最大支持 $MAX_RANGE_DAYS 天范围"
        span <= 0 -> "日期范围无效"
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("时间范围") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "当前：${rangeDisplayTitle(state)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Text("快捷范围", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))

                PresetChoice(
                    title = "今天",
                    desc = "仅 ${today} 当天",
                    selected = state.rangePreset == RangePreset.TODAY,
                ) {
                    vm.setRangePreset(RangePreset.TODAY)
                    onDismiss()
                }
                PresetChoice(
                    title = "近 3 天",
                    desc = "${today.minusDays(2)} ~ $today",
                    selected = state.rangePreset == RangePreset.LAST_3_DAYS,
                ) {
                    vm.setRangePreset(RangePreset.LAST_3_DAYS)
                    onDismiss()
                }
                PresetChoice(
                    title = "近 7 天",
                    desc = "${today.minusDays(6)} ~ $today",
                    selected = state.rangePreset == RangePreset.LAST_7_DAYS,
                ) {
                    vm.setRangePreset(RangePreset.LAST_7_DAYS)
                    onDismiss()
                }

                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { showCustom = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = if (showCustom) {
                        ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                    } else {
                        ButtonDefaults.outlinedButtonColors()
                    },
                ) { Text("自定义") }

                if (showCustom) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Text(
                                "自定义范围（最长 $MAX_RANGE_DAYS 天）",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Spacer(Modifier.height(6.dp))
                            OutlinedButton(
                                onClick = { pickerTarget = "start" },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("开始日期：$start") }
                            Spacer(Modifier.height(6.dp))
                            OutlinedButton(
                                onClick = { pickerTarget = "end" },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("结束日期：$end") }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                if (validation == null) "已选 $span 天" else validation,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (validation == null) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    vm.setCustomRange(start, end)
                                    onDismiss()
                                },
                                enabled = validation == null,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("应用自定义范围") }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )

    val target = pickerTarget
    if (target != null) {
        val initial = if (target == "start") start else end
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickerTarget = null },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        if (target == "start") start = picked else end = picked
                    }
                    pickerTarget = null
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { pickerTarget = null }) { Text("取消") }
            },
        ) {
            DatePicker(state = pickerState, showModeToggle = false)
        }
    }
}

@Composable
private fun PresetChoice(
    title: String,
    desc: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                if (selected) "$title（当前）" else title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                desc,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
