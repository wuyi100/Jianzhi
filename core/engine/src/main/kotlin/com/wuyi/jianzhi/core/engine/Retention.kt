package com.wuyi.jianzhi.core.engine

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** 超期区间按「本地小时 + 类型 + 包名」聚合后的结果。 */
data class HourlyAgg(
    val hourStart: Long,
    val kind: SessionKind,
    val pkg: String?,
    val ms: Long,
)

data class RetentionSplit(
    /** 需要写入 session_agg 的旧数据聚合（已按小时切分）。 */
    val aggregated: List<HourlyAgg>,
    /** 仍保留在 sessions 明细表中的区间（跨越截止时间的区间已把 start 截到截止时间）。 */
    val kept: List<Session>,
)

/**
 * 保留期切分（纯函数，可单测）：把早于 cutoff 的区间明细聚合成按小时汇总，
 * 跨越 cutoff 的区间只聚合旧部分并把保留区间截到 cutoff，保证旧数据不重复计算。
 */
object Retention {
    /** 方案 §4：明细数据（raw_events / sessions）保留天数硬上限，锁死 30 天。 */
    const val MAX_DAYS = 30

    private const val DAY_MS = 86_400_000L

    /**
     * 把调用方传入的保留天数夹取到 30 天硬上限：
     * 旧版的「永久」(<=0) 与超过 30 天（90/365 等）一律按 30 天执行，1..30 天原样保留。
     */
    fun clampDays(days: Int): Int = if (days in 1..MAX_DAYS) days else MAX_DAYS

    /** 保留截止时间戳：早于该时间的明细应被清理。任何传入值都不会让明细保留超过 30 天。 */
    fun cutoff(now: Long, days: Int): Long = now - clampDays(days) * DAY_MS

    fun split(sessions: List<Session>, cutoff: Long, zone: ZoneId = ZoneId.systemDefault()): RetentionSplit {
        val agg = LinkedHashMap<Triple<Long, SessionKind, String?>, Long>()
        val kept = ArrayList<Session>()
        for (s in sessions) {
            if (s.end <= s.start) continue
            when {
                s.end <= cutoff -> addBuckets(agg, s, s.start, s.end, zone)
                s.start >= cutoff -> kept += s
                else -> {
                    addBuckets(agg, s, s.start, cutoff, zone)
                    kept += s.copy(start = cutoff)
                }
            }
        }
        return RetentionSplit(
            aggregated = agg.map { (k, v) -> HourlyAgg(k.first, k.second, k.third, v) },
            kept = kept,
        )
    }

    private fun addBuckets(
        agg: MutableMap<Triple<Long, SessionKind, String?>, Long>,
        s: Session,
        from: Long,
        to: Long,
        zone: ZoneId,
    ) {
        var t = from
        while (t < to) {
            val hourStart = Instant.ofEpochMilli(t).atZone(zone)
                .truncatedTo(ChronoUnit.HOURS).toInstant().toEpochMilli()
            val e = minOf(to, hourStart + 3_600_000L)
            if (e <= t) break
            val key = Triple(hourStart, s.kind, s.pkg)
            agg[key] = (agg[key] ?: 0L) + (e - t)
            t = e
        }
    }
}
