package com.wuyi.jianzhi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wuyi.jianzhi.UiState
import com.wuyi.jianzhi.core.engine.AppDuration
import com.wuyi.jianzhi.core.engine.AppSummary
import com.wuyi.jianzhi.core.engine.DefaultExclusions
import com.wuyi.jianzhi.core.engine.TimeFormat
import java.util.Locale

private val TAB_TITLES = listOf("占比", "时间线", "折线图", "柱状图")
private const val TAB_RATIO = 0
private const val TAB_TIMELINE = 1
private const val TAB_CUMULATIVE = 2
private const val TAB_BAR = 3

/**
 * 可视化视图（v0.2.2 / REQ-005，原「专业视图」）：
 * 顶部 4 个 Tab（占比 / 时间线 / 折线图 / 柱状图），默认时间线；
 * 右上角「数据」按钮用底部弹层展示原文字列表，不改变 Tab 结构。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VisualizationDialog(state: UiState, onDismiss: () -> Unit) {
    var selectedTab by rememberSaveable { mutableStateOf(TAB_TIMELINE) }
    var showDataSheet by rememberSaveable { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth().fillMaxHeight(0.9f),
            ) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp, top = 8.dp, bottom = 4.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "可视化视图",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "当前范围：${rangeDisplayTitle(state)} · 简洁版与专业版均可用",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { showDataSheet = true }) { Text("数据") }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "关闭")
                        }
                    }

                    TabRow(selectedTabIndex = selectedTab) {
                        TAB_TITLES.forEachIndexed { index, title ->
                            Tab(
                                selected = selectedTab == index,
                                onClick = { selectedTab = index },
                                text = { Text(title) },
                            )
                        }
                    }

                    when (selectedTab) {
                        TAB_RATIO -> RatioTab(state)
                        TAB_TIMELINE -> TimelineTab(state)
                        TAB_CUMULATIVE -> CumulativeTab(state)
                        else -> BarTab(state)
                    }
                }
            }
        }
    }

    if (showDataSheet) {
        ModalBottomSheet(
            onDismissRequest = { showDataSheet = false },
            sheetState = sheetState,
        ) {
            DataSheetContent(state)
        }
    }
}

@Composable
private fun RatioTab(state: UiState) {
    val summary = state.summary
    var selectedPkg by rememberSaveable { mutableStateOf<String?>(null) }
    var audioMenuOpen by remember { mutableStateOf(false) }
    val colors = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.tertiary,
        MaterialTheme.colorScheme.secondary,
        Color(0xFF7E57C2),
        Color(0xFF26A69A),
        MaterialTheme.colorScheme.surfaceVariant,
    )

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (summary == null) {
            Text(
                "汇总数据尚未加载，请稍后重新打开（若聚合模块已停用，请到专业模式配置中开启）。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }

        // 1) 各应用前台时长占前台总时长比例：Top5 + 其他
        RingSectionCard(
            title = "各应用前台时长占前台总时长比例",
            subtitle = "前台总时长 ${TimeFormat.duration(summary.foregroundMs)}",
        ) {
            val top = summary.apps.take(5)
            val rest = summary.apps.drop(5).sumOf { it.ms }
            val slices = top.mapIndexed { i, app ->
                DonutSlice(label = rememberAppLabel(app.pkg), value = app.ms, color = colors[i % colors.size])
            }.toMutableList()
            if (rest > 0L) slices += DonutSlice("其他", rest, colors[5 % colors.size])
            if (slices.isEmpty()) {
                EmptyChartHint("所选范围暂无前台应用数据")
            } else {
                DonutChart(
                    slices = slices,
                    centerTitle = TimeFormat.duration(summary.foregroundMs),
                    centerSubtitle = "前台总时长",
                )
                LegendList(slices, summary.foregroundMs)
            }
        }

        // 2) 后台音频占比：应用选择器 + 两个比例（并排小环形图）
        RingSectionCard(
            title = "后台音频占比",
            subtitle = "只列所选范围有后台音频且不在排除名单的应用",
        ) {
            val audio: List<AppDuration> = summary.audioApps
            if (audio.isEmpty()) {
                EmptyChartHint("所选范围暂无后台音频数据")
            } else {
                val current = audio.firstOrNull { it.pkg == selectedPkg } ?: audio.first()
                val label = rememberAppLabel(current.pkg)
                Box {
                    OutlinedButton(onClick = { audioMenuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "$label · 后台 ${TimeFormat.duration(current.ms)}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text("切换 ▾")
                    }
                    DropdownMenu(expanded = audioMenuOpen, onDismissRequest = { audioMenuOpen = false }) {
                        audio.forEach { app ->
                            val itemLabel = rememberAppLabel(app.pkg)
                            DropdownMenuItem(
                                text = { Text("$itemLabel · ${TimeFormat.duration(app.ms)}") },
                                onClick = {
                                    selectedPkg = app.pkg
                                    audioMenuOpen = false
                                },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    val bgTotal = summary.backgroundAudioMs
                    val allTotal = summary.totalMs
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        DonutChart(
                            slices = listOf(
                                DonutSlice("后台", current.ms, MaterialTheme.colorScheme.primary),
                                DonutSlice("其他", (bgTotal - current.ms).coerceAtLeast(0L), MaterialTheme.colorScheme.surfaceVariant),
                            ),
                            centerTitle = percentText(current.ms, bgTotal),
                            centerSubtitle = "占后台总时长",
                            size = 138.dp,
                            strokeWidth = 16.dp,
                        )
                        Text(
                            "${TimeFormat.duration(current.ms)} / ${TimeFormat.duration(bgTotal)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        DonutChart(
                            slices = listOf(
                                DonutSlice("该应用", current.ms, MaterialTheme.colorScheme.tertiary),
                                DonutSlice("其他", (allTotal - current.ms).coerceAtLeast(0L), MaterialTheme.colorScheme.surfaceVariant),
                            ),
                            centerTitle = percentText(current.ms, allTotal),
                            centerSubtitle = "占全部软件总时长",
                            size = 138.dp,
                            strokeWidth = 16.dp,
                        )
                        Text(
                            "${TimeFormat.duration(current.ms)} / ${TimeFormat.duration(allTotal)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // 3) 排除系统组件后，全部软件总时长占比：Top5 + 其他
        RingSectionCard(
            title = "全部软件总时长占比",
            subtitle = "排除系统组件后 · 总时长 ${TimeFormat.duration(summary.totalMs)}",
        ) {
            val top = summary.appSummaries.take(5)
            val rest = summary.appSummaries.drop(5).sumOf { it.totalMs }
            val slices = top.mapIndexed { i, app ->
                DonutSlice(label = rememberAppLabel(app.pkg), value = app.totalMs, color = colors[i % colors.size])
            }.toMutableList()
            if (rest > 0L) slices += DonutSlice("其他", rest, colors[5 % colors.size])
            if (slices.isEmpty()) {
                EmptyChartHint("所选范围暂无软件使用数据")
            } else {
                DonutChart(
                    slices = slices,
                    centerTitle = TimeFormat.duration(summary.totalMs),
                    centerSubtitle = "全部软件总时长",
                )
                LegendList(slices, summary.totalMs)
            }
        }
    }
}

@Composable
private fun RingSectionCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun LegendList(slices: List<DonutSlice>, total: Long) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        slices.forEach { slice ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).background(slice.color, CircleShape))
                Spacer(Modifier.width(7.dp))
                Text(
                    slice.label,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "${TimeFormat.duration(slice.value)} · ${percentText(slice.value, total)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun EmptyChartHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(24.dp),
    )
}

@Composable
private fun TimelineTab(state: UiState) {
    val summary = state.summary
    val hourly = summary?.hourlyMs ?: List(24) { 0L }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Text("每小时总时长曲线", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(
            "所选范围每小时的前台 + 后台音频总时长（跨天按本地小时累计）",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        if (summary == null || hourly.all { it <= 0L }) {
            EmptyChartHint("所选范围暂无使用数据")
        } else {
            UsageLineChart(values = hourly, cumulative = false, modifier = Modifier.fillMaxWidth())
            HourAxisLabels()
            val peak = hourly.maxOrNull() ?: 0L
            Text(
                "峰值 ${TimeFormat.duration(peak)} / 小时 · 总计 ${TimeFormat.duration(summary.totalMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CumulativeTab(state: UiState) {
    val summary = state.summary
    val hourly = summary?.hourlyMs ?: List(24) { 0L }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Text("所选范围累计使用趋势", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(
            "从 0 点起按小时累计的前台 + 后台音频总时长",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        if (summary == null || hourly.all { it <= 0L }) {
            EmptyChartHint("所选范围暂无使用数据")
        } else {
            UsageLineChart(values = hourly, cumulative = true, modifier = Modifier.fillMaxWidth())
            HourAxisLabels()
            Text(
                "当前累计 ${TimeFormat.duration(summary.totalMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BarTab(state: UiState) {
    val summary = state.summary
    val hourly = summary?.hourlyMs ?: List(24) { 0L }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Text("每小时总时长", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(
            "按本地小时统计前台 + 后台音频",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        if (summary == null || hourly.all { it <= 0L }) {
            EmptyChartHint("所选范围暂无使用数据")
        } else {
            HourlyChart(hourly = hourly, modifier = Modifier.fillMaxWidth())
            HourAxisLabels()
            val peak = hourly.maxOrNull() ?: 0L
            Text(
                "峰值 ${TimeFormat.duration(peak)} / 小时 · 总计 ${TimeFormat.duration(summary.totalMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HourAxisLabels() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf("0时", "6时", "12时", "18时", "23时").forEach {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DataSheetContent(state: UiState) {
    val summary = state.summary
    val hourly = summary?.hourlyMs ?: List(24) { 0L }
    val cancelled = state.cancelledBuiltins.count { it in DefaultExclusions.PACKAGES }
    val builtinActive = DefaultExclusions.PACKAGES.size - cancelled
    val custom = state.extraExclusions.count { it !in DefaultExclusions.PACKAGES }

    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
    ) {
        Text("原始文字数据", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))

        Text("非零小时列表", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        val lines = buildList {
            for (i in 0 until 24) {
                val v = hourly.getOrElse(i) { 0L }
                if (v > 0L) add("%02d:00–%02d:00  %s".format(i, (i + 1) % 24, TimeFormat.duration(v)))
            }
        }
        if (lines.isEmpty()) {
            Text("暂无", style = MaterialTheme.typography.bodySmall)
        } else {
            lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))

        Text(
            "已排除系统组件前台：${TimeFormat.duration(summary?.excludedForegroundMs ?: 0L)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Text("排除名单统计", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    }
}

private fun percentText(value: Long, total: Long): String {
    if (total <= 0L || value <= 0L) return "0%"
    val pct = value.toDouble() / total.toDouble() * 100.0
    return String.format(Locale.CHINA, "%.1f%%", pct)
}