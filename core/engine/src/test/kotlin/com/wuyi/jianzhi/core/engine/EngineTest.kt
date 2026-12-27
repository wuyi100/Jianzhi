package com.wuyi.jianzhi.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineTest {
    private val t0 = 1_700_000_000_000L

    @Test
    fun `foreground session starts on resume and closes on pause`() {
        val m = TimelineMachine()
        m.onEvent(RawEvent(t0, EventType.SCREEN_INTERACTIVE))
        m.onEvent(RawEvent(t0 + 1000, EventType.KEYGUARD_HIDDEN))
        val out = m.onEvent(RawEvent(t0 + 2000, EventType.ACTIVITY_RESUMED, "com.tencent.mm"))
        assertTrue(out.isEmpty())
        val closed = m.onEvent(RawEvent(t0 + 62_000, EventType.ACTIVITY_PAUSED, "com.tencent.mm"))
        assertEquals(1, closed.size)
        assertEquals(SessionKind.FOREGROUND, closed[0].kind)
        assertEquals(60_000L, closed[0].durationMs)
    }

    @Test
    fun `screen session spans interactive and unlocked`() {
        val m = TimelineMachine()
        m.onEvent(RawEvent(t0, EventType.SCREEN_INTERACTIVE))
        m.onEvent(RawEvent(t0 + 1000, EventType.KEYGUARD_HIDDEN))
        val closed = m.onEvent(RawEvent(t0 + 30_000, EventType.SCREEN_NON_INTERACTIVE))
        val screen = closed.first { it.kind == SessionKind.SCREEN }
        assertEquals(29_000L, screen.durationMs)
    }

    @Test
    fun `screen off closes foreground segment`() {
        val m = TimelineMachine()
        m.onEvent(RawEvent(t0, EventType.SCREEN_INTERACTIVE))
        m.onEvent(RawEvent(t0 + 1000, EventType.KEYGUARD_HIDDEN))
        m.onEvent(RawEvent(t0 + 2000, EventType.ACTIVITY_RESUMED, "com.ss.android.ugc.aweme"))
        val closed = m.onEvent(RawEvent(t0 + 10_000, EventType.SCREEN_NON_INTERACTIVE))
        val fg = closed.first { it.kind == SessionKind.FOREGROUND }
        assertEquals(8_000L, fg.durationMs)
        assertEquals("com.ss.android.ugc.aweme", fg.pkg)
    }

    @Test
    fun `duplicate resumed events do not split session`() {
        val m = TimelineMachine()
        m.onEvent(RawEvent(t0, EventType.SCREEN_INTERACTIVE))
        m.onEvent(RawEvent(t0 + 1000, EventType.KEYGUARD_HIDDEN))
        m.onEvent(RawEvent(t0 + 2000, EventType.ACTIVITY_RESUMED, "com.tencent.mm"))
        m.onEvent(RawEvent(t0 + 3000, EventType.ACTIVITY_RESUMED, "com.tencent.mm"))
        val closed = m.onEvent(RawEvent(t0 + 12_000, EventType.ACTIVITY_PAUSED, "com.tencent.mm"))
        assertEquals(1, closed.size)
        assertEquals(10_000L, closed[0].durationMs)
    }

    @Test
    fun `audio only counts when not foreground`() {
        val a = AudioMachine()
        assertTrue(a.sample(null, "com.tencent.mm", t0).isEmpty())
        a.sample("com.netease.cloudmusic", "com.tencent.mm", t0 + 1000)
        // 锁屏/无前台应用时音乐仍在后台播放，应继续累计
        assertTrue(a.sample("com.netease.cloudmusic", null, t0 + 11_000).isEmpty())
        // 同一 App 回到前台：后台音频在此结束
        val out = a.sample("com.netease.cloudmusic", "com.netease.cloudmusic", t0 + 20_000)
        assertEquals(1, out.size)
        assertEquals(SessionKind.AUDIO_BACKGROUND, out[0].kind)
        assertEquals(19_000L, out[0].durationMs)
        // 回到前台后不再计后台音频
        assertTrue(a.sample("com.netease.cloudmusic", "com.netease.cloudmusic", t0 + 30_000).isEmpty())
    }

    @Test
    fun `aggregation excludes system packages and buckets by hour`() {
        val dayStart = t0
        val dayEnd = t0 + 86_400_000L
        val sessions = listOf(
            Session(SessionKind.SCREEN, null, dayStart, dayStart + 3_600_000L),
            Session(SessionKind.FOREGROUND, "com.tencent.mm", dayStart + 10_000, dayStart + 610_000),
            Session(SessionKind.FOREGROUND, "com.android.systemui", dayStart, dayStart + 500_000),
            Session(SessionKind.AUDIO_BACKGROUND, "com.netease.cloudmusic", dayStart + 3_610_000, dayStart + 3_670_000),
        )
        val s = Aggregation.summarize(sessions, dayStart, dayEnd, DefaultExclusions.PACKAGES)
        assertEquals(3_600_000L, s.screenMs)
        assertEquals(600_000L, s.foregroundMs)
        assertEquals(60_000L, s.backgroundAudioMs)
        assertEquals(660_000L, s.totalMs)
        assertEquals(500_000L, s.excludedForegroundMs)
        assertEquals(600_000L, s.hourlyMs[0])
        assertEquals(60_000L, s.hourlyMs[1])
        assertEquals("com.tencent.mm", s.apps.first().pkg)
        assertEquals("com.netease.cloudmusic", s.audioApps.first().pkg)

        // v0.2.2：统一应用排行 = 前台 + 后台音频总时长；并保留单应用 24 小时总时长。
        assertEquals(2, s.appSummaries.size)
        assertEquals("com.tencent.mm", s.appSummaries.first().pkg)
        assertEquals(600_000L, s.appSummaries.first().foregroundMs)
        assertEquals(0L, s.appSummaries.first().backgroundAudioMs)
        assertEquals(600_000L, s.appSummaries.first().totalMs)
        val music = s.appSummaries.first { it.pkg == "com.netease.cloudmusic" }
        assertEquals(0L, music.foregroundMs)
        assertEquals(60_000L, music.backgroundAudioMs)
        assertEquals(60_000L, music.totalMs)
        assertEquals(60_000L, s.appHourlyMs["com.netease.cloudmusic"]?.get(1))
        assertEquals(600_000L, s.appHourlyMs["com.tencent.mm"]?.get(0))
    }

    @Test
    fun `comparison reports diff and reasons`() {
        val s = Aggregation.summarize(
            listOf(Session(SessionKind.FOREGROUND, "com.tencent.mm", t0, t0 + 600_000)),
            t0, t0 + 86_400_000L, DefaultExclusions.PACKAGES,
        )
        val r = Comparison.compare(300_000, s)
        assertEquals(300_000L, r.diffMs)
        assertTrue(r.lines.any { it.contains("多 5分") })
    }

    @Test
    fun `state encode decode roundtrip`() {
        val st = TimelineState(interactive = true, locked = false, screenSince = 100, fgPkg = "com.a", fgSince = 200)
        assertEquals(st, TimelineState.decode(st.encode()))
        val a = AudioState("com.b", 300)
        assertEquals(a, AudioState.decode(a.encode()))
    }

    private val retentionZone: java.time.ZoneId = java.time.ZoneId.of("Asia/Shanghai")
    private fun localMs(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0): Long =
        java.time.ZonedDateTime.of(y, mo, d, h, mi, 0, 0, retentionZone).toInstant().toEpochMilli()

    @Test
    fun `retention splits a session crossing the cutoff`() {
        val start = localMs(2026, 1, 1, 0, 10)
        val end = localMs(2026, 1, 1, 2, 0)
        val cutoff = localMs(2026, 1, 1, 1, 30)
        val split = Retention.split(
            listOf(Session(SessionKind.FOREGROUND, "com.a", start, end)), cutoff, retentionZone,
        )
        // 00:10–01:00 = 50m，01:00–01:30 = 30m；剩余 01:30–02:00 留在明细
        assertEquals(2, split.aggregated.size)
        assertEquals(localMs(2026, 1, 1, 0), split.aggregated[0].hourStart)
        assertEquals(3_000_000L, split.aggregated[0].ms)
        assertEquals(localMs(2026, 1, 1, 1), split.aggregated[1].hourStart)
        assertEquals(1_800_000L, split.aggregated[1].ms)
        assertEquals(1, split.kept.size)
        assertEquals(cutoff, split.kept[0].start)
        assertEquals(end, split.kept[0].end)
        assertEquals(cutoff - start, split.aggregated.sumOf { it.ms })
    }

    @Test
    fun `retention aggregates old sessions by hour and keeps recent ones`() {
        val cutoff = localMs(2026, 1, 2, 0, 15)
        val old1 = Session(SessionKind.FOREGROUND, "com.b", localMs(2026, 1, 1, 23, 40), localMs(2026, 1, 2, 0, 20))
        val old2 = Session(SessionKind.AUDIO_BACKGROUND, "com.c", localMs(2026, 1, 1, 23, 50), localMs(2026, 1, 2, 0, 10))
        val recent = Session(SessionKind.FOREGROUND, "com.d", localMs(2026, 1, 2, 0, 16), localMs(2026, 1, 2, 0, 30))
        val split = Retention.split(listOf(old1, old2, recent), cutoff, retentionZone)
        // old1 跨越 cutoff（00:20 > 00:15），保留明细只留 00:15–00:20 这段尾巴
        assertEquals(
            listOf(
                Session(SessionKind.FOREGROUND, "com.b", cutoff, old1.end),
                recent,
            ),
            split.kept,
        )
        // old1：23:40–00:00=20m（往小时 23），00:00–00:15=15m（往小时 0）
        // old2：23:50–00:00=10m，00:00–00:10=10m；完全早于 cutoff，不进 kept
        val map = split.aggregated.associateBy { it.hourStart to it.kind }
        assertEquals(1_200_000L, map[localMs(2026, 1, 1, 23) to SessionKind.FOREGROUND]?.ms)
        assertEquals(900_000L, map[localMs(2026, 1, 2, 0) to SessionKind.FOREGROUND]?.ms)
        assertEquals(600_000L, map[localMs(2026, 1, 1, 23) to SessionKind.AUDIO_BACKGROUND]?.ms)
        assertEquals(600_000L, map[localMs(2026, 1, 2, 0) to SessionKind.AUDIO_BACKGROUND]?.ms)
        // 不丢不多：聚合总量 + 保留明细 = 旧区间截止前总量 + 保留区间
        val total = (old1.end - old1.start) + (old2.end - old2.start) + (recent.end - recent.start)
        assertEquals(total, split.aggregated.sumOf { it.ms } + split.kept.sumOf { it.end - it.start })
    }

    @Test
    fun `retention clamps legacy values to the 30 day hard cap`() {
        val now = localMs(2026, 3, 1, 12)
        val dayMs = 86_400_000L
        assertEquals(30, Retention.MAX_DAYS)
        // 旧版本可能存过 90 / 365 / 0（永久），非法负值也一样：明细一律只保留 30 天
        for (days in listOf(90, 365, 0, -1, 31, 30)) {
            assertEquals("clampDays($days)", 30, Retention.clampDays(days))
            assertEquals("cutoff($days)", now - 30 * dayMs, Retention.cutoff(now, days))
        }
        // 短于硬上限的合法值保持原样，不被放大
        assertEquals(7, Retention.clampDays(7))
        assertEquals(now - 7 * dayMs, Retention.cutoff(now, 7))
    }

    @Test
    fun `retention at the 30 day cutoff aggregates only the old part without double counting`() {
        val now = localMs(2026, 3, 1, 12)
        // 即使调用方传入旧版本的 90 天，截止线也必须是 30 天
        val cutoff = Retention.cutoff(now, 90)
        assertEquals(now - 30 * 86_400_000L, cutoff)

        // 跨越 30 天截止线的区间：旧部分 45 分钟应聚合，后 20 分钟留在明细
        val crossing = Session(
            SessionKind.FOREGROUND, "com.a",
            cutoff - 45 * 60_000L, cutoff + 20 * 60_000L,
        )
        // 完全超期的旧区间（1 小时）
        val old = Session(
            SessionKind.AUDIO_BACKGROUND, "com.b",
            cutoff - 3 * 3_600_000L, cutoff - 2 * 3_600_000L,
        )
        // 完全在保留期内的区间
        val recent = Session(
            SessionKind.FOREGROUND, "com.c",
            cutoff + 40 * 60_000L, cutoff + 60 * 60_000L,
        )
        val split = Retention.split(listOf(crossing, old, recent), cutoff, retentionZone)

        // 只聚合截止线之前的旧部分：45m + 60m
        assertEquals(45 * 60_000L + 3_600_000L, split.aggregated.sumOf { it.ms })
        // 聚合桶全部早于 cutoff，不会与保留明细重叠
        assertTrue(split.aggregated.all { it.hourStart < cutoff })
        // 跨越区间只保留 cutoff 之后的尾巴，且 start 被截到 cutoff
        assertEquals(
            listOf(
                Session(SessionKind.FOREGROUND, "com.a", cutoff, crossing.end),
                recent,
            ),
            split.kept,
        )
        // 总量守恒：聚合 + 保留 = 原区间总量（不丢不多）
        val original = (crossing.end - crossing.start) + (old.end - old.start) + (recent.end - recent.start)
        assertEquals(original, split.aggregated.sumOf { it.ms } + split.kept.sumOf { it.end - it.start })

        // 对已截断的保留明细再次执行同一截止线的切分：不产生新的聚合（不重复计）
        val again = Retention.split(split.kept, cutoff, retentionZone)
        assertTrue(again.aggregated.isEmpty())
        assertEquals(split.kept, again.kept)
    }

    @Test
    fun `screen on while locked does not resume foreground timer`() {
        val m = TimelineMachine()
        m.onEvent(RawEvent(t0, EventType.SCREEN_INTERACTIVE))
        m.onEvent(RawEvent(t0 + 1000, EventType.KEYGUARD_HIDDEN))
        m.onEvent(RawEvent(t0 + 2000, EventType.ACTIVITY_RESUMED, "com.tencent.mm"))
        // 锁屏应闭合前台与屏幕在线段
        val lockClosed = m.onEvent(RawEvent(t0 + 12_000, EventType.KEYGUARD_SHOWN))
        assertEquals(2, lockClosed.size)
        // 灭屏后再亮屏（但仍锁屏）：不应提前恢复 fgSince 或 screenSince
        m.onEvent(RawEvent(t0 + 13_000, EventType.SCREEN_NON_INTERACTIVE))
        m.onEvent(RawEvent(t0 + 20_000, EventType.SCREEN_INTERACTIVE))
        assertTrue(m.openSessions(t0 + 50_000).isEmpty())
        // 真正解锁后才恢复计时
        m.onEvent(RawEvent(t0 + 50_000, EventType.KEYGUARD_HIDDEN))
        val open = m.openSessions(t0 + 60_000)
        assertEquals(2, open.size)
        assertEquals(10_000L, open.first { it.kind == SessionKind.FOREGROUND }.durationMs)
    }

    @Test
    fun `keyguard hidden while screen non-interactive does not resume foreground timer`() {
        val m = TimelineMachine()
        m.onEvent(RawEvent(t0, EventType.SCREEN_INTERACTIVE))
        m.onEvent(RawEvent(t0 + 1000, EventType.KEYGUARD_HIDDEN))
        m.onEvent(RawEvent(t0 + 2000, EventType.ACTIVITY_RESUMED, "com.tencent.mm"))
        m.onEvent(RawEvent(t0 + 5000, EventType.SCREEN_NON_INTERACTIVE))
        m.onEvent(RawEvent(t0 + 10_000, EventType.KEYGUARD_HIDDEN))
        assertTrue(m.openSessions(t0 + 20_000).isEmpty())
    }

    @Test
    fun `device shutdown closes open sessions and startup stays locked`() {
        val m = TimelineMachine()
        m.onEvent(RawEvent(t0, EventType.SCREEN_INTERACTIVE))
        m.onEvent(RawEvent(t0 + 1000, EventType.KEYGUARD_HIDDEN))
        m.onEvent(RawEvent(t0 + 2000, EventType.ACTIVITY_RESUMED, "com.tencent.mm"))
        val closed = m.onEvent(RawEvent(t0 + 12_000, EventType.DEVICE_SHUTDOWN))
        assertEquals(2, closed.size)
        assertEquals(10_000L, closed.first { it.kind == SessionKind.FOREGROUND }.durationMs)
        assertTrue(m.openSessions(t0 + 20_000).isEmpty())
        // 开机后仍保持锁屏未交互状态
        m.onEvent(RawEvent(t0 + 60_000, EventType.DEVICE_STARTUP))
        assertTrue(m.openSessions(t0 + 90_000).isEmpty())
        assertTrue(m.state.locked)
        assertFalse(m.state.interactive)
    }

    @Test
    fun `same timestamp events sort deterministically with closures before resumes`() {
        val events = listOf(
            RawEvent(t0, EventType.ACTIVITY_RESUMED, "com.b"),
            RawEvent(t0, EventType.KEYGUARD_HIDDEN),
            RawEvent(t0, EventType.SCREEN_INTERACTIVE),
            RawEvent(t0, EventType.ACTIVITY_PAUSED, "com.a"),
            RawEvent(t0, EventType.SCREEN_NON_INTERACTIVE),
        ).sortedWith(compareBy({ it.ts }, { TimelineMachine.eventPriority(it.type) }))
        assertEquals(EventType.ACTIVITY_PAUSED, events.first().type)
        assertEquals(EventType.ACTIVITY_RESUMED, events.last().type)
    }

    @Test
    fun `syncSystemState recovers unlocked foreground when keyguard hidden event is absent`() {
        val m = TimelineMachine()
        m.onEvent(RawEvent(t0, EventType.ACTIVITY_RESUMED, "com.wuyi.jianzhi"))
        // 无前置 KEYGUARD_HIDDEN 时默认 locked=true，不误计
        assertTrue(m.openSessions(t0 + 5_000).isEmpty())
        // 用真实系统状态校准为亮屏解锁
        val closed1 = m.syncSystemState(interactive = true, locked = false, ts = t0 + 5_000)
        assertTrue(closed1.isEmpty())
        assertEquals(2, m.openSessions(t0 + 15_000).size)
        // 若系统报告仍锁屏（即使亮屏），应闭合进行中时段并停止计时
        val closed2 = m.syncSystemState(interactive = true, locked = true, ts = t0 + 15_000)
        assertEquals(2, closed2.size)
        assertEquals(10_000L, closed2.first { it.kind == SessionKind.FOREGROUND }.durationMs)
        assertTrue(m.openSessions(t0 + 25_000).isEmpty())
    }

    @Test
    fun `cleanup only deletes detail tables and keeps session_agg and system_numbers`() {
        // core:data 是 Android 库，cleanup 依赖 SQLite，无法在纯 JVM 的 engine 模块直接执行；
        // 这里对仓储源码做回归守卫：cleanup 只删除 raw_events / sessions 明细，
        // 绝不删除长期保留的 session_agg 与 system_numbers（clearAll 属于显式清空，不在此列）。
        val repoFile = listOf(
            java.io.File("../data/src/main/kotlin/com/wuyi/jianzhi/core/data/JianzhiRepository.kt"),
            java.io.File("core/data/src/main/kotlin/com/wuyi/jianzhi/core/data/JianzhiRepository.kt"),
        ).firstOrNull { it.isFile }
        assertTrue("找不到 JianzhiRepository.kt", repoFile != null)
        val source = repoFile!!.readText()
        val start = source.indexOf("fun cleanup(")
        val end = source.indexOf("fun clearAll(")
        assertTrue("找不到 cleanup 实现", start >= 0 && end > start)
        val cleanupBody = source.substring(start, end)
        // 明细表被清理
        assertTrue(cleanupBody.contains("db.delete(\"raw_events\""))
        assertTrue(cleanupBody.contains("db.delete(\"sessions\""))
        // 聚合摘要与系统数字不被删除
        assertFalse(cleanupBody.contains("db.delete(\"session_agg\""))
        assertFalse(cleanupBody.contains("db.delete(\"system_numbers\""))
        // 清理必须经过 30 天硬上限的 cutoff，而不是直接使用调用方传入的天数
        assertTrue(cleanupBody.contains("Retention.cutoff(now, retentionDays)"))
    }
}
