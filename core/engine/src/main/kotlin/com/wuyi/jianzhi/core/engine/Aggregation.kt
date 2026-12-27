package com.wuyi.jianzhi.core.engine

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * 默认排除名单：系统运行必带组件 + 桌面 + 推送/静默保活通道。
 * 用户可在设置里增删。
 */
object DefaultExclusions {
    val PACKAGES: Set<String> = linkedSetOf(
        "android",
        "com.android.systemui",
        "com.miui.home",
        "com.android.launcher",
        "com.android.launcher2",
        "com.android.launcher3",
        "com.miui.securitycenter",
        "com.xiaomi.mipush",
        "com.xiaomi.xmsf",
        "com.xiaomi.xmsfkeeper",
        "com.xiaomi.push",
        "com.huawei.android.pushagent",
        "com.hihonor.android.pushagent",
        "com.coloros.mcs",
        "com.oppo.push",
        "com.vivo.pushservice",
        "com.google.android.gms",
        "com.google.android.ext.services",
    )
}

data class AppDuration(val pkg: String, val ms: Long)

/**
 * 统一应用口径（v0.2.2）：应用排行按「前台 + 后台音频」的总时长排序；
 * 单应用详情仍可拆分前台 / 后台 / 总时长。
 */
data class AppSummary(
    val pkg: String,
    val foregroundMs: Long,
    val backgroundAudioMs: Long,
) {
    val totalMs: Long get() = foregroundMs + backgroundAudioMs
}

data class DaySummary(
    val dayStart: Long,
    val dayEnd: Long,
    /** 屏幕在线时间：亮屏且解锁 */
    val screenMs: Long,
    /** 前台应用时间（已排除系统组件等） */
    val foregroundMs: Long,
    /** 后台音频时间 */
    val backgroundAudioMs: Long,
    /** 总计 = 前台 + 计入的后台音频 */
    val totalMs: Long,
    /** 24 个小时桶：前台 + 后台音频 */
    val hourlyMs: List<Long>,
    val hourlyScreenMs: List<Long>,
    /** 应用前台时长排行（已排除，保留旧字段供导出/兼容使用） */
    val apps: List<AppDuration>,
    /** 后台音频排行 */
    val audioApps: List<AppDuration>,
    /** 统一应用排行：前台 + 后台音频总时长，降序（v0.2.2 首页/卡片/可视化使用） */
    val appSummaries: List<AppSummary> = emptyList(),
    /** 各应用 24 小时总时长（前台 + 后台音频），key 为包名 */
    val appHourlyMs: Map<String, List<Long>> = emptyMap(),
    /** 被排除名单里的前台时长（仅用于解释对照差异） */
    val excludedForegroundMs: Long,
)

object Aggregation {
    private const val HOUR_MS = 3_600_000L

    fun summarize(
        sessions: List<Session>,
        dayStart: Long,
        dayEnd: Long,
        excluded: Set<String>,
    ): DaySummary {
        var screen = 0L
        var foreground = 0L
        var audio = 0L
        var excludedFg = 0L
        val hourly = LongArray(24)
        val hourlyScreen = LongArray(24)
        val apps = HashMap<String, Long>()
        val audioApps = HashMap<String, Long>()
        val appHourly = HashMap<String, LongArray>()

        fun appBucket(pkg: String): LongArray = appHourly.getOrPut(pkg) { LongArray(24) }

        for (s in sessions) {
            if (s.end <= s.start) continue
            val a = maxOf(s.start, dayStart)
            val b = minOf(s.end, dayEnd)
            if (b <= a) continue
            val d = b - a
            when (s.kind) {
                SessionKind.SCREEN -> {
                    screen += d
                    distribute(hourlyScreen, a, b, dayStart)
                }

                SessionKind.FOREGROUND -> {
                    val pkg = s.pkg ?: continue
                    if (pkg in excluded) {
                        excludedFg += d
                    } else {
                        foreground += d
                        apps[pkg] = (apps[pkg] ?: 0L) + d
                        distribute(hourly, a, b, dayStart)
                        distribute(appBucket(pkg), a, b, dayStart)
                    }
                }

                SessionKind.AUDIO_BACKGROUND -> {
                    val pkg = s.pkg ?: continue
                    if (pkg !in excluded) {
                        audio += d
                        audioApps[pkg] = (audioApps[pkg] ?: 0L) + d
                        distribute(hourly, a, b, dayStart)
                        distribute(appBucket(pkg), a, b, dayStart)
                    }
                }
            }
        }

        // v0.2.2 统一应用排行：前台 + 后台音频总时长；两个来源都只含非排除应用。
        val allPkgs = (apps.keys + audioApps.keys)
        val appSummaries = allPkgs.map { pkg ->
            AppSummary(
                pkg = pkg,
                foregroundMs = apps[pkg] ?: 0L,
                backgroundAudioMs = audioApps[pkg] ?: 0L,
            )
        }.sortedByDescending { it.totalMs }
        val appHourlyMs = allPkgs.associateWith { pkg ->
            appHourly[pkg]?.toList() ?: List(24) { 0L }
        }

        return DaySummary(
            dayStart = dayStart,
            dayEnd = dayEnd,
            screenMs = screen,
            foregroundMs = foreground,
            backgroundAudioMs = audio,
            totalMs = foreground + audio,
            hourlyMs = hourly.toList(),
            hourlyScreenMs = hourlyScreen.toList(),
            apps = apps.map { AppDuration(it.key, it.value) }.sortedByDescending { it.ms },
            audioApps = audioApps.map { AppDuration(it.key, it.value) }.sortedByDescending { it.ms },
            appSummaries = appSummaries,
            appHourlyMs = appHourlyMs,
            excludedForegroundMs = excludedFg,
        )
    }

