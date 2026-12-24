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
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import kotlin.math.abs

/**
 * 实证对照对话框（方案 §6）：首页只留小按钮，输入 / 保存 / 截图识别 / 清除 / 对比结果都在这里完成。
 * 保存后对比结果以淡入（alpha 渐显）+ 纵向展开出现，下方 UI 随结果整体下移。
 */
@Composable
fun ComparisonDialog(state: UiState, vm: AppViewModel, onDismiss: () -> Unit) {
    val summary = state.summary
    var systemInput by remember { mutableStateOf(state.systemMinutes?.toString() ?: "") }
    LaunchedEffect(state.day) { systemInput = state.systemMinutes?.toString() ?: "" }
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

    val showResult = summary != null && state.systemMinutes != null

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
                        "用来核对系统「屏幕使用时长」与本应用实测的差异：系统数字由你自己填写或截图识别，本应用数字来自前台实测，不读取系统数据。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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

                    // 对比结果：alpha 渐显 + 纵向展开，下方 UI 随结果出现整体下移。
                    AnimatedVisibility(
                        visible = showResult,
                        enter = fadeIn(animationSpec = tween(durationMillis = 900)) +
                            expandVertically(animationSpec = tween(durationMillis = 500)),
                        exit = fadeOut(animationSpec = tween(durationMillis = 200)) +
                            shrinkVertically(animationSpec = tween(durationMillis = 200)),
                    ) {
                        if (summary != null && state.systemMinutes != null) {
                            val systemMs = state.systemMinutes * 60_000L
                            val measured = summary.foregroundMs
                            val diff = measured - systemMs
                            val cmp = Comparison.compare(systemMs, summary)
                            Column {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                                Spacer(Modifier.height(8.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    listOf("本应用实测", "系统数字", "差值").forEach {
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
                                        TimeFormat.duration(systemMs),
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
                            "保存系统数字后显示差值与可能原因。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (summary != null && state.usageStatsMs > 0) {
                        Text(
                            "UsageStats 自算：${TimeFormat.duration(state.usageStatsMs)}（与前台实测差 ${TimeFormat.duration(abs(state.usageStatsMs - summary.foregroundMs))}）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
