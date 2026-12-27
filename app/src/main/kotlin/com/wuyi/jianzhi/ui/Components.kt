package com.wuyi.jianzhi.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wuyi.jianzhi.core.engine.TimeFormat
import com.wuyi.jianzhi.util.AppMetaCache
import java.time.LocalTime

@Composable
fun JianzhiCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, modifier = modifier) {
        Column(Modifier.padding(18.dp), content = content)
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
fun StatCard(
    title: String,
    value: String,
    sub: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val rootModifier = if (onClick != null) modifier.clickable(onClick = onClick) else modifier
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, modifier = rootModifier) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Text(
                value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = MaterialTheme.typography.titleMedium.fontSize * 1.15f,
                    fontWeight = FontWeight.Bold,
                ),
            )
            Spacer(Modifier.height(2.dp))
            // v0.2.2 REQ-001：卡片底部说明小字统一缩小，避免抢数值层级。
            Text(
                sub,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 应用名称兜底：走共享缓存 + IO 异步加载，避免主线程 PM IPC。 */
@Composable
fun rememberAppLabel(pkg: String): String {
    val context = LocalContext.current
    var label by remember(pkg) { mutableStateOf(AppMetaCache.getCachedLabel(pkg) ?: pkg) }
    LaunchedEffect(pkg) {
        if (AppMetaCache.getCachedLabel(pkg) == null) {
            label = AppMetaCache.loadLabel(context, pkg)
        }
    }
    return label
}

@Composable
fun rememberAppIcon(pkg: String): ImageBitmap? {
    val context = LocalContext.current
    var icon by remember(pkg) { mutableStateOf(AppMetaCache.getCachedIcon(pkg)) }
    LaunchedEffect(pkg) {
        if (icon == null) {
            icon = AppMetaCache.loadIcon(context, pkg)
        }
    }
    return icon
}

@Composable
fun AppIdentityRow(pkg: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var identity by remember(pkg) {
        mutableStateOf((AppMetaCache.getCachedLabel(pkg) ?: pkg) to AppMetaCache.getCachedIcon(pkg))
    }
    LaunchedEffect(pkg) {
        if (identity.second == null || AppMetaCache.getCachedLabel(pkg) == null) {
            identity = AppMetaCache.loadIdentity(context, pkg)
        }
    }
    val (label, icon) = identity
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.fillMaxWidth()) {
        if (icon != null) {
            Image(
                bitmap = icon,
                contentDescription = null,
                modifier = Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)),
            )
        } else {
            Box(
                Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Text(label.take(1), style = MaterialTheme.typography.titleLarge)
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
fun HourlyChart(hourly: List<Long>, modifier: Modifier = Modifier) {
    val barColor = MaterialTheme.colorScheme.primary
    val emptyColor = MaterialTheme.colorScheme.surfaceVariant
    val currentHour = LocalTime.now().hour
    Canvas(modifier = modifier.fillMaxWidth().height(130.dp)) {
        val max = (hourly.maxOrNull() ?: 0L).coerceAtLeast(1L).toFloat()
        val cell = size.width / 24f
        val barW = cell * 0.55f
        val chartH = size.height - 4.dp.toPx()
        for (i in 0 until 24) {
            val v = hourly.getOrElse(i) { 0L }
            val h = if (v <= 0L) 2.dp.toPx() else (v / max * chartH).coerceAtLeast(3.dp.toPx())
            val x = i * cell + (cell - barW) / 2f
            val color = when {
                v <= 0L -> emptyColor
                i == currentHour -> barColor
                else -> barColor.copy(alpha = 0.55f)
            }
            drawRoundRect(
                color = color,
                topLeft = Offset(x, size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}

@Composable
fun AppUsageRow(
    pkg: String,
    ms: Long,
    maxMs: Long,
    kindLabel: String? = null,
    durationText: String? = null,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var identity by remember(pkg) {
        mutableStateOf((AppMetaCache.getCachedLabel(pkg) ?: pkg) to AppMetaCache.getCachedIcon(pkg))
    }
    LaunchedEffect(pkg) {
        if (identity.second == null || AppMetaCache.getCachedLabel(pkg) == null) {
            identity = AppMetaCache.loadIdentity(context, pkg)
        }
    }
    val (label, icon) = identity
    val rowModifier = if (onClick != null) {
        modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp)
    } else {
        modifier.fillMaxWidth().padding(vertical = 6.dp)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = rowModifier,
    ) {
        if (icon != null) {
            Image(
                bitmap = icon,
                contentDescription = null,
                modifier = Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)),
            )
        } else {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Text(label.take(1), style = MaterialTheme.typography.titleMedium)
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (kindLabel != null) "$label · $kindLabel" else label,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { (ms.toFloat() / maxMs.coerceAtLeast(1L)).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(durationText ?: TimeFormat.duration(ms), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun PermissionRow(
    title: String,
    desc: String,
    granted: Boolean,
    grantedText: String = "已开启",
    actionText: String = "去开启",
    action: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        Icon(
            if (granted) Icons.Default.CheckCircle else Icons.Default.Warning,
            contentDescription = null,
            tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!granted) {
            TextButton(onClick = action) { Text(actionText) }
        } else {
            Text(grantedText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}
