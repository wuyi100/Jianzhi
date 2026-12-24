package com.wuyi.jianzhi.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.wuyi.jianzhi.UiState
import com.wuyi.jianzhi.core.engine.DefaultExclusions
import com.wuyi.jianzhi.core.engine.TimeFormat

/**
 * 专业视图（方案 §6）：前移到简洁版，首页「应用使用时长 / 后台音频」上方按钮打开。
 * 显示每小时总时长、已排除系统组件前台时长、排除名单统计。
 */
@Composable
fun ProViewDialog(state: UiState, onDismiss: () -> Unit) {
    val summary = state.summary
    val hourly = summary?.hourlyMs ?: emptyList()
    val cancelled = state.cancelledBuiltins.count { it in DefaultExclusions.PACKAGES }
    val builtinActive = DefaultExclusions.PACKAGES.size - cancelled
    val custom = state.extraExclusions.count { it !in DefaultExclusions.PACKAGES }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("专业视图") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "以下为今天（本地时间）的专业统计；简洁版与专业版均可用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(Modifier.height(10.dp))
                Text(
                    "每小时总时长",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                HourlyChart(hourly = hourly, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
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

                Spacer(Modifier.height(10.dp))
                Text(
                    "已排除系统组件前台：${TimeFormat.duration(summary?.excludedForegroundMs ?: 0)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(Modifier.height(10.dp))
                Text(
                    "排除名单统计",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "内置 ${DefaultExclusions.PACKAGES.size} 个（生效 $builtinActive 个，已取消 $cancelled 个）",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("自定义 $custom 个", style = MaterialTheme.typography.bodySmall)
                Text(
                    "当前生效合计 ${state.excludedPackages.size} 个",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (summary == null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "汇总数据尚未加载，请稍后重新打开。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", fontWeight = FontWeight.SemiBold)
            }
        },
    )
}
