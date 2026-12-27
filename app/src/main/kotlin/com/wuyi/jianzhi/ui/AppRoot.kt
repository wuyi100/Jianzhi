package com.wuyi.jianzhi.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wuyi.jianzhi.AppViewModel

/**
 * 底部导航（方案 §6 / 手册 §4）：
 * - 简洁版：设置（左）/ 显示内容（中）/ 关于（右）
 * - 专业版：设置 / 显示内容 / 配置 / 关于
 * 专业版开关只控制「配置」入口是否出现；关闭时若正停在配置页，安全退回显示内容。
 * v0.3.0 REQ-008：原「今天」改名「显示内容」，避免首页查看历史范围时名称误导。
 */
private enum class RootTab(val label: String, val icon: ImageVector, val proOnly: Boolean = false) {
    Settings("设置", Icons.Default.Settings),
    Content("显示内容", Icons.Default.DateRange),
    Config("配置", Icons.Default.Build, proOnly = true),
    About("关于", Icons.Default.Info),
}

@Composable
fun AppRoot(vm: AppViewModel) {
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.setUiActive(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.setUiActive(false) }
    val state by vm.state.collectAsStateWithLifecycle()
    var selectedTabName by rememberSaveable { mutableStateOf(RootTab.Content.name) }
    val context = LocalContext.current

    val visibleTabs = if (state.proMode) RootTab.entries else RootTab.entries.filter { !it.proOnly }
    // 兼容异常/旧版保存值：无法识别时回到今天，不崩溃。
    val requestedTab = RootTab.entries.firstOrNull { it.name == selectedTabName } ?: RootTab.Content
    // 安全兜底：专业版关闭时配置页不可见，直接按今天渲染，避免空白或崩溃。
    val tab = if (requestedTab == RootTab.Config && !state.proMode) RootTab.Content else requestedTab

    LaunchedEffect(state.proMode) {
        if (selectedTabName == RootTab.Config.name && !state.proMode) {
            selectedTabName = RootTab.Content.name
        }
    }

    LaunchedEffect(state.message) {
        val msg = state.message
        if (msg != null) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            vm.clearMessage()
        }
    }

    if (!state.onboardingSeen) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("欢迎使用简知") },
            text = {
                Column {
                    Text("简知只在本机记录使用时长，用来帮你和系统「屏幕使用时间」做对照。")
                    Text("· 只读取系统使用事件（应用包名、亮灭屏、锁屏）")
                    Text("· 不读取页面文字和输入内容")
                    Text("· 数据仅存本机，可随时导出/清空")
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.acknowledgeOnboarding()
                    // onboarding 确认后进入设置页（按逻辑页签取，不依赖底部导航索引）。
                    selectedTabName = RootTab.Settings.name
                }) { Text("同意并继续") }
            },
        )
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                visibleTabs.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { selectedTabName = item.name },
                        icon = { Icon(item.icon, contentDescription = item.label) },
                        label = { Text(item.label) },
                    )
                }
            }
        },
    ) { padding ->
        when (tab) {
            RootTab.Settings -> SettingsScreen(state, vm, Modifier.padding(padding))
            RootTab.Content -> HomeScreen(
                state,
                vm,
                Modifier.padding(padding),
                onOpenSettings = { selectedTabName = RootTab.Settings.name },
            )
            RootTab.Config -> ConfigScreen(state, vm, Modifier.padding(padding))
            RootTab.About -> AboutScreen(state, vm, Modifier.padding(padding))
        }
    }
}