    /**
     * 把 [a, b) 区间按小时桶（0..23）切分：
     * - 当 dayStart 对齐本地零点时，按本地时钟小时切分，兼容 23h/25h 夏令时切换日；
     * - 当调用方传入任意非零点起点（如单测合成时间戳）时，按相对 dayStart 的小时偏移模 24 切分。
     */
    private fun distribute(buckets: LongArray, a: Long, b: Long, dayStart: Long) {
        val zone = ZoneId.systemDefault()
        val startZdt = Instant.ofEpochMilli(dayStart).atZone(zone)
        val alignedToMidnight = startZdt.hour == 0 && startZdt.minute == 0 &&
            startZdt.second == 0 && startZdt.nano == 0
        var t = maxOf(a, dayStart)
        if (alignedToMidnight) {
            while (t < b) {
                val zdt = Instant.ofEpochMilli(t).atZone(zone)
                val idx = zdt.hour.coerceIn(0, 23)
                val nextHourStart = zdt.truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant().toEpochMilli()
                val e = minOf(b, nextHourStart)
                if (e <= t) break
                buckets[idx] += e - t
                t = e
            }
        } else {
            while (t < b) {
                val hourOffset = (t - dayStart) / HOUR_MS
                val idx = (hourOffset % 24).toInt().let { if (it < 0) it + 24 else it }
                val bucketStart = dayStart + hourOffset * HOUR_MS
                val e = minOf(b, bucketStart + HOUR_MS)
                if (e <= t) break
                buckets[idx] += e - t
                t = e
            }
        }
    }

    /**
     * v0.3.0 REQ-008：把按天聚好的 DaySummary 合并为一个多日汇总。
     * hourlyMs / hourlyScreenMs 按小时跨天累加（0..23 时钟小时桶）。
     */
    fun merge(summaries: List<DaySummary>): DaySummary? {
        if (summaries.isEmpty()) return null
        val first = summaries.first()
        val hourly = LongArray(24)
        val hourlyScreen = LongArray(24)
        val fg = HashMap<String, Long>()
        val audio = HashMap<String, Long>()
        val appHourly = HashMap<String, LongArray>()
        var screen = 0L
        var foreground = 0L
        var backgroundAudio = 0L
        var excluded = 0L
        for (s in summaries) {
            screen += s.screenMs
            foreground += s.foregroundMs
            backgroundAudio += s.backgroundAudioMs
            excluded += s.excludedForegroundMs
            for (i in 0 until 24) {
                hourly[i] += s.hourlyMs.getOrElse(i) { 0L }
                hourlyScreen[i] += s.hourlyScreenMs.getOrElse(i) { 0L }
            }
            for (a in s.appSummaries) {
                fg[a.pkg] = (fg[a.pkg] ?: 0L) + a.foregroundMs
                audio[a.pkg] = (audio[a.pkg] ?: 0L) + a.backgroundAudioMs
                val target = appHourly.getOrPut(a.pkg) { LongArray(24) }
                val src = s.appHourlyMs[a.pkg]
                if (src != null) for (i in 0 until minOf(24, src.size)) target[i] += src[i]
            }
        }
        val allPkgs = fg.keys + audio.keys
        val appSummaries = allPkgs.map { pkg ->
            AppSummary(pkg, fg[pkg] ?: 0L, audio[pkg] ?: 0L)
        }.sortedByDescending { it.totalMs }
        return DaySummary(
            dayStart = first.dayStart,
            dayEnd = summaries.last().dayEnd,
            screenMs = screen,
            foregroundMs = foreground,
            backgroundAudioMs = backgroundAudio,
            totalMs = foreground + backgroundAudio,
            hourlyMs = hourly.toList(),
            hourlyScreenMs = hourlyScreen.toList(),
            apps = appSummaries.map { AppDuration(it.pkg, it.foregroundMs) }.filter { it.ms > 0 }.sortedByDescending { it.ms },
            audioApps = appSummaries.map { AppDuration(it.pkg, it.backgroundAudioMs) }.filter { it.ms > 0 }.sortedByDescending { it.ms },
            appSummaries = appSummaries,
            appHourlyMs = allPkgs.associateWith { pkg -> appHourly[pkg]?.toList() ?: List(24) { 0L } },
            excludedForegroundMs = excluded,
        )
    }

