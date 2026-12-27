package com.wuyi.jianzhi.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.wuyi.jianzhi.AppViewModel
import com.wuyi.jianzhi.UiState
import com.wuyi.jianzhi.util.ModuleManifest
import com.wuyi.jianzhi.util.ModuleSetting
import com.wuyi.jianzhi.util.ModuleType
import com.wuyi.jianzhi.util.ProConfigStore
import com.wuyi.jianzhi.util.ProTemplate
import com.wuyi.jianzhi.util.TemplateParseResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 专业版「配置」页（v0.3.0 REQ-009）。
 * 13 个内置模块的开关与排序真实联动：5 个展示层模块支持「总开关 + 子项开关」，
 * 8 个数据源/处理层模块也允许开关，但区域上方显示风险警告；不加载外部代码。
 */
@Composable
fun ConfigScreen(state: UiState, vm: AppViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember { ProConfigStore(context) }
    var settings by remember { mutableStateOf(store.load()) }
    val scope = rememberCoroutineScope()
    // v0.3.1：三层模块区域默认全部折叠，点层标题展开 / 收起。
    var sourceExpanded by remember { mutableStateOf(false) }
    var processorExpanded by remember { mutableStateOf(false) }
    var viewExpanded by remember { mutableStateOf(false) }

    fun apply(next: Map<String, ModuleSetting>) {
        settings = next
        store.save(next)
        // v0.3.0：保存后立刻同步到首页 / 设置页 / 采集服务读取的同一份配置。
        vm.onProConfigChanged()
    }

    // 导入：系统文件选择器 OpenDocument → 读取 JSON → 校验 → 应用并持久化。
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val textResult = withContext(Dispatchers.IO) {
                    runCatching { ProConfigStore.readText(context, uri) }
                }
                val text = textResult.getOrElse { e ->
                    vm.setMessage("导入失败：${e.message ?: "无法读取文件"}")
                    return@launch
                }
                when (val parsed = ProTemplate.parse(text, settings)) {
                    is TemplateParseResult.Ok -> {
                        apply(parsed.settings)
                        val enabled = ProTemplate.enabledCount(parsed.settings)
                        val disabled = parsed.settings.size - enabled
                        val extra = buildString {
                            if (parsed.unknownIds.isNotEmpty()) append("；已忽略未知模块 ${parsed.unknownIds.size} 个")
                            if (parsed.missingIds.isNotEmpty()) append("；模板未包含的内置模块保持原设置 ${parsed.missingIds.size} 个")
                        }
                        vm.setMessage("已导入模板：启用 $enabled 个，停用 $disabled 个$extra")
                    }
                    is TemplateParseResult.Error -> vm.setMessage("导入失败：${parsed.message}")
                }
            }
        }
    }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("配置", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "专业版 · v0.3.1 模块联动（仅管理内置模块，不加载外部代码）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { vm.refresh() }) { Text("刷新") }
        }

        // 1. 数据源与权限状态
        JianzhiCard {
            SectionTitle("数据源与权限状态")
            Spacer(Modifier.height(4.dp))
            DataSourceStatusRow(
                title = "系统源 · UsageStats",
                desc = "基准线：应用进 / 退前台、亮 / 灭屏、锁屏 / 解锁",
                granted = state.permissions.usageAccess,
            )
            DataSourceStatusRow(
                title = "通知使用权 · MediaSession",
                desc = "后台音频采样（只读媒体会话）",
                granted = state.permissions.notificationListener,
            )
            DataSourceStatusRow(
                title = "无障碍（占位）",
                desc = "只把窗口包名 / 类名记在内存，不读页面文字，不参与计时校正",
                granted = state.permissions.accessibility,
            )
            Text(
                "无障碍只读范围：应用包名 / 窗口类名（仅内存，不落库）。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(6.dp))
            DataSourceStatusRow(
                title = "第三方自动化 / 外部接口",
                desc = "Tasker / 快捷指令 / Webhook / 本地 API",
                granted = false,
                pending = true,
            )
            DataSourceStatusRow(
                title = "Shizuku",
                desc = "进程、后台存活、耗电、唤醒等增强（规划）",
                granted = false,
                pending = true,
            )
            DataSourceStatusRow(
                title = "root",
                desc = "更深层进程 / 内核唤醒 / 电池统计（高风险）",
                granted = false,
                pending = true,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "以上仅显示状态；当前版本不提供第三方 / Shizuku / root 的开启入口，也不会采集这些来源的数据。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 2. 模块管理（v0.3.1 真实联动 + 三层折叠）
        JianzhiCard {
            SectionTitle("模块管理")
            Spacer(Modifier.height(4.dp))
            Text(
                "v0.3.1：15 个内置模块开关真实联动；展示层支持「总开关 + 子项开关」，数据源/处理层会影响真实采集与处理，请谨慎操作。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "三层区域默认收起，点层标题展开；每个模块名下方标注它负责做什么。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            for (type in ModuleType.entries) {
                val expanded = when (type) {
                    ModuleType.SOURCE -> sourceExpanded
                    ModuleType.PROCESSOR -> processorExpanded
                    ModuleType.VIEW -> viewExpanded
                }
                val ordered = ProTemplate.ordered(type, settings)
                val active = ordered.count { settings[it.id]?.enabled == true }
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth().clickable {
                        when (type) {
                            ModuleType.SOURCE -> sourceExpanded = !sourceExpanded
                            ModuleType.PROCESSOR -> processorExpanded = !processorExpanded
                            ModuleType.VIEW -> viewExpanded = !viewExpanded
                        }
                    },
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (expanded) "▾" else "▸",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${type.label} · ${type.key}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "$active/${ordered.size} 启用 · ${if (expanded) "收起" else "展开"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (!expanded) continue

                val showRiskWarning = (type == ModuleType.SOURCE) ||
                    (type == ModuleType.PROCESSOR && !sourceExpanded)
                if (showRiskWarning) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(
                                Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "警告：数据源层与处理层共 8 个模块涉及采集、聚合、对照、保留清理与厂商适配。非专业人士操作可能会导致应用无法正常使用或统计数据异常；如不确定，请保持默认开启。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                ordered.forEachIndexed { index, manifest ->
                    val current = settings[manifest.id] ?: ModuleSetting(
                        enabled = true,
                        order = index,
                        children = manifest.children.associate { it.id to true },
                    )
                    ModuleItem(
                        manifest = manifest,
                        setting = current,
                        canMoveUp = index > 0,
                        canMoveDown = index < ordered.lastIndex,
                        onToggle = { enabled ->
                            apply(ProTemplate.setEnabled(settings, manifest.id, enabled))
                        },
                        onChildToggle = { childId, enabled ->
                            apply(ProTemplate.setChildEnabled(settings, manifest.id, childId, enabled))
                        },
                        onMoveUp = { apply(ProTemplate.move(type, manifest.id, -1, settings)) },
                        onMoveDown = { apply(ProTemplate.move(type, manifest.id, 1, settings)) },
                    )
                    if (index < ordered.lastIndex) Spacer(Modifier.height(8.dp))
                }
            }
        }

        // 3. 配置模板
        JianzhiCard {
            SectionTitle("配置模板")
            Spacer(Modifier.height(4.dp))
            Text(
                "导出 / 导入模板仍只包含模块的启用状态与排序，不含任何使用记录或时间数据；展示层子项开关保存在本机配置中，不会随模板导出覆盖。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val msg = withContext(Dispatchers.IO) {
                                runCatching { store.exportToDownloads(settings) }
                                    .getOrElse { "导出失败：${it.message ?: "未知错误"}" }
                            }
                            vm.setMessage(msg)
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("导出模板") }
                OutlinedButton(
                    onClick = { importLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier.weight(1f),
                ) { Text("导入模板") }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "导出位置：下载/简知/jianzhi_pro_template_时间.json；导入通过系统文件选择器选择本应用导出的 JSON。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "模板字段：version；modules[].id / type / enabled / order。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 4. 专业版操作手册
        JianzhiCard {
            SectionTitle("专业版操作手册")
            Spacer(Modifier.height(4.dp))
            Text(
                ProTemplate.MANUAL_URL,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    try {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(ProTemplate.MANUAL_URL))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } catch (e: Exception) {
                        vm.setMessage("未找到可用的浏览器，无法打开操作手册")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("打开操作手册") }
            Spacer(Modifier.height(4.dp))
            Text(
                "将用浏览器打开 GitHub 页面，需要联网；不会上传任何本地数据。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 5. 专业版说明
        JianzhiCard {
            SectionTitle("专业版说明")
            Spacer(Modifier.height(4.dp))
            Text(
                "以下「当前可用」为 v0.3.1 实际已实现的能力；「规划中」不会在当前版本生效。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text("当前可用", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            listOf(
                "模块管理：15 个内置模块开关 / 上移下移真实联动，本地持久化",
                "三层折叠：数据源层 / 处理层 / 展示层默认收起，点标题展开；每个模块有作用说明小字",
                "展示层：view.cards / view.hourly_chart / view.ranking / view.comparison_dialog / view.pro_view / view.date_range / view.tags 支持总开关 + 子项开关",
                "数据源/处理层：8 个模块开关影响真实采集、聚合、对照、保留清理与厂商适配（带风险警告）",
                "标签体系：应用级 8 类内置标签 + 专业模式自定义标签（基础文字）；常见 App 默认映射，首页标签弹窗",
                "AI 数据导出：设置页「导出 AI」，默认近 7 天 JSON，可选 CSV / JSON + CSV（专业模式专属，普通模式入口点击后引导开启）",
                "配置模板：本地 JSON 导出 / 导入（下载/简知）",
                "数据源与权限状态查看（只读）",
                "专业版操作手册链接",
                "底部「配置」入口（专业版开关只控制该入口）",
            ).forEach { line ->
                Text("· $line", style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))
            Text("规划中", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            listOf(
                "Shizuku / root 数据源",
                "第三方插件与本地模块包",
                "第三方自动化 / 外部接口（Tasker / Webhook / 本地 API）",
                "页面识别、时间段模板、事后补标、退出时询问",
                "应用内 AI 日报 / 周报（当前版本只提供外部 AI 导出接口）",
                "配置模板分享、配置模板纳入展示层子项开关",
            ).forEach { line ->
                Text(
                    "· $line",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun DataSourceStatusRow(
    title: String,
    desc: String,
    granted: Boolean,
    pending: Boolean = false,
) {
    val tint = when {
        pending -> MaterialTheme.colorScheme.onSurfaceVariant
        granted -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.error
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        Icon(
            if (granted) Icons.Default.CheckCircle else Icons.Default.Warning,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            when {
                pending -> "待开放"
                granted -> "已开启"
                else -> "未开启"
            },
            style = MaterialTheme.typography.labelMedium,
            color = tint,
        )
    }
}

@Composable
private fun ModuleItem(
    manifest: ModuleManifest,
    setting: ModuleSetting,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggle: (Boolean) -> Unit,
    onChildToggle: (String, Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    var childrenExpanded by rememberSaveable(manifest.id) { mutableStateOf(false) }
    val childTotal = manifest.children.size
    val childEnabled = manifest.children.count { setting.children[it.id] ?: true }
    val statusText = when {
        !setting.enabled -> "已停用"
        childTotal > 0 && childEnabled < childTotal -> "部分启用（$childEnabled/$childTotal）"
        else -> "已启用"
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        manifest.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        manifest.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "${manifest.id} · v${manifest.version}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = setting.enabled, onCheckedChange = onToggle)
            }
            ManifestLine("类型", "${manifest.type.key}（${manifest.type.label}） · 来源 ${manifest.origin}（origin=builtin）")
            ManifestLine("权限", manifest.requiredPermissions.joinToString("；"))
            ManifestLine("输入", manifest.inputs.joinToString("；"))
            ManifestLine("输出", manifest.outputs.joinToString("；"))
            ManifestLine("配置", manifest.configSchema)
            ManifestLine("局限", manifest.limitations.joinToString("；"))

            if (childTotal > 0) {
                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = { childrenExpanded = !childrenExpanded },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (childrenExpanded) "收起子项开关（$childEnabled/$childTotal）"
                        else "子项开关（$childEnabled/$childTotal）"
                    )
                }
                if (childrenExpanded) {
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            manifest.children.forEach { child ->
                                val checked = setting.enabled && (setting.children[child.id] ?: true)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                ) {
                                    Text(
                                        child.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Switch(
                                        checked = checked,
                                        onCheckedChange = { enabled -> onChildToggle(child.id, enabled) },
                                        enabled = setting.enabled,
                                    )
                                }
                            }
                            Text(
                                "总开关会一次关闭/开启全部子项；总开关关闭时子项不可编辑。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onMoveUp, enabled = canMoveUp) { Text("上移") }
                TextButton(onClick = onMoveDown, enabled = canMoveDown) { Text("下移") }
                Spacer(Modifier.weight(1f))
                Text(
                    statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (setting.enabled) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ManifestLine(label: String, value: String) {
    Text(
        "$label：$value",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 2.dp),
    )
}

