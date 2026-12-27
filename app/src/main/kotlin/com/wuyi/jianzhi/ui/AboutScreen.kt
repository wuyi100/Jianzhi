package com.wuyi.jianzhi.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wuyi.jianzhi.AppViewModel
import com.wuyi.jianzhi.UiState

@Composable
fun AboutScreen(state: UiState, vm: AppViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var showSponsor by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("关于", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        JianzhiCard {
            Text("简知", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "v0.3.1 · 本地使用时长记录",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "把「屏幕在线」「应用使用」「后台音频」拆开记，并拿系统显示的数字做实证对照。所有数据只保存在本机 SQLite，不联网上传。",
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        JianzhiCard {
            SectionTitle("隐私承诺")
            Spacer(Modifier.height(4.dp))
            listOf(
                "不采集页面文字、输入内容、剪贴板",
                "不接入广告/统计 SDK，不上传使用数据",
                "后台音频需授权「通知使用权」，但只读取正在播放的媒体会话",
                "可导出 CSV/JSON、可暂停、可一键清空",
            ).forEach { line ->
                Text("· $line", style = MaterialTheme.typography.bodySmall)
            }
        }

        JianzhiCard {
            SectionTitle("许可证")
            Spacer(Modifier.height(4.dp))
            Text(
                "非商业源码许可 v1.0：允许修改，须注明修改处；禁止未获授权的商业使用。详见仓库 LICENSE。",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        JianzhiCard {
            SectionTitle("链接")
            Spacer(Modifier.height(4.dp))
            Text("GitHub：github.com/wuyi100/Jianzhi", style = MaterialTheme.typography.bodySmall)
            Row {
                TextButton(onClick = { openUrl(context, "https://github.com/wuyi100/Jianzhi") }) { Text("打开仓库") }
                TextButton(onClick = { openUrl(context, "https://github.com/wuyi100/Jianzhi/issues") }) { Text("反馈") }
            }
            TextButton(onClick = { vm.checkUpdate() }) { Text("检查更新") }
            state.updateMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }

        // v0.3.1：赞助占位卡改为可点击入口，点击弹出微信收款码窗口。
        JianzhiCard(modifier = Modifier.clickable { showSponsor = true }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    SectionTitle("赞助")
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "如果简知对你有帮助，欢迎通过微信支持创作者（工作号，消息不一定会查看）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            }
        }

        Spacer(Modifier.height(8.dp))
    }

    if (showSponsor) {
        SponsorDialog(onDismiss = { showSponsor = false })
    }
}

@Composable
private fun SponsorDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    // 收款码图片资源名为 sponsor_wechat_qr（当前为 drawable/sponsor_wechat_qr.webp）；修改资源后自动显示。
    val qrResId = remember(context) {
        context.resources.getIdentifier("sponsor_wechat_qr", "drawable", context.packageName)
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 32.dp),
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
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(20.dp),
                ) {
                    Text(
                        "微信赞助",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "使用微信扫一扫",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(14.dp))
                    if (qrResId != 0) {
                        Image(
                            painter = painterResource(qrResId),
                            contentDescription = "微信收款码",
                            modifier = Modifier
                                .size(260.dp)
                                .clip(RoundedCornerShape(16.dp)),
                        )
                    } else {
                        Box(
                            Modifier
                                .size(260.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "微信收款码待补充",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "支持创作者",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "工作号（非日常号），消息不一定会查看",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("关闭") }
                }
            }
        }
    }
}

private fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (e: Exception) {
        // 没有浏览器时忽略
    }
}