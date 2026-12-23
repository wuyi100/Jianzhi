package com.wuyi.jianzhi.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Switch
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
import com.wuyi.jianzhi.AppViewModel
import com.wuyi.jianzhi.UiState
import com.wuyi.jianzhi.core.engine.AppDuration
import com.wuyi.jianzhi.core.engine.Comparison
import com.wuyi.jianzhi.core.engine.DefaultExclusions
import com.wuyi.jianzhi.core.engine.TimeFormat
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

@Composable
fun HomeScreen(state: UiState, vm: AppViewModel, modifier: Modifier = Modifier, onOpenSettings: () -> Unit) {
    val summary = state.summary
    var systemInput by remember { mutableStateOf(state.systemMinutes?.toString() ?: "") }
    LaunchedEffect(state.day) { systemInput = state.systemMinutes?.toString() ?: "" }
    LaunchedEffect(state.pendingSystemMinutes) {
        state.pendingSystemMinutes?.let {
            systemInput = it.toString()
            vm.consumePendingSystemMinutes()
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.recognizeScreenshot(uri)
    }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("简知", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(
                    state.day.format(DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text("专业版", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(4.dp))
            Switch(checked = state.proMode, onCheckedChange = { vm.setProMode(it) })
        }

        if (!state.permissions.usageAccess) {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "还差权限：使用情况访问",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onOpenSettings) { Text("去开启") }
                }
            }
        }
        if (state.paused) {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("记录已暂停", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.toggleCollection() }) { Text("继续记录") }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard("总计使用", TimeFormat.duration(summary?.totalMs ?: 0), "前台 + 计入后台", Modifier.weight(1f))
            StatCard("屏幕在线", TimeFormat.duration(summary?.screenMs ?: 0), "亮屏且解锁", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard("前台应用", TimeFormat.duration(summary?.foregroundMs ?: 0), "已排除系统组件", Modifier.weight(1f))
            StatCard("后台音频", TimeFormat.duration(summary?.backgroundAudioMs ?: 0), "需通知使用权", Modifier.weight(1f))
        }

        JianzhiCard {
            SectionTitle("24 小时分布")
            Spacer(Modifier.height(8.dp))
            HourlyChart(hourly = summary?.hourlyMs ?: emptyList(), modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("0时", "6时", "12时", "18时", "23时").forEach {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val peak = summary?.hourlyMs?.maxOrNull() ?: 0L
            Text("峰值 ${TimeFormat.duration(peak)} / 小时", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        JianzhiCard {
            SectionTitle("实证对照")
            Spacer(Modifier.height(4.dp))
            Text(
                "系统数字由你自己填写或截图识别；本应用数字来自前台实测。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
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
            if (summary != null && state.systemMinutes != null) {
                val systemMs = state.systemMinutes * 60_000L
                val measured = summary.foregroundMs
                val diff = measured - systemMs
                val cmp = Comparison.compare(systemMs, summary)
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf("本应用实测", "系统数字", "差值").forEach {
                        Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(TimeFormat.duration(measured), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(TimeFormat.duration(systemMs), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        (if (diff >= 0) "+" else "-") + TimeFormat.duration(abs(diff)),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (diff >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(6.dp))
                cmp.lines.forEach { line ->
                    Text("· $line", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else if (summary != null) {
                Text(
                    "保存系统数字后显示差值与可能原因。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (summary != null && state.usageStatsMs > 0) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "UsageStats 自算：${TimeFormat.duration(state.usageStatsMs)}（与前台实测差 ${TimeFormat.duration(abs(state.usageStatsMs - summary.foregroundMs))}）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        JianzhiCard {
            SectionTitle("应用使用排行")
            Spacer(Modifier.height(4.dp))
            val apps = summary?.apps ?: emptyList()
            if (apps.isEmpty()) {
                Text(
                    "暂无数据。请确认已授予「使用情况访问」并开始记录。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val maxMs = apps.maxOf { it.ms }.coerceAtLeast(1L)
                apps.take(8).forEach { AppUsageRow(pkg = it.pkg, ms = it.ms, maxMs = maxMs) }
            }
            val audio: List<AppDuration> = summary?.audioApps ?: emptyList()
            if (audio.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text("后台音频", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val maxAudio = audio.maxOf { it.ms }.coerceAtLeast(1L)
                audio.take(3).forEach {
                    AppUsageRow(pkg = it.pkg, ms = it.ms, maxMs = maxAudio, kindLabel = "后台音频")
                }
            }
        }

        if (state.proMode) {
            JianzhiCard {
                SectionTitle("专业视图")
                Spacer(Modifier.height(4.dp))
                val hourly = summary?.hourlyMs ?: emptyList()
                Text("每小时总时长", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val lines = buildList {
                    for (i in 0 until 24) {
                        val v = hourly.getOrElse(i) { 0L }
                        if (v > 0) add("%02d:00–%02d:00  %s".format(i, (i + 1) % 24, TimeFormat.duration(v)))
                    }
                }
                if (lines.isEmpty()) {
                    Text("暂无", style = MaterialTheme.typography.bodySmall)
                } else {
                    lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "已排除系统组件前台：${TimeFormat.duration(summary?.excludedForegroundMs ?: 0)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "系统组件内置 ${DefaultExclusions.PACKAGES.size} 个 · 自定义排除 ${state.extraExclusions.size} 个",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Text(
            "总计 = 前台 + 计入的后台音频；已排除系统组件与推送保活通道。所有数据仅存本机。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }
}
