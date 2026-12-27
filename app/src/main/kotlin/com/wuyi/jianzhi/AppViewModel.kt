package com.wuyi.jianzhi

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wuyi.jianzhi.core.collect.CollectorService
import com.wuyi.jianzhi.core.collect.CollectorState
import com.wuyi.jianzhi.core.collect.PermissionStatus
import com.wuyi.jianzhi.core.collect.PermissionUtils
import com.wuyi.jianzhi.core.collect.SystemUsage
import com.wuyi.jianzhi.core.collect.UsageCalc
import com.wuyi.jianzhi.core.data.AiExportFormat
import com.wuyi.jianzhi.core.data.AppPrefs
import com.wuyi.jianzhi.core.data.JianzhiRepository
import com.wuyi.jianzhi.core.engine.CorrectionRecord
import com.wuyi.jianzhi.core.engine.DaySummary
import com.wuyi.jianzhi.core.engine.Tag
import com.wuyi.jianzhi.core.engine.TagAggregation
import com.wuyi.jianzhi.core.engine.TagShare
import com.wuyi.jianzhi.core.engine.TagStat
import com.wuyi.jianzhi.util.ModuleSetting
import com.wuyi.jianzhi.util.Ocr
import com.wuyi.jianzhi.util.ProConfigStore
import com.wuyi.jianzhi.util.ProTemplate
import com.wuyi.jianzhi.util.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.atomic.AtomicBoolean

/** v0.3.0 REQ-008：时间范围上限（含首尾），与 30 天保留策略一致。 */
const val MAX_RANGE_DAYS = 30

/** 首页时间范围快捷预设；自定义可选任意起止日期。 */
enum class RangePreset(val label: String) {
    TODAY("今天"),
    LAST_3_DAYS("近 3 天"),
    LAST_7_DAYS("近 7 天"),
    CUSTOM("自定义"),
}

