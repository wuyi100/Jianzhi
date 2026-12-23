package com.wuyi.jianzhi

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wuyi.jianzhi.core.collect.CollectorService
import com.wuyi.jianzhi.core.collect.CollectorState
import com.wuyi.jianzhi.core.collect.PermissionStatus
import com.wuyi.jianzhi.core.collect.PermissionUtils
import com.wuyi.jianzhi.core.collect.UsageCalc
import com.wuyi.jianzhi.core.data.AppPrefs
import com.wuyi.jianzhi.core.data.JianzhiRepository
import com.wuyi.jianzhi.core.engine.DaySummary
import com.wuyi.jianzhi.util.Ocr
import com.wuyi.jianzhi.util.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean

data class UiState(
    val day: LocalDate = LocalDate.now(),
    val summary: DaySummary? = null,
    val systemMinutes: Long? = null,
    val usageStatsMs: Long = 0L,
    val paused: Boolean = false,
    val retentionDays: Int = 30,
    val extraExclusions: Set<String> = emptySet(),
    val permissions: PermissionStatus = PermissionStatus(),
    val onboardingSeen: Boolean = false,
    val serviceRunning: Boolean = false,
    val proMode: Boolean = false,
    val pendingSystemMinutes: Long? = null,
    val message: String? = null,
    val updateMessage: String? = null,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = AppPrefs(app)
    private val repo = JianzhiRepository(app)
    private val usageToday = AtomicBoolean(false)
    private var usageDay: LocalDate? = null
    private var usageDayMs: Long = 0L

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    private var refreshJob: Job? = null

    init {
        viewModelScope.launch {
            CollectorState.openSessions.collect { refresh() }
        }
        refresh()
    }

    private fun todayStart(): Long =
        LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /**
     * 刷新界面数据。UsageStats 自算比较耗时，每天只在首次刷新或用户手动刷新时计算一次。
     */
    fun refresh() {
        val app = getApplication<Application>()
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val today = LocalDate.now()
            val open = CollectorState.openSessions.value
            val excluded = prefs.excludedPackages()
            val computeUsage = usageDay != today || usageToday.compareAndSet(false, true)
            val result = withContext(Dispatchers.IO) {
                val summary = repo.summary(today, excluded, open)
                val sys = repo.systemMinutes(today)
                val usageMs = if (computeUsage) {
                    val start = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    UsageCalc.selfCalculated(app, start, start + 86_400_000L, excluded)
                } else {
                    usageDayMs
                }
                Triple(summary, sys, usageMs)
            }
            if (computeUsage) {
                usageDay = today
                usageDayMs = result.third
            }
            _state.update { old ->
                old.copy(
                    day = today,
                    summary = result.first,
                    systemMinutes = result.second,
                    usageStatsMs = result.third,
                    paused = prefs.paused,
                    retentionDays = prefs.retentionDays,
                    extraExclusions = prefs.extraExclusions,
                    permissions = PermissionUtils.status(app),
                    onboardingSeen = prefs.onboardingSeen,
                    serviceRunning = CollectorService.running,
                    proMode = prefs.proMode,
                )
            }
        }
    }

    /** Activity onResume：刷新并自动开始采集（已完成引导且未暂停）。 */
    fun onResume() {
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
            CollectorService.stop(app)
        }
        refresh()
    }

    fun setRetention(days: Int) {
        prefs.retentionDays = days
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
            repo.cleanup(System.currentTimeMillis(), days)
                prefs.lastCleanupAt = System.currentTimeMillis()
            }
            refresh()
        }
    }

    fun addExclusion(pkg: String) {
        val p = pkg.trim()
        if (p.isEmpty()) return
        prefs.extraExclusions = prefs.extraExclusions + p
        refresh()
    }

    fun removeExclusion(pkg: String) {
        prefs.extraExclusions = prefs.extraExclusions - pkg
        refresh()
    }

    fun saveSystemMinutes(minutes: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repo.setSystemMinutes(LocalDate.now(), minutes)
            }
            setMessage("已保存系统数字")
            refresh()
        }
    }

    fun clearSystemMinutes() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repo.setSystemMinutes(LocalDate.now(), null)
            }
            refresh()
        }
    }

    fun clearAllData() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.clearAll() }
            setMessage("已清空本机全部数据")
            refresh()
        }
    }

    fun export(format: String) {
        viewModelScope.launch {
            val msg = withContext(Dispatchers.IO) {
                runCatching {
                    val excluded = prefs.excludedPackages()
                    val open = CollectorState.openSessions.value
                    if (format == "JSON") repo.exportJson(7, excluded, open) else repo.exportCsv(7, excluded, open)
                }.getOrElse { "导出失败：${it.message}" }
            }
            setMessage(msg)
        }
    }

    fun setProMode(enabled: Boolean) {
        prefs.proMode = enabled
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
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { Updater.latestRelease() }
            _state.update { it.copy(updateMessage = result) }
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
}
