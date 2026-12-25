package com.wuyi.jianzhi.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

data class DonutSlice(val label: String, val value: Long, val color: Color)

/** 环形图（纯 Compose Canvas）：中心显示总量/百分比文字；图例由调用方排列。 */
@Composable
fun DonutChart(
    slices: List<DonutSlice>,
    centerTitle: String,
    centerSubtitle: String = "",
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 154.dp,
    strokeWidth: androidx.compose.ui.unit.Dp = 18.dp,
) {
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(12.dp)) {
            val stroke = strokeWidth.toPx()
            val diameter = this.size.minDimension - stroke
            val topLeft = Offset((this.size.width - diameter) / 2f, (this.size.height - diameter) / 2f)
            val arcSize = Size(diameter, diameter)

            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )

            val total = slices.sumOf { it.value }
            if (total > 0L) {
                var start = -90f
                for (slice in slices) {
                    if (slice.value <= 0L) continue
                    val sweep = slice.value.toFloat() / total.toFloat() * 360f
                    val gap = minOf(2.5f, sweep * 0.12f)
                    drawArc(
                        color = slice.color,
                        startAngle = start + gap / 2f,
                        sweepAngle = (sweep - gap).coerceAtLeast(0f),
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Butt),
                    )
                    start += sweep
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                centerTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            if (centerSubtitle.isNotBlank()) {
                Text(
                    centerSubtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * 24 小时折线图：
 * - cumulative=false：每小时总时长曲线（时间线 Tab）
 * - cumulative=true：当天累计使用趋势（折线图 Tab）
 */
@Composable
fun UsageLineChart(
    values: List<Long>,
    cumulative: Boolean,
    modifier: Modifier = Modifier,
) {
    val hourly = List(24) { i -> values.getOrElse(i) { 0L }.coerceAtLeast(0L) }
    val points = if (cumulative) {
        var sum = 0L
        hourly.map { sum += it; sum }
    } else {
        hourly
    }
    val lineColor = MaterialTheme.colorScheme.primary
    val fillColor = lineColor.copy(alpha = 0.12f)
    val gridColor = MaterialTheme.colorScheme.outlineVariant

    Canvas(modifier = modifier.fillMaxWidth().height(160.dp)) {
        val maxValue = (points.maxOrNull() ?: 0L).coerceAtLeast(1L).toFloat()
        val leftPad = 6.dp.toPx()
        val rightPad = 6.dp.toPx()
        val topPad = 8.dp.toPx()
        val bottomPad = 8.dp.toPx()
        val chartW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        // 三条横向参考线
        for (i in 0..2) {
            val y = topPad + chartH * i / 2f
            drawLine(gridColor.copy(alpha = 0.45f), Offset(leftPad, y), Offset(size.width - rightPad, y), strokeWidth = 1.dp.toPx())
        }

        val stepX = chartW / 23f
        val coords = points.mapIndexed { hour, v ->
            Offset(
                x = leftPad + stepX * hour,
                y = topPad + chartH - (v.toFloat() / maxValue) * chartH,
            )
        }

        if (coords.isNotEmpty()) {
            val linePath = Path().apply {
                moveTo(coords.first().x, coords.first().y)
                for (i in 1 until coords.size) lineTo(coords[i].x, coords[i].y)
            }
            val areaPath = Path().apply {
                addPath(linePath)
                lineTo(coords.last().x, topPad + chartH)
                lineTo(coords.first().x, topPad + chartH)
                close()
            }
            drawPath(areaPath, color = fillColor)
            drawPath(
                linePath,
                color = lineColor,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            coords.forEachIndexed { i, p ->
                if (i % 3 == 0 || i == coords.lastIndex) {
                    drawCircle(color = lineColor, radius = 2.5.dp.toPx(), center = p)
                }
            }
        }
    }
}