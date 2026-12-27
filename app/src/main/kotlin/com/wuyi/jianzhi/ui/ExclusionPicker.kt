package com.wuyi.jianzhi.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.drawable.toBitmap
import com.wuyi.jianzhi.AppViewModel
import com.wuyi.jianzhi.UiState
import com.wuyi.jianzhi.core.engine.DefaultExclusions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 应用列表条目：只含应用名、包名、图标、是否有桌面入口（方案 §5）。 */
data class InstalledApp(
    val pkg: String,
    val label: String,
    val icon: ImageBitmap?,
    val hasLauncher: Boolean,
    val isBuiltin: Boolean,
    val installed: Boolean,
)

/**
 * 排除名单图标选择器（方案 §5）：
 * 图标网格 + 搜索框 + 点击切换；已排除的（含内置 18 个）排在最前，其余有桌面入口的常用应用在前，再其余按名称。
 */
@Composable
fun ExclusionPicker(state: UiState, vm: AppViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var apps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
    // 首次打开选择器时说明用途；本次打开期间保留到用户点「知道了」，之后不再自动弹出。
    var showNotice by remember { mutableStateOf(!state.exclusionPickerSeen) }

    LaunchedEffect(Unit) {
        if (!state.exclusionPickerSeen) vm.markExclusionPickerSeen()
        apps = withContext(Dispatchers.IO) { loadInstalledApps(context) }
        loading = false
    }

    val excluded = state.excludedPackages
    val sorted = remember(apps, excluded) {
        apps.sortedWith(
            compareBy<InstalledApp> {
                when {
                    it.pkg in excluded -> 0
                    it.hasLauncher -> 1
                    else -> 2
                }
            }
                .thenBy { if (it.pkg in excluded && !it.installed) 1 else 0 }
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
                                "从应用列表选择",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "点击图标切换排除 / 不排除，内置默认项也在列表里",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = onDismiss) { Text("完成") }
                    }

                    if (showNotice) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "只读取应用名称、包名和图标，用于设置排除名单，不上传。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { showNotice = false }) { Text("知道了") }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(
                        "已排除 ${excluded.size} 个",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(6.dp))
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
                    } else if (filtered.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "没有匹配的应用",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 84.dp),
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(filtered, key = { it.pkg }) { app ->
                                AppGridItem(
                                    app = app,
                                    selected = app.pkg in excluded,
                                    onToggle = { vm.toggleExclusion(app.pkg) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppGridItem(app: InstalledApp, selected: Boolean, onToggle: () -> Unit) {
    val context = LocalContext.current
    var icon by remember(app.pkg, app.installed) {
        mutableStateOf(app.icon ?: if (app.installed) com.wuyi.jianzhi.util.AppMetaCache.getCachedIcon(app.pkg) else null)
    }
    LaunchedEffect(app.pkg, app.installed) {
        if (icon == null && app.installed) {
            icon = com.wuyi.jianzhi.util.AppMetaCache.loadIcon(context, app.pkg)
        }
    }
    val shape = RoundedCornerShape(16.dp)
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(shape)
            .background(bg, shape)
            .clickable(onClick = onToggle)
            .padding(vertical = 8.dp, horizontal = 4.dp),
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            val resolvedIcon = icon
            if (resolvedIcon != null) {
                Image(
                    bitmap = resolvedIcon,
                    contentDescription = app.label,
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)),
                )
            } else {
                // 系统 / 推送包无图标时用默认图标兜底
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        app.label.take(1).uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (selected) {
                Box(
                    Modifier.matchParentSize().clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
                )
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp).align(Alignment.TopEnd),
                ) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = "已排除",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.matchParentSize().padding(1.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            app.label,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        if (app.isBuiltin) {
            Text(
                "内置",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** 读取已安装应用（应用名、包名、图标、是否有 launcher 入口），并补齐未安装的内置默认排除项。v0.3.1 起供标签管理复用。 */
internal fun loadInstalledApps(context: Context): List<InstalledApp> {
    val pm = context.packageManager
    val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val launcherPkgs: Set<String> = runCatching {
        @Suppress("DEPRECATION")
        pm.queryIntentActivities(launcherIntent, 0).map { it.activityInfo.packageName }.toSet()
    }.getOrDefault(emptySet())
    // 去掉 GET_META_DATA，避免为 361 个应用反序列化无用 meta-data；图标改为可见项按需走 AppMetaCache 解码。
    val installedApps = runCatching {
        @Suppress("DEPRECATION")
        pm.getInstalledApplications(0)
    }.getOrDefault(emptyList())

    val out = ArrayList<InstalledApp>(installedApps.size + DefaultExclusions.PACKAGES.size)
    val seen = HashSet<String>()
    for (ai in installedApps) {
        val pkg = ai.packageName ?: continue
        if (!seen.add(pkg)) continue
        val label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(pkg).ifBlank { pkg }
        com.wuyi.jianzhi.util.AppMetaCache.putLabel(pkg, label)
        out += InstalledApp(
            pkg = pkg,
            label = label,
            icon = null,
            hasLauncher = pkg in launcherPkgs,
            isBuiltin = pkg in DefaultExclusions.PACKAGES,
            installed = true,
        )
    }
    // 内置 18 个默认排除在列表中始终可见、可取消（未安装的用默认图标兜底）。
    for (pkg in DefaultExclusions.PACKAGES) {
        if (pkg !in seen) {
            out += InstalledApp(
                pkg = pkg,
                label = pkg,
                icon = null,
                hasLauncher = false,
                isBuiltin = true,
                installed = false,
            )
        }
    }
    return out
}
