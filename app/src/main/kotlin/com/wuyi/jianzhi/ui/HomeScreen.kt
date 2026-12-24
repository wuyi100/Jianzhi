package com.wuyi.jianzhi.ui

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.wuyi.jianzhi.AppViewModel
import com.wuyi.jianzhi.UiState
import com.wuyi.jianzhi.core.engine.AppDuration
import com.wuyi.jianzhi.core.engine.TimeFormat
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun HomeScreen(state: UiState, vm: AppViewModel, modifier: Modifier = Modifier, onOpenSettings: () -> Unit) {
    val summary = state.summary
    var showComparison by rememberSaveable { mutableStateOf(false) }
    var showProView by rememberSaveable { mutableStateOf(false) }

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
            // 方案 §6：专业版开关只控制底部「配置」入口，首页内容不再随它变化。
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

        // 方案 §6：实证对照前移到首页小按钮，输入/保存/识别/清除/结果都在对话框内完成。
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { showComparison = true }) { Text("实证对照") }
            Spacer(Modifier.width(8.dp))
            if (state.systemMinutes != null) {
                Text(
                    "系统数字 ${state.systemMinutes} 分钟",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard("总计使用", TimeFormat.duration(summary?.totalMs ?: 0), "前台 + 计入后台", Modifier.weight(1f))
            StatCard("屏幕在线", TimeFormat.duration(summary?.screenMs ?: 0), "亮屏且解锁", Modifier.weight(1f))
        }
        // 方案 §6：专业视图入口放在「前台应用 / 后台音频」区域上方，简洁版与专业版都可用。
        OutlinedButton(onClick = { showProView = true }, modifier = Modifier.fillMaxWidth()) { Text("专业视图") }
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

        Text(
            "总计 = 前台 + 计入的后台音频；已排除系统组件与推送保活通道。所有数据仅存本机。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }

    if (showComparison) {
        ComparisonDialog(state = state, vm = vm, onDismiss = { showComparison = false })
    }
    if (showProView) {
        ProViewDialog(state = state, onDismiss = { showProView = false })
    }
}
