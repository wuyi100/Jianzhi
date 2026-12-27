package com.wuyi.jianzhi.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.wuyi.jianzhi.AppViewModel
import com.wuyi.jianzhi.UiState
import com.wuyi.jianzhi.core.engine.AppSummary
import com.wuyi.jianzhi.core.engine.TimeFormat
import com.wuyi.jianzhi.util.ProTemplate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun HomeScreen(state: UiState, vm: AppViewModel, modifier: Modifier = Modifier, onOpenSettings: () -> Unit) {
    val summary = state.summary
    val settings = state.proSettings

    // v0.3.0 REQ-009：展示层 / 处理层模块开关真实联动（总开关 + 子项开关）。
    val showTotalCard = ProTemplate.isChildEnabled(settings, "view.cards", "total")
    val showScreenCard = ProTemplate.isChildEnabled(settings, "view.cards", "screen")
    val showForegroundCard = ProTemplate.isChildEnabled(settings, "view.cards", "foreground")
    val showBackgroundAudioCard = ProTemplate.isChildEnabled(settings, "view.cards", "background_audio")
    val showHourlyUi = ProTemplate.isChildEnabled(settings, "view.hourly_chart", "hourly_chart")
    val showRankingUi = ProTemplate.isChildEnabled(settings, "view.ranking", "ranking")
    val showComparisonUi = ProTemplate.isChildEnabled(settings, "view.comparison_dialog", "comparison") &&
        ProTemplate.isEnabled(settings, "processor.comparison")
    val showProViewUi = ProTemplate.isChildEnabled(settings, "view.pro_view", "pro_view")
    val showDateRangeUi = ProTemplate.isChildEnabled(settings, "view.date_range", "date_range")
    val showTagsUi = ProTemplate.isChildEnabled(settings, "view.tags", "tag_button")
    val aggregationOn = ProTemplate.isEnabled(settings, "processor.aggregation")

    var rangeDialogOpen by rememberSaveable { mutableStateOf(false) }
    var comparisonOpen by rememberSaveable { mutableStateOf(false) }
    var visualizationOpen by rememberSaveable { mutableStateOf(false) }
    var rankingOpen by rememberSaveable { mutableStateOf(false) }
    var tagsOpen by rememberSaveable { mutableStateOf(false) }
    var tagManageOpen by rememberSaveable { mutableStateOf(false) }
    var rankingOrigin by remember { mutableStateOf(TransformOrigin.Center) }

    // 模块被关闭时，把对应的展开层/Dialog 状态一并收起，避免残留可交互入口。
    LaunchedEffect(showRankingUi) { if (!showRankingUi) rankingOpen = false }
    LaunchedEffect(showComparisonUi) { if (!showComparisonUi) comparisonOpen = false }
    LaunchedEffect(showProViewUi) { if (!showProViewUi) visualizationOpen = false }
    LaunchedEffect(showTagsUi) {
        if (!showTagsUi) {
            tagsOpen = false
            tagManageOpen = false
        }
    }
    LaunchedEffect(showDateRangeUi) { if (!showDateRangeUi) rangeDialogOpen = false }

    Box(modifier = modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // 顶部 UI 栏固定在内容区上方，卡片展开时不覆盖它。
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("简知", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(
                        rangeDisplayTitle(state),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text("专业版", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                Switch(checked = state.proMode, onCheckedChange = { vm.setProMode(it) })
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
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
                    if (!aggregationOn) {
                        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.errorContainer) {
                            Text(
                                "聚合模块已在专业模式中停用：当前无法生成统计汇总，首页数值按 0 显示。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                            )
                        }
                    }

                    // v0.3.1：顶部按钮顺序 时间范围 → 实证对照（若开启）→ 标签，各自受展示层模块开关控制。
                    if (showDateRangeUi || showComparisonUi || showTagsUi) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (showDateRangeUi) {
                                OutlinedButton(onClick = { rangeDialogOpen = true }) { Text("时间范围") }
                            }
                            if (showComparisonUi) {
                                if (showDateRangeUi) Spacer(Modifier.width(8.dp))
                                OutlinedButton(onClick = { comparisonOpen = true }) { Text("实证对照") }
                            }
                            if (showTagsUi) {
                                if (showDateRangeUi || showComparisonUi) Spacer(Modifier.width(8.dp))
                                OutlinedButton(onClick = { tagsOpen = true }) { Text("标签") }
                            }
                        }
                    }
                    if (showComparisonUi && state.isSingleDay && state.systemMinutes != null) {
                        Text(
                            "系统数字 ${state.systemMinutes} 分钟",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    val openRanking: (TransformOrigin) -> Unit = {
                        rankingOrigin = it
                        rankingOpen = true
                    }
                    val cardClickEnabled = showRankingUi && summary != null

                    if (showTotalCard || showScreenCard) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (showTotalCard) {
                                StatCard(
                                    "总计使用",
                                    TimeFormat.duration(summary?.totalMs ?: 0),
                                    "前台 + 计入后台",
                                    Modifier.weight(1f),
                                    onClick = if (cardClickEnabled) {
                                        { openRanking(TransformOrigin(0.25f, 0.18f)) }
                                    } else null,
                                )
                            }
                            if (showScreenCard) {
                                StatCard(
                                    "屏幕在线",
                                    TimeFormat.duration(summary?.screenMs ?: 0),
                                    "亮屏且解锁",
                                    Modifier.weight(1f),
                                    onClick = if (cardClickEnabled) {
                                        { openRanking(TransformOrigin(0.75f, 0.18f)) }
                                    } else null,
                                )
                            }
                        }
                    }

                    // v0.2.2 REQ-005：原「专业视图」改名「可视化视图」；v0.3.0 可由 view.pro_view 关闭。
                    if (showProViewUi) {
                        OutlinedButton(onClick = { visualizationOpen = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("可视化视图")
                        }
                    }

                    if (showForegroundCard || showBackgroundAudioCard) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (showForegroundCard) {
                                StatCard(
                                    "前台应用",
                                    TimeFormat.duration(summary?.foregroundMs ?: 0),
                                    "已排除系统组件",
                                    Modifier.weight(1f),
                                    onClick = if (cardClickEnabled) {
                                        { openRanking(TransformOrigin(0.25f, 0.52f)) }
                                    } else null,
                                )
                            }
                            if (showBackgroundAudioCard) {
                                StatCard(
                                    "后台音频",
                                    TimeFormat.duration(summary?.backgroundAudioMs ?: 0),
                                    "需通知使用权",
                                    Modifier.weight(1f),
                                    onClick = if (cardClickEnabled) {
                                        { openRanking(TransformOrigin(0.75f, 0.52f)) }
                                    } else null,
                                )
                            }
                        }
                    }

                    if (showHourlyUi) {
                        JianzhiCard {
                            SectionTitle("24 小时分布")
                            if (!state.isSingleDay) {
                                Text(
                                    "所选范围按本地小时跨天累计",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            HourlyChart(hourly = summary?.hourlyMs ?: emptyList(), modifier = Modifier.fillMaxWidth())
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                listOf("0时", "6时", "12时", "18时", "23时").forEach {
                                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            val peak = summary?.hourlyMs?.maxOrNull() ?: 0L
                            Text(
                                "峰值 ${TimeFormat.duration(peak)} / 小时",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    // v0.2.2 REQ-001：统一按「前台 + 后台音频总时长」排行；整块可点击展开完整列表。
                    if (showRankingUi) {
                        JianzhiCard(modifier = Modifier.clickable { openRanking(TransformOrigin(0.5f, 0.55f)) }) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Box(Modifier.weight(1f)) { SectionTitle("应用使用排行") }
                                Text(
                                    "展开全部 ›",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            val apps = summary?.appSummaries ?: emptyList()
                            if (apps.isEmpty()) {
                                Text(
                                    "暂无数据。请确认已授予「使用情况访问」并开始记录。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                val maxMs = apps.maxOf { it.totalMs }.coerceAtLeast(1L)
                                apps.take(8).forEach {
                                    AppUsageRow(pkg = it.pkg, ms = it.totalMs, maxMs = maxMs, kindLabel = "总时长")
                                }
                            }
                            val audio = summary?.audioApps ?: emptyList()
                            if (audio.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text("后台音频", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                val maxAudio = audio.maxOf { it.ms }.coerceAtLeast(1L)
                                audio.take(3).forEach {
                                    AppUsageRow(pkg = it.pkg, ms = it.ms, maxMs = maxAudio, kindLabel = "后台音频")
                                }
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

                // 原地卡片展开：从所点卡片位置放大渐变，只覆盖内容区（不盖顶部栏与底部导航）。
                RankingOverlayHost(
                    visible = rankingOpen && showRankingUi,
                    origin = rankingOrigin,
                    state = state,
                    onClose = { rankingOpen = false },
                    modifier = Modifier.matchParentSize().zIndex(2f),
                )
            }
        }
    }

    if (rangeDialogOpen && showDateRangeUi) {
        DateRangeDialog(state = state, vm = vm, onDismiss = { rangeDialogOpen = false })
    }
    if (comparisonOpen && showComparisonUi) {
        ComparisonDialog(state = state, vm = vm, onDismiss = { comparisonOpen = false })
    }
    if (visualizationOpen && showProViewUi) {
        VisualizationDialog(state = state, onDismiss = { visualizationOpen = false })
    }
    if (tagsOpen && showTagsUi) {
        TagDialog(
            state = state,
            onDismiss = { tagsOpen = false },
            onOpenManage = {
                tagsOpen = false
                tagManageOpen = true
            },
        )
    }
    if (tagManageOpen && showTagsUi) {
        TagManageDialog(
            state = state,
            vm = vm,
            onDismiss = {
                tagManageOpen = false
                tagsOpen = true
            },
        )
    }
}

@Composable
private fun RankingOverlayHost(
    visible: Boolean,
    origin: TransformOrigin,
    state: UiState,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)) + scaleIn(
            initialScale = 0.85f,
            transformOrigin = origin,
            animationSpec = tween(260),
        ),
        exit = fadeOut(tween(160)) + scaleOut(
            targetScale = 0.9f,
            transformOrigin = origin,
            animationSpec = tween(200),
        ),
        modifier = modifier,
    ) {
        RankingOverlay(state = state, onClose = onClose, backEnabled = visible)
    }
}

@Composable
private fun RankingOverlay(state: UiState, onClose: () -> Unit, backEnabled: Boolean) {
    var selectedPkg by rememberSaveable { mutableStateOf<String?>(null) }
    val rankingListState = rememberLazyListState()

    // 系统返回键：详情页先回排行，排行层再关闭；仅在展开层可见时接管。
    BackHandler(enabled = backEnabled) {
        if (selectedPkg != null) selectedPkg = null else onClose()
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            ) {
                IconButton(onClick = { if (selectedPkg != null) selectedPkg = null else onClose() }) {
                    Icon(
                        if (selectedPkg != null) Icons.AutoMirrored.Filled.ArrowBack else Icons.Default.Close,
                        contentDescription = if (selectedPkg != null) "返回排行" else "关闭排行",
                    )
                }
                Text(
                    if (selectedPkg != null) "应用详情" else "应用使用排行",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (selectedPkg == null) {
                    Text(
                        "按总时长降序",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                }
            }

            AnimatedContent(
                targetState = selectedPkg,
                transitionSpec = {
                    (fadeIn(tween(220)) + scaleIn(initialScale = 0.96f, animationSpec = tween(240)))
                        .togetherWith(fadeOut(tween(160)))
                },
                label = "rankingToAppDetail",
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) { pkg ->
                if (pkg == null) {
                    FullRankingList(state = state, listState = rankingListState, onSelectApp = { selectedPkg = it })
                } else {
                    AppDetailContent(state = state, pkg = pkg)
                }
            }
        }
    }
}

@Composable
private fun FullRankingList(state: UiState, listState: LazyListState, onSelectApp: (String) -> Unit) {
    val apps = state.summary?.appSummaries ?: emptyList()
    val maxMs = remember(apps) { apps.maxOfOrNull { it.totalMs }?.coerceAtLeast(1L) ?: 1L }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        item(key = "ranking_header") {
            Text(
                "范围：${rangeDisplayTitle(state)} · 口径：前台时长 + 后台音频时长（排除系统组件）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        if (apps.isEmpty()) {
            item(key = "ranking_empty") {
                Text(
                    "暂无应用排行数据。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
        } else {
            items(apps, key = { it.pkg }) { app ->
                AppUsageRow(
                    pkg = app.pkg,
                    ms = app.totalMs,
                    maxMs = maxMs,
                    kindLabel = "总时长",
                    onClick = { onSelectApp(app.pkg) },
                )
            }
        }
        item(key = "ranking_footer") {
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun AppDetailContent(state: UiState, pkg: String) {
    val summary = state.summary
    val app: AppSummary? = summary?.appSummaries?.firstOrNull { it.pkg == pkg }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (app == null) {
            Text("找不到该应用的当前范围统计。", style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        val rangeSummary = summary ?: return@Column

        // 字段顺序固定（REQ-001）：图标/名称 → 前台 → 后台 → 总时长 → 占比分布 → 24 小时分布。
        AppIdentityRow(pkg = pkg)
        Spacer(Modifier.height(2.dp))
        DetailMetricRow("前台时长", TimeFormat.duration(app.foregroundMs))
        DetailMetricRow("后台时长", TimeFormat.duration(app.backgroundAudioMs))
        DetailMetricRow("总时长", TimeFormat.duration(app.totalMs), emphasize = true)

        JianzhiCard {
            SectionTitle("占比分布")
            Spacer(Modifier.height(8.dp))
            Text(
                "本应用前台 / 后台构成",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ShareBar(
                label = "前台",
                value = app.foregroundMs,
                total = app.totalMs,
                color = MaterialTheme.colorScheme.primary,
            )
            ShareBar(
                label = "后台",
                value = app.backgroundAudioMs,
                total = app.totalMs,
                color = MaterialTheme.colorScheme.tertiary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "占全部软件总时长",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ShareBar(
                label = "占全部软件",
                value = app.totalMs,
                total = rangeSummary.totalMs,
                color = MaterialTheme.colorScheme.secondary,
            )
        }

        JianzhiCard {
            SectionTitle("24 小时分布")
            Spacer(Modifier.height(8.dp))
            val hourly = rangeSummary.appHourlyMs[pkg] ?: List(24) { 0L }
            HourlyChart(hourly = hourly, modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("0时", "6时", "12时", "18时", "23时").forEach {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                "峰值 ${TimeFormat.duration(hourly.maxOrNull() ?: 0L)} / 小时",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun DetailMetricRow(label: String, value: String, emphasize: Boolean = false) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (emphasize) FontWeight.Bold else FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun ShareBar(label: String, value: Long, total: Long, color: Color) {
    val fraction = if (total > 0L) (value.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val pct = if (total > 0L) (value.toDouble() / total.toDouble() * 100.0) else 0.0
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Text(
                "${TimeFormat.duration(value)} · ${String.format(Locale.CHINA, "%.1f%%", pct)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            if (fraction > 0f) {
                Box(
                    Modifier.fillMaxWidth(fraction).height(8.dp).clip(RoundedCornerShape(4.dp)).background(color),
                )
            }
        }
    }
}