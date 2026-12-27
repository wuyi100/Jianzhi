package com.wuyi.jianzhi.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wuyi.jianzhi.AppViewModel
import com.wuyi.jianzhi.UiState
import com.wuyi.jianzhi.core.engine.BuiltinTags
import com.wuyi.jianzhi.core.engine.Tag
import com.wuyi.jianzhi.core.engine.TagResolver
import com.wuyi.jianzhi.core.engine.TimeFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * v0.3.1 首页「标签」弹窗：
 * 顶部「标签」+ 右侧「设置」（进入应用标签管理）；
 * 中间是按当前时间范围有使用时长的标签 chips（含未分类），默认选中时长最大的标签；
 * 下方显示所选标签的总时长 / 占比、前台与后台音频拆分，以及对应的 App 列表。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagDialog(
    state: UiState,
    onDismiss: () -> Unit,
    onOpenManage: () -> Unit,
) {
    val stats = state.tagStats
    var selectedTagId by rememberSaveable { mutableStateOf<String?>(null) }

    // 当前范围变化后，如果原来选中的标签已有数据消失，则回退到有数据的标签（默认最大）。
    val selected = stats.firstOrNull { it.tagId == selectedTagId } ?: stats.firstOrNull()
    val tagIdsKey = remember(stats) { stats.joinToString(",") { it.tagId } }
    LaunchedEffect(tagIdsKey) {
        if (selectedTagId != null && stats.none { it.tagId == selectedTagId }) {
            selectedTagId = stats.firstOrNull()?.tagId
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
                        .heightIn(max = 640.dp)
                        .padding(16.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "标签",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "${rangeDisplayTitle(state)} · 总计 ${tagDuration(state.summary?.totalMs ?: 0L)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = onOpenManage) { Text("设置") }
                    }

                    Spacer(Modifier.height(10.dp))
                    if (stats.isEmpty()) {
                        Text(
                            "当前时间范围暂无使用记录。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            stats.forEach { stat ->
                                val isSelected = selected?.tagId == stat.tagId
                                Surface(
                                    onClick = { selectedTagId = stat.tagId },
                                    shape = RoundedCornerShape(50),
                                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    ) {
                                        Text(
                                            stat.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                                            else MaterialTheme.colorScheme.onSurface,
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            tagDuration(stat.totalMs),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }

                        val current = selected
                        if (current != null) {
                            Spacer(Modifier.height(12.dp))
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            current.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            "${tagDuration(current.totalMs)} · 占比 ${percent(current.share)}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        "前台 ${tagDuration(current.foregroundMs)} · 后台音频 ${tagDuration(current.backgroundAudioMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            Spacer(Modifier.height(8.dp))
                            Text(
                                "应用（${current.apps.size}）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(2.dp))
                            val maxMs = remember(current.apps) { current.apps.maxOfOrNull { it.totalMs }?.coerceAtLeast(1L) ?: 1L }
                            // 去除外层 verticalScroll，仅保留单一 LazyColumn，消除嵌套滚动手势冲突。
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                            ) {
                                items(current.apps, key = { it.pkg }) { app ->
                                    AppUsageRow(
                                        pkg = app.pkg,
                                        ms = app.totalMs,
                                        maxMs = maxMs,
                                        kindLabel = if (app.backgroundAudioMs > 0) {
                                            "含后台音频 ${tagDuration(app.backgroundAudioMs)}"
                                        } else null,
                                        durationText = tagDuration(app.totalMs),
                                    )
                                }
                            }
                            Text(
                                "统计口径：前台 + 后台音频都按 App 当前标签计入，与首页「总计使用」一致；使用系统修正后的数值，改标签后历史统计实时重算。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) {
                        Spacer(Modifier.weight(1f))
                        OutlinedButton(onClick = onDismiss) { Text("关闭") }
                    }
                }
            }
        }
    }
}

/** 小于 1 分钟时显示秒，避免有使用时长的标签 / 应用被显示成「0分」。 */
private fun tagDuration(ms: Long): String {
    if (ms in 1L until 60000L) return "${(ms / 1000L).coerceAtLeast(1L)}秒"
    return TimeFormat.duration(ms)
}

private fun percent(share: Float): String =
    String.format(Locale.CHINA, "%.1f%%", share * 100f)

/**
 * 应用标签管理（TagDialog 右上角「设置」进入）：
 * - 所有已安装应用 + 搜索；点应用弹出标签单选列表；
 * - 普通模式只用内置标签；
 * - 专业模式额外提供自定义标签的新建 / 改名 / 删除（基础文字能力，最多 12 个字）。
 */
@Composable
fun TagManageDialog(state: UiState, vm: AppViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var apps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
    var pickPkg by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            loadInstalledApps(context).filter { it.installed }
        }
        loading = false
    }

    val allTags = state.tags.ifEmpty { BuiltinTags.ALL }
    val tagById = remember(allTags) { allTags.associateBy { it.id } }
    val sorted = remember(apps) {
        apps.sortedWith(
            compareBy<InstalledApp> { if (it.hasLauncher) 0 else 1 }
                .thenBy { it.label.lowercase() }
                .thenBy { it.pkg }
        )
    }
    val q = query.trim()
    val filtered = remember(sorted, q) {
        if (q.isEmpty()) sorted
        else sorted.filter { it.label.contains(q, ignoreCase = true) || it.pkg.contains(q, ignoreCase = true) }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxSize(),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "应用标签管理",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "点击应用设置标签；未手动设置的常见应用按内置默认映射归类。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = onDismiss) { Text("完成") }
                    }

                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("搜索应用名称或包名") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Default.Clear, contentDescription = "清空搜索")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))

                    if (loading) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator()
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    "正在读取应用列表…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        LazyColumn(Modifier.fillMaxSize()) {
                            if (state.proMode) {
                                item(key = "custom_tags") {
                                    CustomTagSection(state = state, vm = vm)
                                    Spacer(Modifier.height(10.dp))
                                }
                            } else {
                                item(key = "plain_note") {
                                    Text(
                                        "当前为普通模式：可使用内置标签；新建 / 改名 / 删除自定义标签请开启专业模式。",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(vertical = 4.dp),
                                    )
                                    Spacer(Modifier.height(4.dp))
                                }
                            }
                            item(key = "apps_header") {
                                Text(
                                    if (q.isEmpty()) "所有已安装应用（${filtered.size}）" else "搜索结果（${filtered.size}）",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(vertical = 4.dp),
                                )
                            }
                            if (filtered.isEmpty()) {
                                item(key = "empty") {
                                    Text(
                                        "没有匹配的应用",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(vertical = 12.dp),
                                    )
                                }
                            } else {
                                items(filtered, key = { it.pkg }) { app ->
                                    val manualId = state.appTagLinks[app.pkg]?.firstOrNull()?.tagId
                                    val currentId = manualId ?: TagResolver.defaultTagId(app.pkg)
                                    val currentName = tagById[currentId]?.name ?: "未分类"
                                    AppTagRow(
                                        app = app,
                                        tagText = if (manualId == null) "$currentName · 默认" else currentName,
                                        manual = manualId != null,
                                        onClick = { pickPkg = app.pkg },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val pkg = pickPkg
    if (pkg != null) {
        val label = apps.firstOrNull { it.pkg == pkg }?.label ?: pkg
        val currentId = TagResolver.primaryTagId(pkg, state.appTagLinks)
        AlertDialog(
            onDismissRequest = { pickPkg = null },
            title = { Text("设置标签 · $label") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    allTags.forEach { tag ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    vm.setAppTag(pkg, tag.id)
                                    pickPkg = null
                                }
                                .padding(vertical = 6.dp),
                        ) {
                            RadioButton(
                                selected = currentId == tag.id,
                                onClick = {
                                    vm.setAppTag(pkg, tag.id)
                                    pickPkg = null
                                },
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(tag.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            if (!tag.builtin) {
                                Text(
                                    "自定义",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickPkg = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun AppTagRow(
    app: InstalledApp,
    tagText: String,
    manual: Boolean,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    var icon by remember(app.pkg, app.installed) {
        mutableStateOf(app.icon ?: if (app.installed) com.wuyi.jianzhi.util.AppMetaCache.getCachedIcon(app.pkg) else null)
    }
    LaunchedEffect(app.pkg, app.installed) {
        if (icon == null && app.installed) {
            icon = com.wuyi.jianzhi.util.AppMetaCache.loadIcon(context, app.pkg)
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 7.dp),
    ) {
        val resolvedIcon = icon
        if (resolvedIcon != null) {
            Image(
                bitmap = resolvedIcon,
                contentDescription = null,
                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)),
            )
        } else {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))
                    .padding(0.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(app.label.take(1).uppercase(), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                app.label,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                app.pkg,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            tagText,
            style = MaterialTheme.typography.labelMedium,
            color = if (manual) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CustomTagSection(state: UiState, vm: AppViewModel) {
    val allTags = state.tags.ifEmpty { BuiltinTags.ALL }
    val customTags = allTags.filter { !it.builtin }
    var newName by rememberSaveable { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<Tag?>(null) }
    var deleteTarget by remember { mutableStateOf<Tag?>(null) }
    val newError = validateLocalTagName(newName, allTags, excludeId = null)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("自定义标签", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                "仅专业模式可用；内置 8 个标签不可改名或删除，自定义标签最多 ${BuiltinTags.TAG_NAME_MAX_LEN} 个字。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            if (customTags.isEmpty()) {
                Text(
                    "还没有自定义标签",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                customTags.forEach { tag ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            tag.name,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { renameTarget = tag }) { Text("改名") }
                        TextButton(onClick = { deleteTarget = tag }) {
                            Text("删除", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = {
                        if (it.length <= BuiltinTags.TAG_NAME_MAX_LEN) newName = it
                    },
                    label = { Text("新建标签名称") },
                    singleLine = true,
                    isError = newName.isNotEmpty() && newError != null,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        vm.addCustomTag(newName)
                        newName = ""
                    },
                    enabled = newName.isNotBlank() && newError == null,
                ) { Text("新建") }
            }
            if (newName.isNotEmpty() && newError != null) {
                Text(
                    newError,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }

    val rename = renameTarget
    if (rename != null) {
        RenameTagDialog(
            tag = rename,
            allTags = allTags,
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                vm.renameCustomTag(rename.id, name)
                renameTarget = null
            },
        )
    }

    val delete = deleteTarget
    if (delete != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除标签「${delete.name}」？") },
            text = { Text("关联该标签的 App 会自动回退为「未分类」，历史统计按未分类实时重算；此操作不可恢复。") },
            confirmButton = {
                Button(
                    onClick = {
                        vm.deleteCustomTag(delete.id)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun RenameTagDialog(
    tag: Tag,
    allTags: List<Tag>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var draft by remember(tag.id) { mutableStateOf(tag.name) }
    val error = validateLocalTagName(draft, allTags, excludeId = tag.id)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("标签改名") },
        text = {
            Column {
                OutlinedTextField(
                    value = draft,
                    onValueChange = {
                        if (it.length <= BuiltinTags.TAG_NAME_MAX_LEN) draft = it
                    },
                    label = { Text("标签名称（最多 ${BuiltinTags.TAG_NAME_MAX_LEN} 个字）") },
                    singleLine = true,
                    isError = error != null,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Text(
                        error,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(draft.trim()) },
                enabled = error == null,
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

private fun validateLocalTagName(raw: String, tags: List<Tag>, excludeId: String?): String? {
    val name = raw.trim()
    if (name.isEmpty()) return "标签名称不能为空"
    if (name.length > BuiltinTags.TAG_NAME_MAX_LEN) return "标签名称最多 ${BuiltinTags.TAG_NAME_MAX_LEN} 个字符"
    if (tags.any { it.id != excludeId && it.name.equals(name, ignoreCase = true) }) return "已存在同名标签"
    return null
}
