package com.wuyi.jianzhi.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wuyi.jianzhi.AppViewModel

@Composable
fun AppRoot(vm: AppViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current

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
                    tab = 1
                }) { Text("同意并继续") }
            },
        )
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Icon(Icons.Default.DateRange, contentDescription = "今天") },
                    label = { Text("今天") },
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = "设置") },
                    label = { Text("设置") },
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    icon = { Icon(Icons.Default.Info, contentDescription = "关于") },
                    label = { Text("关于") },
                )
            }
        },
    ) { padding ->
        when (tab) {
            0 -> HomeScreen(state, vm, Modifier.padding(padding), onOpenSettings = { tab = 1 })
            1 -> SettingsScreen(state, vm, Modifier.padding(padding))
            else -> AboutScreen(state, vm, Modifier.padding(padding))
        }
    }
}
