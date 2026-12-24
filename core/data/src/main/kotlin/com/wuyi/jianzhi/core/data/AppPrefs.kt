package com.wuyi.jianzhi.core.data

import android.content.Context
import com.wuyi.jianzhi.core.engine.DefaultExclusions
import com.wuyi.jianzhi.core.engine.Retention

/**
 * 轻量本地设置（SharedPreferences）。只存开关与状态机，不存任何页面文本。
 */
class AppPrefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("jianzhi_prefs", Context.MODE_PRIVATE)

    init {
        // 升级迁移：旧版本可能存过 90/365/0（永久），统一改写为 30 天。
        // 即使旧值类型异常也不崩；读取路径本身始终返回 30，不依赖这次改写。
        val stored = runCatching { sp.getInt(KEY_RETENTION, Retention.MAX_DAYS) }
            .getOrDefault(Retention.MAX_DAYS)
        if (stored != Retention.MAX_DAYS) {
            sp.edit().putInt(KEY_RETENTION, Retention.MAX_DAYS).apply()
        }
    }

    /**
     * 保留天数（方案 §4：最长 30 天硬上限，锁死 30 天）。
     * 旧版本存过的 90/365/0 一律按 30 天处理，不回显旧值、无需迁移界面。
     */
    var retentionDays: Int
        get() = Retention.MAX_DAYS
        set(v) {
            // 不再允许保存超过 30 天或 0（永久）：强制写回 30，同时覆盖旧版本残留值。
            sp.edit().putInt(KEY_RETENTION, Retention.MAX_DAYS).apply()
        }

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

    /**
     * 用户主动取消的内置排除包名（方案 §5：内置默认项在列表中可见并可取消）。
     * 默认空集；为空时生效集合与旧版本完全一致。
     */
    var cancelledBuiltins: Set<String>
        get() = sp.getStringSet(KEY_CANCELLED_BUILTIN, emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet(KEY_CANCELLED_BUILTIN, v).apply()

    /** 当前生效的排除集合 =（内置系统组件/推送保活通道 - 用户取消的内置项）+ 用户追加（内置顺序不变，自定义在后） */
    fun excludedPackages(): Set<String> =
        (DefaultExclusions.PACKAGES - cancelledBuiltins) + extraExclusions

    /**
     * 添加排除项：加入自定义追加集合；若为内置项则同时移出 cancelledBuiltins（重新启用内置排除）。
     */
    fun addExclusion(pkg: String) {
        val p = pkg.trim()
        if (p.isEmpty()) return
        extraExclusions = extraExclusions + p
        if (p in DefaultExclusions.PACKAGES) {
            cancelledBuiltins = cancelledBuiltins - p
        }
    }

    /**
     * 移除排除项：从自定义追加集合移除；若为内置项则记入 cancelledBuiltins
     * （不再生效，但仍留在内置列表中可见、可再次启用）。
     */
    fun removeExclusion(pkg: String) {
        val p = pkg.trim()
        if (p.isEmpty()) return
        extraExclusions = extraExclusions - p
        if (p in DefaultExclusions.PACKAGES) {
            cancelledBuiltins = cancelledBuiltins + p
        }
    }

    /**
     * 设置单个内置排除项是否生效（仅对内置包名生效，非内置包名忽略）：
     * excluded=true 恢复内置排除（从 cancelledBuiltins 移除）；excluded=false 取消内置排除（加入 cancelledBuiltins）。
     */
    fun setBuiltinExcluded(pkg: String, excluded: Boolean) {
        val p = pkg.trim()
        if (p !in DefaultExclusions.PACKAGES) return
        cancelledBuiltins = if (excluded) cancelledBuiltins - p else cancelledBuiltins + p
    }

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
        const val KEY_CANCELLED_BUILTIN = "cancelled_builtin_excl"
    }
}
