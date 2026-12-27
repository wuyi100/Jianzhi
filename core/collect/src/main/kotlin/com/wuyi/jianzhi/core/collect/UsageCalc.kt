package com.wuyi.jianzhi.core.collect

import android.app.usage.UsageStatsManager
import android.content.Context

/** v0.3.0 BUG-003：系统 UsageStats 在指定区间内的前台总量 + 分应用列表（已过滤排除名单）。 */
data class SystemUsage(
    val totalForegroundMs: Long,
    val apps: Map<String, Long>,
)

/**
 * 实证对照 C：用系统 UsageStats 的 totalTimeInForeground 做独立参考，
 * v0.3.0 起同时返回分应用前台时长，供「系统修正」做总量 + 分应用覆盖。
 */
object UsageCalc {
    fun collect(context: Context, startMs: Long, endMs: Long, excluded: Set<String>): SystemUsage {
        val usm = context.applicationContext.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return SystemUsage(0L, emptyMap())
        return try {
            val stats = usm.queryAndAggregateUsageStats(startMs, endMs) ?: return SystemUsage(0L, emptyMap())
            val apps = LinkedHashMap<String, Long>()
            for ((pkg, info) in stats) {
                if (pkg in excluded) continue
                val ms = info.totalTimeInForeground.coerceAtLeast(0L)
                if (ms > 0L) apps[pkg] = ms
            }
            val sorted = apps.entries.sortedByDescending { it.value }.associate { it.key to it.value }
            SystemUsage(sorted.values.sum(), sorted)
        } catch (e: Exception) {
            SystemUsage(0L, emptyMap())
        }
    }

    fun selfCalculated(context: Context, dayStart: Long, dayEnd: Long, excluded: Set<String>): Long =
        collect(context, dayStart, dayEnd, excluded).totalForegroundMs
}