data class UiState(
    // v0.3.0 REQ-008：首页当前展示范围（默认今天；状态只在 ViewModel 内保存，不落盘）
    val rangeStart: LocalDate = LocalDate.now(),
    val rangeEnd: LocalDate = LocalDate.now(),
    val rangePreset: RangePreset = RangePreset.TODAY,
    /** 顶部展示页的旧命名兼容：等于 rangeEnd。 */
    /** 当前范围汇总（多日时为逐日合并结果，已应用系统修正记录） */
    val summary: DaySummary? = null,
    /** 单日时的修正前原始实测（用于实证对照展示） */
    val rawSummary: DaySummary? = null,
    /** 单日时的系统修正记录（key 为包名，空字符串表示前台总量） */
    val dayCorrections: Map<String, CorrectionRecord> = emptyMap(),
    val systemMinutes: Long? = null,
    val usageStatsMs: Long = 0L,
    /** 系统 UsageStats 分应用前台时长（已排除系统组件/桌面） */
    val systemApps: Map<String, Long> = emptyMap(),
    val paused: Boolean = false,
    val retentionDays: Int = 30,
    val extraExclusions: Set<String> = emptySet(),
    /** 当前生效的排除集合（内置 - 用户取消的内置 + 自定义） */
    val excludedPackages: Set<String> = emptySet(),
    /** v0.3.1 标签定义（8 内置 + 自定义） */
    val tags: List<Tag> = emptyList(),
    /** v0.3.1 App 用户标签映射；未出现的走默认映射/未分类 */
    val appTagLinks: Map<String, List<TagShare>> = emptyMap(),
    /** 当前时间范围按标签汇总（前台 + 后台音频） */
    val tagStats: List<TagStat> = emptyList(),
    /** 被用户取消的内置排除项（设置页可恢复） */
    val cancelledBuiltins: Set<String> = emptySet(),
    /** 排除名单选择器首次说明是否已展示 */
    val exclusionPickerSeen: Boolean = false,
    val permissions: PermissionStatus = PermissionStatus(),
    val onboardingSeen: Boolean = false,
    val serviceRunning: Boolean = false,
    val proMode: Boolean = false,
    /** v0.3.0 REQ-009：专业模式模块开关（首页/设置/配置页联动用） */
    val proSettings: Map<String, ModuleSetting> = emptyMap(),
    val pendingSystemMinutes: Long? = null,
    val message: String? = null,
    val updateMessage: String? = null,
) {
    /** 顶部展示页的旧命名兼容：等于 rangeEnd。 */
    val day: LocalDate get() = rangeEnd
    val rangeDays: Int get() = (ChronoUnit.DAYS.between(rangeStart, rangeEnd).toInt() + 1).coerceAtLeast(1)
    val isSingleDay: Boolean get() = rangeStart == rangeEnd
}

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = AppPrefs(app)
    private val repo = JianzhiRepository.getInstance(app)
    private val proStore = ProConfigStore(app)
    /** 仅 App 侧 UI 状态（不动 core 的 AppPrefs 文件） */
    private val uiPrefs = app.getSharedPreferences("jianzhi_ui_prefs", Context.MODE_PRIVATE)
    private val startupCleanupDone = AtomicBoolean(false)
    /** 单日系统 UsageStats 缓存 key：含日期/授权状态/排除集合/时区，避免权限变更、改排除名单或切时区读到陈旧结果。 */
    private data class UsageCacheKey(
        val day: LocalDate,
        val hasAccess: Boolean,
        val excluded: Set<String>,
        val zoneId: ZoneId,
    )
    private val usageCache = HashMap<UsageCacheKey, SystemUsage>()
    private val usageCacheLock = Any()
    private val checkUpdateRunning = AtomicBoolean(false)

    private val _state = MutableStateFlow(UiState(proSettings = proStore.load()))
    val state: StateFlow<UiState> = _state

    /** 由 UI ON_START / ON_STOP 驱动，退至后台后停止无意义刷新。 */
    private val uiActive = MutableStateFlow(false)
    /** 每次排除/标签/专业模式配置变更后递增，防止旧 refresh 结果短暂覆盖乐观更新。 */
    private val mutationEpoch = java.util.concurrent.atomic.AtomicLong(0L)
    /** 顺序合并刷新请求，防止慢查询（如 30 天）被 2 秒 emit 连续 cancel 导致 livelock。 */
    private val pendingForceUsage = AtomicBoolean(false)
    private val refreshRequests = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    private data class Loaded(
        val summary: DaySummary?,
        val rawSummary: DaySummary?,
        val systemMinutes: Long?,
        val corrections: Map<String, CorrectionRecord>,
        val systemUsage: SystemUsage,
        val tags: List<Tag>,
        val appTagLinks: Map<String, List<TagShare>>,
        val proSettings: Map<String, ModuleSetting>,
        val permissions: PermissionStatus,
        val paused: Boolean,
        val retentionDays: Int,
        val extraExclusions: Set<String>,
        val cancelledBuiltins: Set<String>,
        val exclusionPickerSeen: Boolean,
        val onboardingSeen: Boolean,
        val proMode: Boolean,
    )

    init {
        viewModelScope.launch {
            uiActive
                .flatMapLatest { active -> if (active) CollectorState.openSessions else emptyFlow() }
                .collect { refresh() }
        }
        viewModelScope.launch {
            refreshRequests.collect {
                performRefresh(pendingForceUsage.getAndSet(false))
            }
        }
        refresh()
    }

    /** 由 AppRoot LifecycleEventEffect 调用，控制前台实时订阅门控。 */
    fun setUiActive(active: Boolean) {
        val prev = uiActive.value
        uiActive.value = active
        if (active && !prev) {
            refresh()
        }
    }

    /**
     * 刷新界面数据（当前选中的日期范围）。
     * - 单日复用 summaryPair，避免 rawSummary 与 summaryRange 重复扫表；
     * - 仅单日查询系统 UsageStats、手动系统数字与修正记录；
     * - proStore.load() 与 PermissionUtils.status() 全部放在 IO 线程；
     * - processor.aggregation 关闭时不生成汇总（首页显示不可用提示）；
     * - processor.retention 关闭时跳过自动清理。
     */
    fun refresh(forceUsage: Boolean = false) {
        if (forceUsage) pendingForceUsage.set(true)
        refreshRequests.tryEmit(Unit)
    }

    private suspend fun performRefresh(forceUsage: Boolean) {
        val app = getApplication<Application>()
        val snapshot = _state.value
        val startMutation = mutationEpoch.get()
        val today = LocalDate.now()
        var start = snapshot.rangeStart
        var end = snapshot.rangeEnd
        if (end.isAfter(today)) end = today
        if (start.isAfter(end)) start = end
        val singleDay = start == end
        val open = if (end == today) CollectorState.openSessions.value else emptyList()
        if (forceUsage) synchronized(usageCacheLock) { usageCache.keys.removeAll { it.day == end } }

        val result = withContext(Dispatchers.IO) {
            val excluded = prefs.excludedPackages().toSet()
            val settings = proStore.load()
            val aggregationOn = ProTemplate.isEnabled(settings, "processor.aggregation")
            val retentionOn = ProTemplate.isEnabled(settings, "processor.retention")

            // 方案 §4：升级后或距上次清理超过 6 小时时按 30 天清理明细；避免每次冷启无谓重写 SQLite。
            if (retentionOn && startupCleanupDone.compareAndSet(false, true)) {
                val ok = runCatching {
                    val now = System.currentTimeMillis()
                    val lastAt = repo.readCollectorMeta().lastCleanupAt
                    if (lastAt <= 0L || now - lastAt > STARTUP_CLEANUP_INTERVAL_MS) {
                        repo.cleanup(now, prefs.retentionDays)
                        repo.recordCleanupAt(now)
                        prefs.lastCleanupAt = now
                    }
                }.isSuccess
                if (!ok) startupCleanupDone.set(false)
            }

            val rawSummary: DaySummary?
            val summary: DaySummary?
            val corrections: Map<String, CorrectionRecord>
            if (singleDay) {
                // 单日一次性扫描，同时拿到 raw / effective / corrections（省掉一半 SQLite 查询）。
                val pair = repo.summaryPair(end, excluded, open)
                rawSummary = pair.raw
                summary = if (aggregationOn) pair.effective else null
                corrections = pair.corrections
            } else {
                rawSummary = null
                summary = if (aggregationOn) {
                    repo.summaryRange(start, end, excluded, if (end == today) open else emptyList())
                } else {
                    null
                }
                corrections = emptyMap()
            }

            val sys = if (singleDay) repo.systemMinutes(end) else null
            val tags = repo.tags()
            val links = repo.appTagLinks()
            val permissions = PermissionUtils.status(app)
            val systemUsage = if (singleDay) {
                val zone = ZoneId.systemDefault()
                val key = UsageCacheKey(end, permissions.usageAccess, excluded, zone)
                val cached = synchronized(usageCacheLock) { usageCache[key] }
                cached ?: UsageCalc.collect(
                    app,
                    end.atStartOfDay(zone).toInstant().toEpochMilli(),
                    end.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
                    excluded,
                ).also { fresh ->
                    // 未授权或空结果不缓存，避免刚授予权限后仍返回 0。
                    if (permissions.usageAccess && fresh.totalForegroundMs > 0L) {
                        synchronized(usageCacheLock) { usageCache[key] = fresh }
                    }
                }
            } else {
                SystemUsage(0L, emptyMap())
            }
            Loaded(
                summary = summary,
                rawSummary = rawSummary,
                systemMinutes = sys,
                corrections = corrections,
                systemUsage = systemUsage,
                tags = tags,
                appTagLinks = links,
                proSettings = settings,
                permissions = permissions,
                paused = prefs.paused,
                retentionDays = prefs.retentionDays,
                extraExclusions = prefs.extraExclusions,
                cancelledBuiltins = prefs.cancelledBuiltins,
                exclusionPickerSeen = uiPrefs.getBoolean(KEY_PICKER_NOTICE_SEEN, false),
                onboardingSeen = prefs.onboardingSeen,
                proMode = prefs.proMode,
            )
        }

        val excludedForState = result.extraExclusions.let {
            (com.wuyi.jianzhi.core.engine.DefaultExclusions.PACKAGES - result.cancelledBuiltins) + it
        }
        _state.update { old ->
            // 用户已切换范围或发生配置变更（排除/标签/专业模式）时丢弃旧结果，避免覆盖新状态。
            if (old.rangeStart != snapshot.rangeStart || old.rangeEnd != snapshot.rangeEnd || mutationEpoch.get() != startMutation) {
                old
            } else {
                val tagStats = result.summary?.let {
                    TagAggregation.aggregate(it, result.tags, result.appTagLinks)
                } ?: emptyList()
                old.copy(
                    rangeStart = start,
                    rangeEnd = end,
                    summary = result.summary,
                    rawSummary = result.rawSummary,
                    dayCorrections = result.corrections,
                    systemMinutes = result.systemMinutes,
                    usageStatsMs = result.systemUsage.totalForegroundMs,
                    systemApps = result.systemUsage.apps,
                    tags = result.tags,
                    appTagLinks = result.appTagLinks,
                    tagStats = tagStats,
                    paused = result.paused,
                    retentionDays = result.retentionDays,
                    extraExclusions = result.extraExclusions,
                    excludedPackages = excludedForState,
                    cancelledBuiltins = result.cancelledBuiltins,
                    exclusionPickerSeen = result.exclusionPickerSeen,
                    permissions = result.permissions,
                    onboardingSeen = result.onboardingSeen,
                    serviceRunning = CollectorService.running,
                    proMode = result.proMode,
                    proSettings = result.proSettings,
                )
            }
        }
    }

    // ---------- v0.3.0 REQ-008：时间范围 ----------

    /** 快捷预设：今天 / 近 3 天（含今天）/ 近 7 天（含今天）。 */
    fun setRangePreset(preset: RangePreset) {
        val today = LocalDate.now()
        val (start, end) = when (preset) {
            RangePreset.TODAY -> today to today
            RangePreset.LAST_3_DAYS -> today.minusDays(2) to today
            RangePreset.LAST_7_DAYS -> today.minusDays(6) to today
            RangePreset.CUSTOM -> {
                val s = _state.value.rangeStart.coerceAtMost(today)
                val e = _state.value.rangeEnd.coerceAtMost(today)
                if (e.isBefore(s)) e to e else s to e
            }
        }
        _state.update { it.copy(rangeStart = start, rangeEnd = end, rangePreset = preset) }
        refresh()
    }

    /** 自定义起止日期（含首尾）；最长 MAX_RANGE_DAYS 天，不允许未来日期。 */
    fun setCustomRange(startInclusive: LocalDate, endInclusive: LocalDate) {
        val today = LocalDate.now()
        var s = startInclusive.coerceAtMost(today)
        var e = endInclusive.coerceAtMost(today)
        if (e.isBefore(s)) {
            val tmp = s; s = e; e = tmp
        }
        val span = ChronoUnit.DAYS.between(s, e).toInt() + 1
        if (span > MAX_RANGE_DAYS) {
            setMessage("最大支持 $MAX_RANGE_DAYS 天范围")
            return
        }
        _state.update { it.copy(rangeStart = s, rangeEnd = e, rangePreset = RangePreset.CUSTOM) }
        refresh()
    }

    /** Activity onResume：刷新并自动开始采集（已完成引导且未暂停）。 */
    fun onResume() {
        // 回到前台时清掉今天的 UsageStats 缓存，确保授权变化/新数据能及时反映。
        synchronized(usageCacheLock) { usageCache.clear() }
        refresh()
        maybeAutoStart()
    }

    private fun maybeAutoStart() {
        if (!prefs.onboardingSeen || prefs.paused) return
        val app = getApplication<Application>()
        if (PermissionUtils.hasUsageAccess(app) && !CollectorService.running) {
            CollectorService.start(app)
        }
    }

    fun acknowledgeOnboarding() {
        prefs.onboardingSeen = true
        refresh()
        maybeAutoStart()
    }

    fun toggleCollection() {
        val app = getApplication<Application>()
        if (prefs.paused) {
            if (!PermissionUtils.hasUsageAccess(app)) {
                setMessage("请先开启「使用情况访问」权限")
                return
            }
            prefs.paused = false
            CollectorService.start(app)
        } else {
            prefs.paused = true
            CollectorService.stop(app, paused = true)
        }
        refresh()
    }

    fun setRetention(days: Int) {
        prefs.retentionDays = days
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                if (ProTemplate.isEnabled(proStore.load(), "processor.retention")) {
                    val now = System.currentTimeMillis()
                    repo.cleanup(now, prefs.retentionDays)
                    repo.recordCleanupAt(now)
                    prefs.lastCleanupAt = now
                }
            }
            refresh()
        }
    }

    fun addExclusion(pkg: String) {
        val p = pkg.trim()
        if (p.isEmpty()) return
        mutationEpoch.incrementAndGet()
        // 内置项曾被取消则重新启用；其余加入自定义排除。
        prefs.addExclusion(p)
        synchronized(usageCacheLock) { usageCache.clear() }
        // 先立即反映到 UI（图标网格点击要即时切换），再异步刷新汇总。
        _state.update {
            it.copy(
                excludedPackages = prefs.excludedPackages(),
                extraExclusions = prefs.extraExclusions,
                cancelledBuiltins = prefs.cancelledBuiltins,
            )
        }
        refresh()
    }

    fun removeExclusion(pkg: String) {
        val p = pkg.trim()
        if (p.isEmpty()) return
        mutationEpoch.incrementAndGet()
        // 内置项取消后记入 cancelledBuiltins，仍可在列表里看到并点击加回。
        prefs.removeExclusion(p)
        synchronized(usageCacheLock) { usageCache.clear() }
        _state.update {
            it.copy(
                excludedPackages = prefs.excludedPackages(),
                extraExclusions = prefs.extraExclusions,
                cancelledBuiltins = prefs.cancelledBuiltins,
            )
        }
        refresh()
    }

    /** 图标网格点击切换：当前生效则移除，否则加入。 */
    fun toggleExclusion(pkg: String) {
        val p = pkg.trim()
        if (p.isEmpty()) return
        if (p in prefs.excludedPackages()) removeExclusion(p) else addExclusion(p)
    }

    /** 首次打开排除列表选择器时记录说明已展示。 */
    fun markExclusionPickerSeen() {
        uiPrefs.edit().putBoolean(KEY_PICKER_NOTICE_SEEN, true).apply()
        _state.update { it.copy(exclusionPickerSeen = true) }
    }

    // ---------- v0.3.0 BUG-003：实证对照与系统修正记录 ----------

    /** 保存手动输入的厂商「屏幕使用时间」分钟数（作用于当前选中的单日）。 */
    fun saveSystemMinutes(minutes: Long) {
        val snap = _state.value
        if (!snap.isSingleDay) {
            setMessage("系统数字仅支持按单日保存")
            return
        }
        val day = snap.rangeEnd
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repo.setSystemMinutes(day, minutes)
            }
            setMessage("已保存系统数字")
            refresh()
        }
    }

    fun clearSystemMinutes() {
        val snap = _state.value
        if (!snap.isSingleDay) return
        val day = snap.rangeEnd
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repo.setSystemMinutes(day, null)
            }
            refresh()
        }
    }

    /**
     * 用系统 UsageStats（总量 + 分应用前台）覆盖当前单日的前台统计：
     * 写入独立 corrections 表，不改 raw_events / sessions；调用前界面必须已弹确认框。
     */
    fun applySystemCorrection() {
        val snap = _state.value
        if (!snap.isSingleDay) {
            setMessage("系统修正仅支持单日范围")
            return
        }
        val day = snap.rangeEnd
        val raw = snap.rawSummary
        val systemTotal = snap.usageStatsMs
        if (raw == null) {
            setMessage("暂无可修正的实测数据")
            return
        }
        if (systemTotal <= 0L) {
            setMessage("系统 UsageStats 暂无可修正数据（可能未授权或该日无记录）")
            return
        }
        val now = System.currentTimeMillis()
        val rawFg = raw.appSummaries.associate { it.pkg to it.foregroundMs }
        val pkgs = rawFg.keys + snap.systemApps.keys
        val records = LinkedHashMap<String, CorrectionRecord>()
        records[""] = CorrectionRecord("", systemTotal, raw.foregroundMs, now)
        for (pkg in pkgs) {
            records[pkg] = CorrectionRecord(
                pkg = pkg,
                systemMs = snap.systemApps[pkg] ?: 0L,
                originalMs = rawFg[pkg] ?: 0L,
                confirmedAt = now,
            )
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repo.replaceCorrections(day, records)
            }
            setMessage("已按系统 UsageStats 修正 $day")
            refresh()
        }
    }

    /** 清除当前单日的系统修正记录，恢复为原始实测。 */
    fun clearSystemCorrection() {
        val snap = _state.value
        if (!snap.isSingleDay) return
        val day = snap.rangeEnd
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repo.clearCorrections(day)
            }
            setMessage("已恢复原始实测")
            refresh()
        }
    }

    fun clearAllData() {
        mutationEpoch.incrementAndGet()
        // 先发重置信号拦截在途 tick/onDestroy 写入，再执行数据库清空。
        CollectorState.requestReset()
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.clearAll() }
            synchronized(usageCacheLock) { usageCache.clear() }
            setMessage("已清空本机全部数据")
            refresh()
        }
    }

    fun export(format: String) {
        viewModelScope.launch {
            val msg = withContext(Dispatchers.IO) {
                runCatching {
                    val excluded = prefs.excludedPackages().toSet()
                    val open = CollectorState.openSessions.value
                    if (format == "JSON") repo.exportJson(7, excluded, open) else repo.exportCsv(7, excluded, open)
                }.getOrElse { "导出失败：${it.message}" }
            }
            setMessage(msg)
        }
    }

    // ---------- v0.3.1 标签体系 ----------

    /** 修改某个 App 的标签；只更新标签映射，历史统计按当前映射实时汇总。 */
    fun setAppTag(pkg: String, tagId: String) {
        mutationEpoch.incrementAndGet()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { repo.setAppTag(pkg, tagId) }
            if (result.isFailure) {
                setMessage(result.exceptionOrNull()?.message ?: "修改标签失败")
            } else {
                reloadTagsOnly()
            }
        }
    }

    fun addCustomTag(name: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { repo.addCustomTag(name) }
            if (result.isFailure) {
                setMessage(result.exceptionOrNull()?.message ?: "新建标签失败")
            } else {
                reloadTagsOnly()
            }
        }
    }

    fun renameCustomTag(id: String, name: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { repo.renameCustomTag(id, name) }
            if (result.isFailure) {
                setMessage(result.exceptionOrNull()?.message ?: "改名失败")
            } else {
                reloadTagsOnly()
            }
        }
    }

    fun deleteCustomTag(id: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { repo.deleteCustomTag(id) }
            if (result.isFailure) {
                setMessage(result.exceptionOrNull()?.message ?: "删除标签失败")
            } else {
                reloadTagsOnly()
            }
        }
    }

    /** 标签变更后只重读标签映射，并复用当前 summary 重算 tagStats，不重新查用量。 */
    private fun reloadTagsOnly() {
        viewModelScope.launch {
            val data = withContext(Dispatchers.IO) {
                val tags = repo.tags()
                val links = repo.appTagLinks()
                tags to links
            }
            _state.update { old ->
                val stats = old.summary?.let { s ->
                    TagAggregation.aggregate(s, data.first, data.second)
                } ?: emptyList()
                old.copy(tags = data.first, appTagLinks = data.second, tagStats = stats)
            }
        }
    }

    /** v0.3.1 AI 导出：按指定范围与格式生成 JSON / CSV 聚合摘要。 */
    fun exportAi(startInclusive: LocalDate, endInclusive: LocalDate, format: AiExportFormat) {
        viewModelScope.launch {
            val msg = withContext(Dispatchers.IO) {
                runCatching {
                    val excluded = prefs.excludedPackages().toSet()
                    val open = CollectorState.openSessions.value
                    repo.exportAi(startInclusive, endInclusive, format, excluded, open)
                }.getOrElse { "导出失败：${it.message}" }
            }
            setMessage(msg)
        }
    }

    fun setProMode(enabled: Boolean) {
        mutationEpoch.incrementAndGet()
        prefs.proMode = enabled
        refresh()
    }

    /** v0.3.0 REQ-009：配置页保存后调用，立即把模块开关同步到首页/设置页。 */
    fun onProConfigChanged() {
        mutationEpoch.incrementAndGet()
        _state.update { it.copy(proSettings = proStore.load()) }
        refresh()
    }

    fun recognizeScreenshot(uri: Uri) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val minutes = withContext(Dispatchers.IO) { Ocr.ocrMinutes(app, uri) }
            if (minutes != null) {
                _state.update { it.copy(pendingSystemMinutes = minutes) }
                setMessage("识别到 ${minutes} 分钟，请核对后点「保存」")
            } else {
                setMessage("未识别到使用时长数字，请换个截图或手动输入")
            }
        }
    }

    fun consumePendingSystemMinutes() {
        _state.update { it.copy(pendingSystemMinutes = null) }
    }

    fun checkUpdate() {
        if (!checkUpdateRunning.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { Updater.latestRelease() }
                _state.update { it.copy(updateMessage = result) }
            } finally {
                checkUpdateRunning.set(false)
            }
        }
    }

    fun clearUpdateMessage() {
        _state.update { it.copy(updateMessage = null) }
    }

    fun setMessage(msg: String) {
        _state.update { it.copy(message = msg) }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    private companion object {
        const val KEY_PICKER_NOTICE_SEEN = "exclusion_picker_notice_seen"
        const val STARTUP_CLEANUP_INTERVAL_MS = 6 * 3_600_000L
    }
}
