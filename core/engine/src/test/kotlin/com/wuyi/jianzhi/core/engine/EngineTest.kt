package com.wuyi.jianzhi.core.engine

import org.junit.Assert.assertEquals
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
}
