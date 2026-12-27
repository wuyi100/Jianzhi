package com.wuyi.jianzhi.core.engine

/**
 * 原始事件类型。只保留时间统计需要的 6 类事件，不采集任何页面文本或输入内容。
 */
enum class EventType {
    ACTIVITY_RESUMED,
    ACTIVITY_PAUSED,
    SCREEN_INTERACTIVE,
    SCREEN_NON_INTERACTIVE,
    KEYGUARD_SHOWN,
    KEYGUARD_HIDDEN,
    DEVICE_SHUTDOWN,
    DEVICE_STARTUP,
}

data class RawEvent(
    val ts: Long,
    val type: EventType,
    val pkg: String? = null,
)

enum class SessionKind { SCREEN, FOREGROUND, AUDIO_BACKGROUND }

/**
 * v0.3.0 BUG-003：按日期、按应用保存的系统 UsageStats 修正记录。
 * pkg == "" 表示当天前台总量修正；其余为单个应用前台修正。
 * originalMs 为修正前的本应用实测值，便于恢复与对照。
 */
data class CorrectionRecord(
    val pkg: String,
    val systemMs: Long,
    val originalMs: Long,
    val confirmedAt: Long,
)


/**
 * 已闭合的时间段。SCREEN 的 pkg 为 null；FOREGROUND / AUDIO_BACKGROUND 带包名。
 */
data class Session(
    val kind: SessionKind,
    val pkg: String?,
    val start: Long,
    val end: Long,
) {
    val durationMs: Long get() = (end - start).coerceAtLeast(0)
}

/**
 * 时间轴状态机：把 UsageEvents 事件流切成
 *  - 屏幕在线段（亮屏且解锁）
 *  - 前台应用段（resumed → paused / 切应用 / 灭屏 / 锁屏）
 * 状态可序列化到 SharedPreferences，服务重启后继续。
 */
data class TimelineState(
    val interactive: Boolean = false,
    val locked: Boolean = true,
    val screenSince: Long? = null,
    val fgPkg: String? = null,
    val fgSince: Long? = null,
) {
    val unlocked: Boolean get() = interactive && !locked

    fun encode(): String = listOf(
        if (interactive) "1" else "0",
        if (locked) "1" else "0",
        screenSince?.toString() ?: "",
        fgPkg ?: "",
        fgSince?.toString() ?: "",
    ).joinToString("|")

    companion object {
        fun decode(raw: String?): TimelineState {
            if (raw.isNullOrBlank()) return TimelineState()
            val p = raw.split("|")
            if (p.size < 5) return TimelineState()
            return TimelineState(
                interactive = p[0] == "1",
                locked = p[1] == "1",
                screenSince = p[2].toLongOrNull(),
                fgPkg = p[3].ifBlank { null },
                fgSince = p[4].toLongOrNull(),
            )
        }
    }
}

class TimelineMachine(initial: TimelineState = TimelineState()) {
    var state: TimelineState = initial
        private set

    /**
     * 喂入一个事件，返回本次闭合的时段（可能为空）。
     * 重复事件（同一时间戳重复查询）是幂等的。
     */
    fun onEvent(event: RawEvent): List<Session> {
        val out = mutableListOf<Session>()
        var st = state
        val ts = event.ts

        fun closeScreen() {
            st.screenSince?.let { if (ts > it) out += Session(SessionKind.SCREEN, null, it, ts) }
            st = st.copy(screenSince = null)
        }

        fun closeFg() {
            val pkg = st.fgPkg
            val since = st.fgSince
            if (pkg != null && since != null && ts > since) {
                out += Session(SessionKind.FOREGROUND, pkg, since, ts)
            }
            st = st.copy(fgSince = null)
        }

        when (event.type) {
            EventType.ACTIVITY_RESUMED -> {
                val pkg = event.pkg
                if (pkg != null) {
                    if (st.fgPkg != pkg) {
                        closeFg()
                        st = st.copy(fgPkg = pkg, fgSince = if (st.unlocked) ts else null)
                    } else if (st.fgSince == null && st.unlocked) {
                        st = st.copy(fgSince = ts)
                    }
                }
            }

            EventType.ACTIVITY_PAUSED -> {
                val pkg = event.pkg
                if (pkg == null || st.fgPkg == pkg) {
                    closeFg()
                    st = st.copy(fgPkg = null)
                }
            }

            EventType.SCREEN_INTERACTIVE -> {
                st = st.copy(interactive = true)
                if (!st.locked && st.screenSince == null) st = st.copy(screenSince = ts)
                if (!st.locked && st.fgPkg != null && st.fgSince == null) st = st.copy(fgSince = ts)
            }

            EventType.SCREEN_NON_INTERACTIVE -> {
                st = st.copy(interactive = false)
                closeScreen()
                closeFg()
            }

            EventType.KEYGUARD_SHOWN -> {
                st = st.copy(locked = true)
                closeScreen()
                closeFg()
            }

            EventType.KEYGUARD_HIDDEN -> {
                st = st.copy(locked = false)
                if (st.interactive && st.screenSince == null) st = st.copy(screenSince = ts)
                if (st.interactive && st.fgPkg != null && st.fgSince == null) st = st.copy(fgSince = ts)
            }

            EventType.DEVICE_SHUTDOWN -> {
                closeScreen()
                closeFg()
                st = TimelineState(interactive = false, locked = true)
            }

            EventType.DEVICE_STARTUP -> {
                // 重启后默认处于锁屏待解锁态，等后续 SCREEN_INTERACTIVE / KEYGUARD_HIDDEN / ACTIVITY_RESUMED 恢复。
                closeScreen()
                closeFg()
                st = TimelineState(interactive = false, locked = true)
            }
        }
        state = st
        return out
    }

