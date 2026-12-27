package com.wuyi.jianzhi.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wuyi.jianzhi.AppViewModel
import com.wuyi.jianzhi.MAX_RANGE_DAYS
import com.wuyi.jianzhi.RangePreset
import com.wuyi.jianzhi.core.data.AiExportFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/**
 * v0.3.1 AI 数据导出弹窗（专业模式专属入口，由设置页「导出 AI」打开）。
 * - 时间范围：今天 / 近 3 天 / 近 7 天（默认）/ 自定义（最长 30 天，不可未来）；
 * - 格式：JSON（默认）/ CSV / JSON + CSV；
 * - 只导出聚合摘要与系统修正摘要，不含设备 / 系统账户 / 原始事件等敏感信息。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiExportDialog(
    vm: AppViewModel,
    onDismiss: () -> Unit,
    showSoftNotice: Boolean = false,
) {
    val today = LocalDate.now()
    var preset by remember { mutableStateOf(RangePreset.LAST_7_DAYS) }
    var start by remember { mutableStateOf(today.minusDays(6)) }
    var end by remember { mutableStateOf(today) }
    var showCustom by remember { mutableStateOf(false) }
    var pickerTarget by remember { mutableStateOf<String?>(null) }
    var format by remember { mutableStateOf(AiExportFormat.JSON) }

    val span = ChronoUnit.DAYS.between(start, end).toInt() + 1
    val validation = when {
        end.isBefore(start) -> "结束日期不能早于开始日期"
        start.isAfter(today) || end.isAfter(today) -> "不能选择未来日期"
        span > MAX_RANGE_DAYS -> "最大支持 $MAX_RANGE_DAYS 天范围"
        span <= 0 -> "日期范围无效"
        else -> null
    }

    fun choosePreset(p: RangePreset) {
        preset = p
        showCustom = p == RangePreset.CUSTOM
        when (p) {
            RangePreset.TODAY -> {
                start = today
                end = today
            }
            RangePreset.LAST_3_DAYS -> {
                start = today.minusDays(2)
                end = today
            }
            RangePreset.LAST_7_DAYS -> {
                start = today.minusDays(6)
                end = today
            }
            RangePreset.CUSTOM -> {
                showCustom = true
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 24.dp),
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
                    Modifier
                        .heightIn(max = 660.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                ) {
                    Text(
                        "导出 AI 数据",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "把当前范围内的聚合摘要导出为 JSON / CSV，交给外部 AI 分析。应用本身不连接任何大模型。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Spacer(Modifier.height(12.dp))
                    Text("时间范围", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        FilterChip(
                            selected = preset == RangePreset.TODAY,
                            onClick = { choosePreset(RangePreset.TODAY) },
                            label = { Text("今天") },
                        )
                        FilterChip(
                            selected = preset == RangePreset.LAST_3_DAYS,
                            onClick = { choosePreset(RangePreset.LAST_3_DAYS) },
                            label = { Text("近 3 天") },
                        )
                        FilterChip(
                            selected = preset == RangePreset.LAST_7_DAYS,
                            onClick = { choosePreset(RangePreset.LAST_7_DAYS) },
                            label = { Text("近 7 天") },
                        )
                        FilterChip(
                            selected = preset == RangePreset.CUSTOM,
                            onClick = { choosePreset(RangePreset.CUSTOM) },
                            label = { Text("自定义") },
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "已选：$start ~ $end · 共 $span 天",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (showCustom) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                OutlinedButton(
                                    onClick = { pickerTarget = "start" },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("开始日期：$start") }
                                Spacer(Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = { pickerTarget = "end" },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("结束日期：$end") }
                                if (validation != null) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        validation,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text("导出格式", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        FilterChip(
                            selected = format == AiExportFormat.JSON,
                            onClick = { format = AiExportFormat.JSON },
                            label = { Text("JSON（默认）") },
                        )
                        FilterChip(
                            selected = format == AiExportFormat.CSV,
                            onClick = { format = AiExportFormat.CSV },
                            label = { Text("CSV") },
                        )
                        FilterChip(
                            selected = format == AiExportFormat.BOTH,
                            onClick = { format = AiExportFormat.BOTH },
                            label = { Text("JSON + CSV") },
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "JSON 内含字段说明与隐私说明；CSV 为单文件 ai_export.csv，首行 summary 汇总，其后每 App 一行；标签分布可按 tag_name 汇总。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Spacer(Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                "导出内容",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "时间范围、汇总 / 24 小时分布、各 App 与标签的时长（前台 + 后台音频）、系统修正后的数值和修正摘要。",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "不包含：设备型号、系统版本、系统账户、原始事件、会话明细、页面文字等敏感信息。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "保存位置：下载/简知/，文件名含起止日期与时间戳。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Spacer(Modifier.height(12.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f),
                        ) { Text("取消") }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                vm.exportAi(start, end, format)
                                onDismiss()
                            },
                            enabled = validation == null,
                            modifier = Modifier.weight(1f),
                        ) { Text("导出") }
                    }
                }
            }

            if (showSoftNotice) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.inverseSurface,
                    tonalElevation = 6.dp,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 12.dp, vertical = 20.dp),
                ) {
                    Text(
                        "专业模式包含高级模块配置，操作不当可能影响应用正常使用，请谨慎对待",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }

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
                        preset = RangePreset.CUSTOM
                        showCustom = true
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

