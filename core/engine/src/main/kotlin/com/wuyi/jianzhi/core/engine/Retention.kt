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