    companion object {
        /**
         * 同一毫秒多事件的确定性因果排序：
         * 先闭合/锁屏/关机，再唤醒/解锁，最后切前台，避免排序抖动造成假段或漏段。
         */
        fun eventPriority(type: EventType): Int = when (type) {
            EventType.ACTIVITY_PAUSED -> 0
            EventType.KEYGUARD_SHOWN -> 1
            EventType.SCREEN_NON_INTERACTIVE -> 2
            EventType.DEVICE_SHUTDOWN -> 3
            EventType.DEVICE_STARTUP -> 4
            EventType.SCREEN_INTERACTIVE -> 5
            EventType.KEYGUARD_HIDDEN -> 6
            EventType.ACTIVITY_RESUMED -> 7
        }
    }

    /** 当前尚未闭合的时段（用于实时查询，不改变状态）。 */
    fun openSessions(now: Long): List<Session> = buildList {
        state.screenSince?.let { if (now > it) add(Session(SessionKind.SCREEN, null, it, now)) }
        val pkg = state.fgPkg
        val since = state.fgSince
        if (pkg != null && since != null && now > since) add(Session(SessionKind.FOREGROUND, pkg, since, now))
    }

    /**
     * 把当前未闭合时段的起点重置为 now（暂停后恢复、或服务首次启动时使用），
     * 避免把暂停/未运行期间的空白算进使用时长。
     */
    fun rebase(now: Long) {
        state = state.copy(
            screenSince = if (state.screenSince != null) now else null,
            fgSince = if (state.fgSince != null) now else null,
        )
    }

    /**
     * 用系统真实电源/锁屏状态（PowerManager.isInteractive / KeyguardManager.isKeyguardLocked）校准状态机。
     * 解决首次安装、开机即解锁、或无密码锁屏/部分 ROM 缺失 KEYGUARD_HIDDEN 事件时长期卡死在 locked=true 导致 0 计时的缺陷。
     */
    fun syncSystemState(interactive: Boolean, locked: Boolean, ts: Long): List<Session> {
        val out = mutableListOf<Session>()
        var st = state
        val wasUnlocked = st.unlocked
        val nowUnlocked = interactive && !locked
        if (wasUnlocked && !nowUnlocked) {
            st.screenSince?.let { if (ts > it) out += Session(SessionKind.SCREEN, null, it, ts) }
            val pkg = st.fgPkg
            val since = st.fgSince
            if (pkg != null && since != null && ts > since) {
                out += Session(SessionKind.FOREGROUND, pkg, since, ts)
            }
            st = st.copy(
                interactive = interactive,
                locked = locked,
                screenSince = null,
                fgSince = null,
            )
        } else {
            st = st.copy(
                interactive = interactive,
                locked = locked,
                screenSince = if (nowUnlocked) (st.screenSince ?: ts) else null,
                fgSince = if (nowUnlocked && st.fgPkg != null) (st.fgSince ?: ts) else null,
            )
        }
        state = st
        return out
    }

    /** 所有当前打开的时段在 now 处闭合并返回；reset=true 时清空状态。 */
    fun flush(now: Long, reset: Boolean = false): List<Session> {
        val out = openSessions(now)
        state = if (reset) TimelineState() else state.copy(screenSince = null, fgSince = null)
        return out
    }
}

/**
 * 后台音频状态机：当媒体正在播放且该包不在前台（或屏幕锁定）时，计入后台音频。
 */
data class AudioState(
    val pkg: String? = null,
    val since: Long? = null,
) {
    fun encode(): String = listOf(pkg ?: "", since?.toString() ?: "").joinToString("|")

    companion object {
        fun decode(raw: String?): AudioState {
            if (raw.isNullOrBlank()) return AudioState()
            val p = raw.split("|")
            if (p.size < 2) return AudioState()
            return AudioState(pkg = p[0].ifBlank { null }, since = p[1].toLongOrNull())
        }
    }
}

class AudioMachine(initial: AudioState = AudioState()) {
    var state: AudioState = initial
        private set

    /**
     * @param playingPkg 当前正在播放媒体的包名（null 表示没有媒体在播放）
     * @param foregroundPkg 当前处于前台且解锁的包名（null 表示没有前台应用）
     * @param ts 采样时间
     */
    fun sample(playingPkg: String?, foregroundPkg: String?, ts: Long): List<Session> {
        val active = playingPkg?.takeIf { it != foregroundPkg }
        val out = mutableListOf<Session>()
        if (state.pkg != active) {
            val pkg = state.pkg
            val since = state.since
            if (pkg != null && since != null && ts > since) {
                out += Session(SessionKind.AUDIO_BACKGROUND, pkg, since, ts)
            }
            state = if (active != null) AudioState(active, ts) else AudioState()
        } else if (active != null && state.since == null) {
            state = state.copy(since = ts)
        }
        return out
    }

    fun openSessions(now: Long): List<Session> = buildList {
        val pkg = state.pkg
        val since = state.since
        if (pkg != null && since != null && now > since) add(Session(SessionKind.AUDIO_BACKGROUND, pkg, since, now))
    }

    fun rebase(now: Long) {
        state = state.copy(since = if (state.since != null) now else null)
    }

    fun flush(now: Long, reset: Boolean = false): List<Session> {
        val out = openSessions(now)
        state = if (reset) AudioState() else AudioState()
        return out
    }
}
