package com.wuyi.jianzhi.core.data

import android.content.Context
import com.wuyi.jianzhi.core.engine.DefaultExclusions

/**
 * 轻量本地设置（SharedPreferences）。只存开关与状态机，不存任何页面文本。
 */
class AppPrefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("jianzhi_prefs", Context.MODE_PRIVATE)

    var retentionDays: Int
        get() = sp.getInt(KEY_RETENTION, 30)
        set(v) = sp.edit().putInt(KEY_RETENTION, v).apply()

    /** 用户主动暂停采集 */
    var paused: Boolean
        get() = sp.getBoolean(KEY_PAUSED, false)
        set(v) = sp.edit().putBoolean(KEY_PAUSED, v).apply()

    var onboardingSeen: Boolean
        get() = sp.getBoolean(KEY_ONBOARDING, false)
        set(v) = sp.edit().putBoolean(KEY_ONBOARDING, v).apply()

    var proMode: Boolean
        get() = sp.getBoolean(KEY_PRO, false)
        set(v) = sp.edit().putBoolean(KEY_PRO, v).apply()

    var timelineState: String
        get() = sp.getString(KEY_TIMELINE, "") ?: ""
        set(v) = sp.edit().putString(KEY_TIMELINE, v).apply()

    var audioState: String
        get() = sp.getString(KEY_AUDIO, "") ?: ""
        set(v) = sp.edit().putString(KEY_AUDIO, v).apply()

    /** 已处理事件的最大时间戳，避免重复回放 */
    var lastEventTs: Long
        get() = sp.getLong(KEY_LAST_EVENT, 0L)
        set(v) = sp.edit().putLong(KEY_LAST_EVENT, v).apply()

    /** 服务停止后置 true：下次启动时用最近 24h 事件 dry-run 重建状态，并从 now 重新开始计时 */
    var freshStart: Boolean
        get() = sp.getBoolean(KEY_FRESH, true)
        set(v) = sp.edit().putBoolean(KEY_FRESH, v).apply()

    var lastCleanupAt: Long
        get() = sp.getLong(KEY_LAST_CLEANUP, 0L)
        set(v) = sp.edit().putLong(KEY_LAST_CLEANUP, v).apply()

    /** 用户自定义追加的排除包名 */
    var extraExclusions: Set<String>
        get() = sp.getStringSet(KEY_EXTRA_EXCL, emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet(KEY_EXTRA_EXCL, v).apply()

    /** 当前生效的排除集合 = 内置系统组件/推送保活通道 + 用户追加 */
    fun excludedPackages(): Set<String> = DefaultExclusions.PACKAGES + extraExclusions

    private companion object {
        const val KEY_RETENTION = "retention_days"
        const val KEY_PAUSED = "paused"
        const val KEY_ONBOARDING = "onboarding_seen"
        const val KEY_PRO = "pro_mode"
        const val KEY_TIMELINE = "timeline_state"
        const val KEY_AUDIO = "audio_state"
        const val KEY_LAST_EVENT = "last_event_ts"
        const val KEY_FRESH = "fresh_start"
        const val KEY_LAST_CLEANUP = "last_cleanup_at"
        const val KEY_EXTRA_EXCL = "extra_exclusions"
    }
}
