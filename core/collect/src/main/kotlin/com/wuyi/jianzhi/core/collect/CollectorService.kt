package com.wuyi.jianzhi.core.collect

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.wuyi.jianzhi.core.data.AppPrefs
import com.wuyi.jianzhi.core.data.JianzhiRepository
import com.wuyi.jianzhi.core.data.ProRuntimeConfig
import com.wuyi.jianzhi.core.engine.AudioMachine
import com.wuyi.jianzhi.core.engine.AudioState
import com.wuyi.jianzhi.core.engine.Session
import com.wuyi.jianzhi.core.engine.TimelineMachine
import com.wuyi.jianzhi.core.engine.TimelineState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 常驻前台服务：每 2 秒轮询一次事件与媒体状态，把闭合的时间段写入本地库。
 * 停止或暂停时会 flush 当前未闭合段并重置状态机；下次启动用最近 24h 事件 dry-run 重建前台/屏幕状态。
 */
class CollectorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()

    private lateinit var prefs: AppPrefs
    private lateinit var repo: JianzhiRepository
    private lateinit var usage: UsageCollector
    private lateinit var media: MediaCollector
    private lateinit var proConfig: ProRuntimeConfig

    private var machine = TimelineMachine()
    private var audio = AudioMachine()
    private var lastEventTs = 0L
    private var loopJob: Job? = null
    private val startedFlag = java.util.concurrent.atomic.AtomicBoolean(false)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = AppPrefs(this)
        repo = JianzhiRepository(this)
        usage = UsageCollector(this)
        media = MediaCollector(this)
        proConfig = ProRuntimeConfig(this)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, buildNotification())
        running = true
        if (startedFlag.compareAndSet(false, true)) {
            loopJob = scope.launch {
                initState()
                runLoop()
            }
        }
        return START_STICKY
    }

    private fun initState() {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            // v0.3.0 REQ-009：数据源/处理层模块开关真实联动。
            // source.usage_stats 或 processor.timeline 任一关闭时，停止 UsageEvents 轮询与写入。
            if (!usageActive()) {
                machine = TimelineMachine()
                audio = if (mediaActive()) AudioMachine(AudioState.decode(prefs.audioState)) else AudioMachine()
                audio.rebase(now)
                lastEventTs = now
            } else if (prefs.freshStart) {
                // 首次安装 / 用户暂停后恢复：dry-run 回放系统最近 24h 事件恢复当前状态（不写库），
                // 未闭合段从 now 重新计时，避免把暂停期间的空白算进去。
                val temp = TimelineMachine()
                val events = usage.pollEvents(now - REBUILD_WINDOW_MS, now)
                for (e in events) temp.onEvent(e)
                machine = temp
                audio = if (mediaActive()) AudioMachine() else AudioMachine()
                machine.rebase(now)
                audio.rebase(now)
                lastEventTs = now
                prefs.freshStart = false
            } else {
                // 服务被系统杀掉后重启（v0.2.2 BUG-001 修复）：
                // 从上次持久化的状态与 lastEventTs 回放缺失的 UsageEvents 并写库，
                // 不再静默丢弃后台期间的时段。音频没有历史采样，只能从 now 重新开始。
                machine = TimelineMachine(TimelineState.decode(prefs.timelineState))
                audio = if (mediaActive()) AudioMachine(AudioState.decode(prefs.audioState)) else AudioMachine()
                val savedLast = prefs.lastEventTs
                val from = if (savedLast > 0L && now - savedLast <= REBUILD_WINDOW_MS) {
                    savedLast
                } else {
                    now - REBUILD_WINDOW_MS
                }
                val events = usage.pollEvents(from, now)
                if (events.isNotEmpty() && savedLast > 0L) {
                    repo.ingest(events)
                    val closed = ArrayList<Session>()
                    for (e in events) closed += machine.onEvent(e)
                    repo.storeSessions(closed)
                } else if (events.isEmpty()) {
                    // 读不到事件（权限被收回等）时不要把空白时段算进使用时长。
                    machine.rebase(now)
                } else if (savedLast <= 0L) {
                    // 没有可用起点时只重建当前状态，不写历史。
                    val temp = TimelineMachine()
                    for (e in events) temp.onEvent(e)
                    machine = temp
                    machine.rebase(now)
                }
                audio.rebase(now)
                lastEventTs = now
            }
            prefs.lastEventTs = lastEventTs
            prefs.freshStart = false
            persistState()
        }
    }

    private suspend fun runLoop() {
        while (currentCoroutineContext().isActive) {
            try {
                tick()
            } catch (e: Exception) {
                Log.w(TAG, "tick failed", e)
            }
            delay(TICK_MS)
        }
    }

    private fun tick() {
        synchronized(lock) {
            val now = System.currentTimeMillis()

            if (!usageActive()) {
                // 关闭 UsageStats 采集 / 时间轴处理：清空时间轴状态，窗口校正降级为无前台信息。
                machine = TimelineMachine()
                lastEventTs = now
            } else {
                val events = usage.pollEvents(lastEventTs, now)
                if (events.isNotEmpty()) {
                    repo.ingest(events)
                    val closed = ArrayList<Session>()
                    for (e in events) closed += machine.onEvent(e)
                    repo.storeSessions(closed)
                    lastEventTs = maxOf(lastEventTs, events.maxOf { it.ts })
                }
            }

            val audioClosed = if (mediaActive()) {
                val playing = media.playingPackage()
                val fg = if (machine.state.unlocked) machine.state.fgPkg else null
                audio.sample(playing, fg, now)
            } else {
                // 关闭媒体采集：结束未闭合音频段，重置音频状态机。
                val closed = audio.flush(now)
                audio = AudioMachine()
                closed
            }
            repo.storeSessions(audioClosed)

            CollectorState.updateOpen(machine.openSessions(now) + audio.openSessions(now))
            persistState()

            // processor.retention 关闭时跳过按保留策略的清理；显式清空数据仍可用。
            if (retentionActive() && now - prefs.lastCleanupAt > CLEANUP_INTERVAL_MS) {
                repo.cleanup(now, prefs.retentionDays)
                prefs.lastCleanupAt = now
            }
        }
    }

    private fun usageActive(): Boolean =
        proConfig.isModuleEnabled("source.usage_stats") &&
            proConfig.isModuleEnabled("processor.timeline")

    private fun mediaActive(): Boolean =
        proConfig.isModuleEnabled("source.media_session")

    private fun retentionActive(): Boolean =
        proConfig.isModuleEnabled("processor.retention")

    private fun persistState() {
        prefs.timelineState = machine.state.encode()
        prefs.audioState = audio.state.encode()
        prefs.lastEventTs = lastEventTs
    }

    override fun onDestroy() {
        loopJob?.cancel()
        synchronized(lock) {
            val now = System.currentTimeMillis()
            if (prefs.paused) {
                // 用户主动暂停：闭合当前段并重置，下次恢复从 now 重新开始。
                val closed = machine.flush(now, reset = true) + audio.flush(now, reset = true)
                repo.storeSessions(closed)
                prefs.timelineState = TimelineState().encode()
                prefs.audioState = AudioState().encode()
                prefs.lastEventTs = now
                prefs.freshStart = true
            } else {
                // 非暂停状态下被系统销毁：保留状态机和 lastEventTs，下次启动回放缺失事件。
                persistState()
                prefs.freshStart = false
            }
        }
        CollectorState.clearOpen()
        running = false
        startedFlag.set(false)
        scope.cancel()
        super.onDestroy()
    }

    // ---------- 通知 ----------

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID, "使用时长记录服务", NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "常驻通知：简知正在本机记录使用时长"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
            ?: Intent().setClassName(packageName, "$packageName.MainActivity")
        val pi = PendingIntent.getActivity(
            this, 0, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_jianzhi)
            .setContentTitle("简知正在记录")
            .setContentText("使用时长仅保存在本机，不上传")
            .setOngoing(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val TAG = "CollectorService"
        private const val CHANNEL_ID = "jianzhi_collector"
        private const val NOTIFICATION_ID = 1001
        private const val TICK_MS = 2_000L
        private const val REBUILD_WINDOW_MS = 24 * 3_600_000L
        private const val CLEANUP_INTERVAL_MS = 6 * 3_600_000L
        const val ACTION_STOP = "com.wuyi.jianzhi.action.STOP_COLLECT"

        @Volatile
        var running: Boolean = false
            internal set

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, CollectorService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "start failed", e)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CollectorService::class.java))
        }
    }
}
