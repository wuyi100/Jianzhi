package com.wuyi.jianzhi.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.3.0：多日范围合并与系统修正记录单测。 */
class RangeCorrectionTest {
    private val t0 = 1_700_000_000_000L
    private val hour = 3_600_000L

    private fun summary(
        dayStart: Long,
        screen: Long,
        fg: Long,
        audio: Long,
        apps: List<AppSummary>,
        hourly: List<Long> = List(24) { 0L },
    ) = DaySummary(
        dayStart = dayStart,
        dayEnd = dayStart + 24 * hour,
        screenMs = screen,
        foregroundMs = fg,
        backgroundAudioMs = audio,
        totalMs = fg + audio,
        hourlyMs = hourly,
        hourlyScreenMs = List(24) { 0L },
        apps = apps.map { AppDuration(it.pkg, it.foregroundMs) },
        audioApps = apps.map { AppDuration(it.pkg, it.backgroundAudioMs) },
        appSummaries = apps,
        appHourlyMs = apps.associate { it.pkg to List(24) { 0L } },
        excludedForegroundMs = 0L,
    )

    @Test
    fun `merge sums metrics and groups hourly buckets across days`() {
        val h1 = List(24) { i -> if (i == 10) hour else 0L }
        val h2 = List(24) { i -> if (i == 10) 2 * hour else if (i == 23) hour else 0L }
        val a = summary(t0, 10 * hour, 5 * hour, hour, listOf(AppSummary("a", 5 * hour, hour)), h1)
        val b = summary(t0 + 24 * hour, 8 * hour, 3 * hour, 2 * hour, listOf(AppSummary("a", 2 * hour, hour), AppSummary("b", hour, hour)), h2)
        val merged = Aggregation.merge(listOf(a, b))!!
        assertEquals(18 * hour, merged.screenMs)
        assertEquals(8 * hour, merged.foregroundMs)
        assertEquals(3 * hour, merged.backgroundAudioMs)
        assertEquals(11 * hour, merged.totalMs)
        assertEquals(3 * hour, merged.hourlyMs[10])
        assertEquals(hour, merged.hourlyMs[23])
        assertEquals(t0, merged.dayStart)
        assertEquals(t0 + 48 * hour, merged.dayEnd)
        val appA = merged.appSummaries.first { it.pkg == "a" }
        assertEquals(7 * hour, appA.foregroundMs)
        assertEquals(2 * hour, appA.backgroundAudioMs)
        assertEquals("a", merged.appSummaries.first().pkg)
    }

    @Test
    fun `merge returns null for empty input`() {
        assertNull(Aggregation.merge(emptyList()))
    }

    @Test
    fun `applyCorrections overrides total and per-app foreground without touching audio`() {
        val base = summary(
            t0, 10 * hour, 5 * hour, 2 * hour,
            listOf(AppSummary("x", 3 * hour, hour), AppSummary("y", 2 * hour, 0L)),
        )
        val records = mapOf(
            "" to CorrectionRecord("", 6 * hour, 5 * hour, 123L),
            "x" to CorrectionRecord("x", 4 * hour, 3 * hour, 123L),
            "y" to CorrectionRecord("y", 0L, 2 * hour, 123L),
            "z" to CorrectionRecord("z", hour, 0L, 123L),
        )
        val fixed = Aggregation.applyCorrections(base, records)
        assertEquals(6 * hour, fixed.foregroundMs)
        assertEquals(8 * hour, fixed.totalMs)
        assertEquals(2 * hour, fixed.backgroundAudioMs)
        val byPkg = fixed.appSummaries.associateBy { it.pkg }
        assertEquals(4 * hour, byPkg["x"]!!.foregroundMs)
        assertEquals(hour, byPkg["x"]!!.backgroundAudioMs)
        // 修正为 0 且没有后台音频的应用不进入排行
        assertTrue("y" !in byPkg)
        assertEquals(hour, byPkg["z"]!!.foregroundMs)
        assertEquals(listOf("x", "z"), fixed.appSummaries.map { it.pkg })
    }

    @Test
    fun `applyCorrections without total record recomputes foreground from app deltas`() {
        val base = summary(
            t0, 10 * hour, 5 * hour, hour,
            listOf(AppSummary("x", 3 * hour, hour), AppSummary("y", 2 * hour, 0L)),
        )
        val records = mapOf("x" to CorrectionRecord("x", 4 * hour, 3 * hour, 1L))
        val fixed = Aggregation.applyCorrections(base, records)
        assertEquals(6 * hour, fixed.foregroundMs)
        assertEquals(7 * hour, fixed.totalMs)
    }

    @Test
    fun `summarize wraps hourly buckets across multiple days`() {
        val session = Session(SessionKind.FOREGROUND, "p", t0 + 23 * hour, t0 + 25 * hour)
        val s = Aggregation.summarize(listOf(session), t0, t0 + 48 * hour, emptySet())
        assertEquals(2 * hour, s.foregroundMs)
        assertEquals(hour, s.hourlyMs[23])
        assertEquals(hour, s.hourlyMs[0])
    }
}