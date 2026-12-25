package com.wuyi.jianzhi.core.engine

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

    /** 把 [a, b) 区间按小时桶切分；超出 24 的部分忽略。 */
    private fun distribute(buckets: LongArray, a: Long, b: Long, dayStart: Long) {
        var t = a
        while (t < b) {
            val idx = ((t - dayStart) / HOUR_MS).toInt()
            if (idx < 0) {
                t = dayStart
                continue
            }
            if (idx > 23) break
            val bucketEnd = dayStart + (idx + 1) * HOUR_MS
            val e = minOf(b, bucketEnd)
            buckets[idx] += e - t
            t = e
        }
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
