package com.wuyi.jianzhi.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.3.1：标签解析、标签聚合与 AI CSV 输出单测。 */
class TagAggregationTest {
    private val t0 = 1_700_000_000_000L

    private fun summary(
        apps: List<AppSummary>,
        totalOverride: Long? = null,
    ): DaySummary {
        val fg = apps.sumOf { it.foregroundMs }
        val audio = apps.sumOf { it.backgroundAudioMs }
        return DaySummary(
            dayStart = t0,
            dayEnd = t0 + 86_400_000L,
            screenMs = fg,
            foregroundMs = fg,
            backgroundAudioMs = audio,
            totalMs = totalOverride ?: (fg + audio),
            hourlyMs = List(24) { 0L },
            hourlyScreenMs = List(24) { 0L },
            apps = emptyList(),
            audioApps = emptyList(),
            appSummaries = apps,
            appHourlyMs = apps.associate { it.pkg to List(24) { 0L } },
            excludedForegroundMs = 0L,
        )
    }

    @Test
    fun `builtin tags contain eight ordered entries with uncategorized last`() {
        assertEquals(8, BuiltinTags.ALL.size)
        assertEquals(BuiltinTags.UNCATEGORIZED, BuiltinTags.ALL.last().id)
        assertTrue(BuiltinTags.ALL.all { it.builtin })
        assertEquals(listOf("学习", "工作", "社交", "娱乐", "生活", "工具", "金融", "未分类"), BuiltinTags.ALL.map { it.name })
    }

    @Test
    fun `resolver prefers user assignment then builtin default then uncategorized`() {
        val user = mapOf("com.tencent.mm" to listOf(TagShare(BuiltinTags.WORK, 1f)))
        assertEquals(BuiltinTags.WORK, TagResolver.primaryTagId("com.tencent.mm", user))
        assertEquals(BuiltinTags.SOCIAL, TagResolver.primaryTagId("com.tencent.mm", emptyMap()))
        assertEquals(BuiltinTags.UNCATEGORIZED, TagResolver.primaryTagId("com.unknown.app", emptyMap()))
    }

    @Test
    fun `aggregate sums foreground and background audio into app tag`() {
        val apps = listOf(
            AppSummary("com.tencent.mm", 3_600_000L, 600_000L),
            AppSummary("tv.danmaku.bili", 1_800_000L, 1_200_000L),
            AppSummary("com.unknown.app", 600_000L, 0L),
        )
        val stats = TagAggregation.aggregate(summary(apps), BuiltinTags.ALL, emptyMap())
        assertEquals(4_200_000L, stats.first { it.tagId == BuiltinTags.SOCIAL }.totalMs)
        assertEquals(3_000_000L, stats.first { it.tagId == BuiltinTags.ENTERTAINMENT }.totalMs)
        assertEquals(600_000L, stats.first { it.tagId == BuiltinTags.UNCATEGORIZED }.totalMs)
        assertEquals(7_800_000L, stats.sumOf { it.totalMs })
        assertEquals(1f, stats.sumOf { it.share.toDouble() }.toFloat(), 0.0001f)
        // 前台/后台音频都应保留
        val social = stats.first { it.tagId == BuiltinTags.SOCIAL }
        assertEquals(3_600_000L, social.foregroundMs)
        assertEquals(600_000L, social.backgroundAudioMs)
    }

    @Test
    fun `aggregate splits multi-tag weights and preserves total exactly`() {
        val apps = listOf(AppSummary("com.tencent.mm", 100L, 7L))
        val links = mapOf(
            "com.tencent.mm" to listOf(
                TagShare(BuiltinTags.LEARNING, 0.4f),
                TagShare(BuiltinTags.SOCIAL, 0.6f),
            )
        )
        val stats = TagAggregation.aggregate(summary(apps), BuiltinTags.ALL, links)
        val learn = stats.first { it.tagId == BuiltinTags.LEARNING }
        val social = stats.first { it.tagId == BuiltinTags.SOCIAL }
        assertEquals(107L, learn.totalMs + social.totalMs)
        assertEquals(40L, learn.foregroundMs)
        assertEquals(60L, social.foregroundMs)
        assertTrue(learn.totalMs > 0L && social.totalMs > 0L)
    }

    @Test
    fun `aggregate maps deleted or unknown tag id to uncategorized`() {
        val apps = listOf(AppSummary("pkg.x", 1_000L, 0L))
        val links = mapOf("pkg.x" to listOf(TagShare("deleted_custom", 1f)))
        val stats = TagAggregation.aggregate(summary(apps), BuiltinTags.ALL, links)
        assertEquals(1, stats.size)
        assertEquals(BuiltinTags.UNCATEGORIZED, stats.first().tagId)
    }

    @Test
    fun `csv contains summary and app rows with 24 hour columns and escapes commas`() {
        val payload = AiExportPayload(
            startDate = "2026-12-21",
            endDate = "2026-12-27",
            days = 7,
            generatedAt = "2026-12-27T15:00:00+08:00",
            screenMs = 5_000L,
            foregroundMs = 4_000L,
            backgroundAudioMs = 1_000L,
            totalMs = 5_000L,
            foregroundOriginalMs = 3_800L,
            hourlyMs = List(24) { if (it == 10) 5_000L else 0L },
            hourlyScreenMs = List(24) { 0L },
            tags = emptyList(),
            apps = listOf(
                AiExportApp(
                    pkg = "com.example.app",
                    name = "Example, \"App\"",
                    tagId = BuiltinTags.WORK,
                    tagName = "工作",
                    foregroundMs = 4_000L,
                    backgroundAudioMs = 1_000L,
                    foregroundOriginalMs = 3_800L,
                    corrected = true,
                    hourlyMs = List(24) { if (it == 10) 5_000L else 0L },
                )
            ),
            corrections = listOf(
                AiExportCorrection("2026-12-27", "com.example.app", "Example, \"App\"", 3_800L, 4_000L, 123L)
            ),
        )
        val csv = AiExportCsv.buildCsv(payload)
        val lines = csv.trim().lines()
        assertEquals(3, lines.size)
        val header = lines[0].split(",")
        assertEquals("record_type", header.first())
        assertEquals("h00_ms", header[12])
        assertEquals("h23_ms", header.last())
        assertTrue(lines[1].startsWith("summary,2026-12-21,2026-12-27"))
        assertTrue(lines[2].startsWith("app,2026-12-21,2026-12-27,com.example.app,\"Example, \"\"App\"\"\""))
        assertEquals(36, header.size)
        assertTrue(lines[2].contains(",\"Example, \"\"App\"\"\","))
        assertTrue(lines[2].endsWith(",0,0,0,0,0,0,0,0,0,0,5000,0,0,0,0,0,0,0,0,0,0,0,0,0"))
    }
}