    /**
     * v0.3.0 BUG-003：应用系统 UsageStats 修正记录。
     * - 有 pkg == "" 的总量修正时，前台总量以该记录为准；
     * - 单应用前台时长按各应用修正记录覆盖，并按前台+后台音频重新排序。
     * 仅改展示/汇总口径，不改 raw_events / sessions。
     */
    fun applyCorrections(summary: DaySummary, records: Map<String, CorrectionRecord>): DaySummary {
        if (records.isEmpty()) return summary
        val totalRecord = records[""]
        val merged = LinkedHashMap<String, AppSummary>()
        for (a in summary.appSummaries) merged[a.pkg] = a
        for ((pkg, rec) in records) {
            if (pkg.isEmpty()) continue
            val old = merged[pkg]
            val systemMs = rec.systemMs.coerceAtLeast(0)
            merged[pkg] = if (old != null) old.copy(foregroundMs = systemMs) else AppSummary(pkg, systemMs, 0L)
        }
        val apps = merged.values.filter { it.totalMs > 0L }.sortedByDescending { it.totalMs }
        val fg = when {
            totalRecord != null -> totalRecord.systemMs.coerceAtLeast(0)
            else -> {
                val oldFg = summary.appSummaries.associate { it.pkg to it.foregroundMs }
                val newFg = apps.associate { it.pkg to it.foregroundMs }
                val delta = newFg.keys.union(oldFg.keys).sumOf { pkg -> (newFg[pkg] ?: 0L) - (oldFg[pkg] ?: 0L) }
                (summary.foregroundMs + delta).coerceAtLeast(0)
            }
        }
        val foregroundApps = apps.filter { it.foregroundMs > 0 }
            .map { AppDuration(it.pkg, it.foregroundMs) }
            .sortedByDescending { it.ms }
        return summary.copy(
            foregroundMs = fg,
            totalMs = fg + summary.backgroundAudioMs,
            apps = foregroundApps,
            appSummaries = apps,
        )
    }
}

data class ComparisonResult(
    val systemMs: Long,
    val measuredMs: Long,
    val diffMs: Long,
    val lines: List<String>,
)

object Comparison {
    /** 系统「屏幕使用时长」数字 vs 本应用前台实测的对照。 */
    fun compare(systemMs: Long, summary: DaySummary): ComparisonResult {
        val measured = summary.foregroundMs
        val diff = measured - systemMs
        val lines = mutableListOf<String>()
        when {
            diff > 0 -> lines += "本应用实测比系统多 ${TimeFormat.duration(diff)}：可能来自分屏/小窗重叠统计、锁屏后仍计前台，或统计时间窗口不同。"
            diff < 0 -> lines += "本应用实测比系统少 ${TimeFormat.duration(-diff)}：系统可能包含已排除的系统组件/桌面、后台音频或多窗口重叠。"
            else -> lines += "两者一致。"
        }
        if (summary.backgroundAudioMs > 0) {
            lines += "另有后台音频 ${TimeFormat.duration(summary.backgroundAudioMs)}（系统通常不计入）"
        }
        if (summary.excludedForegroundMs > 0) {
            lines += "本应用已排除系统组件/桌面 ${TimeFormat.duration(summary.excludedForegroundMs)}"
        }
        lines += "屏幕在线（亮屏且解锁）${TimeFormat.duration(summary.screenMs)}"
        return ComparisonResult(systemMs, measured, diff, lines)
    }
}

object TimeFormat {
    /** 例：4小时18分 / 32分 / 0分 */
    fun duration(ms: Long): String {
        val totalMin = (ms.coerceAtLeast(0) / 60000L)
        val h = totalMin / 60
        val m = totalMin % 60
        return if (h > 0) "${h}小时${m}分" else "${m}分"
    }

    fun minutesLabel(minutes: Long): String = duration(minutes * 60000L)
}
