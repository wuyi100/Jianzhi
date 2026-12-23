package com.wuyi.jianzhi.core.collect

import android.app.usage.UsageStatsManager
import android.content.Context

/**
 * 实证对照 C：用系统 UsageStats 的 totalTimeInForeground 做独立自算参考。
 */
object UsageCalc {
    fun selfCalculated(context: Context, dayStart: Long, dayEnd: Long, excluded: Set<String>): Long {
        val usm = context.applicationContext.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return 0L
        return try {
            val stats = usm.queryAndAggregateUsageStats(dayStart, dayEnd) ?: return 0L
            stats.entries
                .filter { it.key !in excluded }
                .sumOf { it.value.totalTimeInForeground.coerceAtLeast(0L) }
        } catch (e: Exception) {
            0L
        }
    }
}
