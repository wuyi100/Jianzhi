package com.wuyi.jianzhi.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
 * 专业版「配置」页（v0.2 骨架，方案 §6 / 手册 §5）。
 * 仅管理内置模块的开关与排序，不加载外部代码、不实装 Shizuku / root / 第三方接口。
 */
@Composable
fun ConfigScreen(state: UiState, vm: AppViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember { ProConfigStore(context) }
    var settings by remember { mutableStateOf(store.load()) }
    val scope = rememberCoroutineScope()

    fun apply(next: Map<String, ModuleSetting>) {
        settings = next
        store.save(next)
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
                    "专业版 · v0.2 骨架（仅管理内置模块，不加载外部代码）",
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
                "以上仅显示状态；v0.2 不提供第三方 / Shizuku / root 的开启入口，也不会采集这些来源的数据。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 2. 模块管理（v0.2 骨架）
        JianzhiCard {
            SectionTitle("模块管理")
            Spacer(Modifier.height(4.dp))
            Text(
                "骨架：仅保存开关与排序，不改变当前采集行为，不加载外部代码",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "展示内置模块的 manifest（id / name / version / type / requiredPermissions / inputs / outputs / configSchema / limitations / origin=builtin）。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            for (type in ModuleType.entries) {
                val ordered = ProTemplate.ordered(type, settings)
                val active = ordered.count { settings[it.id]?.enabled == true }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${type.label} · ${type.key}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "$active/${ordered.size} 启用",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(4.dp))
                ordered.forEachIndexed { index, manifest ->
                    ModuleItem(
                        manifest = manifest,
                        setting = settings[manifest.id] ?: ModuleSetting(enabled = true, order = index),
                        canMoveUp = index > 0,
                        canMoveDown = index < ordered.lastIndex,
                        onToggle = { enabled ->
                            apply(ProTemplate.setEnabled(settings, manifest.id, enabled))
                        },
                        onMoveUp = { apply(ProTemplate.move(type, manifest.id, -1, settings)) },
                        onMoveDown = { apply(ProTemplate.move(type, manifest.id, 1, settings)) },
                    )
                    if (index < ordered.lastIndex) Spacer(Modifier.height(8.dp))
                }
            }
        }

        // 3. 展示面板（预留）
        JianzhiCard {
            SectionTitle("展示面板")
            Spacer(Modifier.height(4.dp))
            Text("首页卡片开关 / 排序", style = MaterialTheme.typography.titleSmall)
            Text(
                "预留（规划中）：v0.2 暂不提供首页卡片自定义，本区块不改变首页布局；实际展示能力以应用当前版本为准。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 4. 配置模板
        JianzhiCard {
            SectionTitle("配置模板")
            Spacer(Modifier.height(4.dp))
            Text(
                "导出 / 导入仅包含模块的启用状态与排序，不包含任何使用记录或时间数据。",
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

        // 5. 专业版操作手册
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

        // 6. 专业版说明
        JianzhiCard {
            SectionTitle("专业版说明")
            Spacer(Modifier.height(4.dp))
            Text(
                "测试阶段：以下「当前可用」为 v0.2 实际已实现的能力；「规划中」不会在 v0.2 生效。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text("当前可用", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            listOf(
                "模块管理骨架：内置模块启用 / 停用、上移 / 下移，本地持久化（不改变采集行为）",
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
                "标签体系、页面识别",
                "AI 日报 / 周报",
                "配置模板分享、展示面板自定义",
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
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onMoveUp, enabled = canMoveUp) { Text("上移") }
                TextButton(onClick = onMoveDown, enabled = canMoveDown) { Text("下移") }
                Spacer(Modifier.weight(1f))
                Text(
                    if (setting.enabled) "已启用" else "已停用",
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
