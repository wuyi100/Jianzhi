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
import com.wuyi.jianzhi.core.data.CollectorMeta
import com.wuyi.jianzhi.core.data.JianzhiRepository
import com.wuyi.jianzhi.core.data.ProRuntimeConfig
import com.wuyi.jianzhi.core.engine.AudioMachine
import com.wuyi.jianzhi.core.engine.AudioState
import com.wuyi.jianzhi.core.engine.RawEvent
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
 * 常驻前台服务：每 2 秒轮询一次事件与媒体状态，把闭合的时间段与游标同事务写入本地 SQLite collector_meta。
 * 停止或暂停时会 flush 当前未闭合段并重置状态机；下次启动按最近事件无损回放。
 */
class CollectorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** 仅保护内存状态快照，绝不跨 IPC 或 SQLite I/O 持有，防止主线程 onDestroy ANR。 */
    private val stateLock = Any()

    private lateinit var prefs: AppPrefs
    private lateinit var repo: JianzhiRepository
    private lateinit var usage: UsageCollector
    private lateinit var media: MediaCollector
    private lateinit var proConfig: ProRuntimeConfig

    private var machine = TimelineMachine()
    private var audio = AudioMachine()
    private var lastEventTs = 0L
    private var freshStartFlag = true
    private var lastCleanupAt = 0L
    private var lastPersistedMeta: CollectorMeta? = null
    private var lastResetEpoch = 0L
    /** 缓存 lastEventTs 同毫秒已见事件，避免 queryEvents 闭区间反复空开写事务，同时不漏同毫秒兄弟事件。 */
    private var trailingBoundaryEvents: Set<RawEvent> = emptySet()

    private var loopJob: Job? = null
    private val startedFlag = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile
    private var stopping = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = AppPrefs(this)
        repo = JianzhiRepository.getInstance(this)
        usage = UsageCollector(this)
        media = MediaCollector(this)
        proConfig = ProRuntimeConfig(this)
        lastResetEpoch = CollectorState.currentResetEpoch
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        stopping = false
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
        val now = System.currentTimeMillis()
        val meta = repo.readCollectorMeta(legacyPrefs = prefs)
        var nextMachine: TimelineMachine
        var nextAudio: AudioMachine
        var nextLastTs = meta.lastEventTs
        var nextFresh = meta.freshStart
        var nextCleanupAt = meta.lastCleanupAt
        var nextTrailing: Set<RawEvent> = emptySet()

        // 时钟回拨保护：避免 lastEventTs > now 导致 queryEvents 长期空返回。
        val clockRolledBack = nextLastTs > now
        if (clockRolledBack) {
            nextLastTs = now
        }

        if (!usageActive()) {
            // 关闭 UsageStats / 时间轴处理时保留 freshStart，待重新开启时能正确重建状态。
            nextMachine = TimelineMachine()
            nextAudio = if (mediaActive()) AudioMachine(AudioState.decode(meta.audioState)) else AudioMachine()
            nextAudio.rebase(now)
            nextLastTs = now
            val saved = CollectorMeta(
                timelineState = nextMachine.state.encode(),
                audioState = nextAudio.state.encode(),
                lastEventTs = nextLastTs,
                freshStart = nextFresh,
                lastCleanupAt = nextCleanupAt,
                migratedFromSp = true,
            )
            repo.saveCollectorMeta(saved)
            lastPersistedMeta = saved
        } else if (nextFresh || clockRolledBack) {
            // 首次安装 / 暂停后恢复 / 清空后重启 / 时钟回拨：dry-run 回放最近 24h 恢复当前状态（不写库）。
            val temp = TimelineMachine()
            val events = usage.pollEvents(now - REBUILD_WINDOW_MS, now)
            for (e in events) temp.onEvent(e)
            temp.rebase(now)
            nextMachine = temp
            nextAudio = if (mediaActive()) AudioMachine() else AudioMachine()
            nextAudio.rebase(now)
            nextLastTs = if (events.isNotEmpty()) maxOf(now, events.maxOf { it.ts }) else now
            nextFresh = false
            nextTrailing = events.filter { it.ts == nextLastTs }.toSet()
            val saved = CollectorMeta(
                timelineState = nextMachine.state.encode(),
                audioState = nextAudio.state.encode(),
                lastEventTs = nextLastTs,
                freshStart = false,
                lastCleanupAt = nextCleanupAt,
                migratedFromSp = true,
            )
            repo.saveCollectorMeta(saved)
            lastPersistedMeta = saved
        } else {
            // 非暂停状态下重启（v0.2.2 BUG-001 修复）：
            // 若停摆超过 24h，绝不把 24h 事件喂给超过 24h 前的旧状态，防止拼出虚假超大段。
            val gapTooLarge = nextLastTs <= 0L || (now - nextLastTs > REBUILD_WINDOW_MS)
            nextAudio = if (mediaActive()) AudioMachine(AudioState.decode(meta.audioState)) else AudioMachine()
            nextAudio.rebase(now)
            if (gapTooLarge) {
                val temp = TimelineMachine()
                val events = usage.pollEvents(now - REBUILD_WINDOW_MS, now)
                for (e in events) temp.onEvent(e)
                temp.rebase(now)
                nextMachine = temp
                nextLastTs = if (events.isNotEmpty()) maxOf(now, events.maxOf { it.ts }) else now
                nextTrailing = events.filter { it.ts == nextLastTs }.toSet()
                nextFresh = false
                val saved = CollectorMeta(
                    timelineState = nextMachine.state.encode(),
                    audioState = nextAudio.state.encode(),
                    lastEventTs = nextLastTs,
                    freshStart = false,
                    lastCleanupAt = nextCleanupAt,
                    migratedFromSp = true,
                )
                repo.saveCollectorMeta(saved)
                lastPersistedMeta = saved
            } else {
                nextMachine = TimelineMachine(TimelineState.decode(meta.timelineState))
                val events = usage.pollEvents(nextLastTs, now)
                if (events.isNotEmpty()) {
                    // 单事务原子提交：raw_events 去重 + 闭合 sessions + collector_meta 游标。
                    val saved = repo.commitUsageBatch(
                        events = events,
                        machine = nextMachine,
                        fallbackCursorTs = nextLastTs,
                        audioState = nextAudio.state.encode(),
                        audioClosed = emptyList(),
                        freshStart = false,
                        lastCleanupAt = nextCleanupAt,
                    )
                    nextMachine = TimelineMachine(TimelineState.decode(saved.timelineState))
                    nextLastTs = saved.lastEventTs
                    nextFresh = false
                    nextTrailing = events.filter { it.ts == nextLastTs }.toSet()
                    lastPersistedMeta = saved
                } else {
                    nextMachine.rebase(now)
                    nextFresh = false
                    val saved = CollectorMeta(
                        timelineState = nextMachine.state.encode(),
                        audioState = nextAudio.state.encode(),
                        lastEventTs = nextLastTs,
                        freshStart = false,
                        lastCleanupAt = nextCleanupAt,
                        migratedFromSp = true,
                    )
                    repo.saveCollectorMeta(saved)
                    lastPersistedMeta = saved
                }
            }
        }

        synchronized(stateLock) {
            machine = nextMachine
            audio = nextAudio
            lastEventTs = nextLastTs
            freshStartFlag = nextFresh
            lastCleanupAt = nextCleanupAt
            trailingBoundaryEvents = nextTrailing
            lastResetEpoch = CollectorState.currentResetEpoch
        }
    }

    private suspend fun runLoop() {
        while (currentCoroutineContext().isActive && !stopping) {
            try {
                tick()
            } catch (e: Exception) {
                Log.w(TAG, "tick failed", e)
            }
            delay(TICK_MS)
        }
    }

    private fun tick() {
        if (stopping) return
        val now = System.currentTimeMillis()

        // 检测用户是否在运行时执行了清空数据：立即丢弃旧内存状态，防止清空前未闭合段随后写回。
        val currentEpoch = CollectorState.currentResetEpoch
        if (currentEpoch != lastResetEpoch) {
            val freshMeta = CollectorMeta(
                timelineState = TimelineState().encode(),
                audioState = AudioState().encode(),
                lastEventTs = now,
                freshStart = false,
                lastCleanupAt = 0L,
                migratedFromSp = true,
            )
            synchronized(stateLock) {
                machine = TimelineMachine()
                audio = AudioMachine()
                lastEventTs = now
                freshStartFlag = false
                lastCleanupAt = 0L
                trailingBoundaryEvents = emptySet()
                lastResetEpoch = currentEpoch
                lastPersistedMeta = freshMeta
            }
            repo.saveCollectorMeta(freshMeta)
            CollectorState.clearOpen()
            return
        }

        val curCursor: Long
        val curTrailing: Set<RawEvent>
        val curCleanupAt: Long
        val curFresh: Boolean
        synchronized(stateLock) {
            if (lastEventTs > now) {
                // 运行期时钟回拨：重置游标避免卡死。
                lastEventTs = now
                machine.rebase(now)
                audio.rebase(now)
                trailingBoundaryEvents = emptySet()
            }
            curCursor = lastEventTs
            curTrailing = trailingBoundaryEvents
            curCleanupAt = lastCleanupAt
            curFresh = freshStartFlag
        }

        val usageOn = usageActive()
        val mediaOn = mediaActive()

        // 在 stateLock 之外执行 IPC，避免主线程 onDestroy 等待阻塞。
        val rawPolled = if (usageOn) usage.pollEvents(curCursor, now) else emptyList()
        val freshEvents = if (usageOn && rawPolled.isNotEmpty()) {
            rawPolled.filter { e -> e.ts > curCursor || (e.ts == curCursor && e !in curTrailing) }
        } else {
            emptyList()
        }
        val playingPkg = if (mediaOn) media.playingPackage() else null

        val localMachine: TimelineMachine
        val audioClosed: List<Session>
        val nextAudioState: String
        val openNow: List<Session>
        val nextTrailing: Set<RawEvent>

        synchronized(stateLock) {
            if (!usageOn) {
                machine = TimelineMachine()
                lastEventTs = now
                trailingBoundaryEvents = emptySet()
            }
            localMachine = machine
            audioClosed = if (mediaOn) {
                val fg = if (machine.state.unlocked) machine.state.fgPkg else null
                audio.sample(playingPkg, fg, now)
            } else {
                val closed = audio.flush(now)
                audio = AudioMachine()
                closed
            }
            nextAudioState = audio.state.encode()
            nextTrailing = if (freshEvents.isNotEmpty()) {
                val maxTs = maxOf(curCursor, freshEvents.maxOf { it.ts })
                if (maxTs == curCursor) curTrailing + freshEvents else freshEvents.filter { it.ts == maxTs }.toSet()
            } else {
                curTrailing
            }
            openNow = machine.openSessions(now) + audio.openSessions(now)
        }

        if (stopping) return
        if (freshEvents.isNotEmpty() || audioClosed.isNotEmpty()) {
            // 单事务提交新事件、闭合段、与 collector_meta，零重复且无 SP/SQLite 状态撕裂。
            val saved = repo.commitUsageBatch(
                events = freshEvents,
                machine = localMachine,
                fallbackCursorTs = if (usageOn) curCursor else now,
                audioState = nextAudioState,
                audioClosed = audioClosed,
                freshStart = curFresh,
                lastCleanupAt = curCleanupAt,
            )
            val updatedMachine = TimelineMachine(TimelineState.decode(saved.timelineState))
            synchronized(stateLock) {
                machine = updatedMachine
                lastEventTs = saved.lastEventTs
                trailingBoundaryEvents = nextTrailing
                lastPersistedMeta = saved
            }
            CollectorState.updateOpen(synchronized(stateLock) { updatedMachine.openSessions(now) + audio.openSessions(now) })
        } else {
            val candidate = CollectorMeta(
                timelineState = localMachine.state.encode(),
                audioState = nextAudioState,
                lastEventTs = if (usageOn) curCursor else now,
                freshStart = curFresh,
                lastCleanupAt = curCleanupAt,
                migratedFromSp = true,
            )
            // 脏检查：状态与游标零变化时跳过一切磁盘写入。
            if (candidate != lastPersistedMeta) {
                repo.saveCollectorMeta(candidate)
                lastPersistedMeta = candidate
            }
            CollectorState.updateOpen(openNow)
        }

        // processor.retention 关闭时跳过按保留策略的清理；显式清空数据仍可用。
        if (retentionActive() && now - curCleanupAt > CLEANUP_INTERVAL_MS) {
            repo.cleanup(now, prefs.retentionDays)
            val updated = lastPersistedMeta?.copy(lastCleanupAt = now) ?: CollectorMeta(
                timelineState = localMachine.state.encode(),
                audioState = nextAudioState,
                lastEventTs = if (usageOn) lastEventTs else now,
                freshStart = curFresh,
                lastCleanupAt = now,
                migratedFromSp = true,
            )
            repo.saveCollectorMeta(updated)
            synchronized(stateLock) {
                lastCleanupAt = now
                lastPersistedMeta = updated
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

    override fun onDestroy() {
        stopping = true
        loopJob?.cancel()
        val now = System.currentTimeMillis()
        val snapshotMachine: TimelineState
        val snapshotAudio: AudioState
        val snapshotLastTs: Long
        val snapshotCleanupAt: Long
        val paused = prefs.paused
        synchronized(stateLock) {
            snapshotMachine = machine.state
            snapshotAudio = audio.state
            snapshotLastTs = lastEventTs
            snapshotCleanupAt = lastCleanupAt
        }
        if (paused) {
            // 用户主动暂停：闭合当前段并重置状态机，下次恢复从 now 重新开始。
            val m = TimelineMachine(snapshotMachine)
            val a = AudioMachine(snapshotAudio)
            val closed = m.flush(now, reset = true) + a.flush(now, reset = true)
            runCatching {
                repo.storeSessions(closed)
                repo.saveCollectorMeta(
                    CollectorMeta(
                        timelineState = TimelineState().encode(),
                        audioState = AudioState().encode(),
                        lastEventTs = now,
                        freshStart = true,
                        lastCleanupAt = snapshotCleanupAt,
                        migratedFromSp = true,
                    ),
                )
            }
            prefs.freshStart = true
        } else if (snapshotLastTs > 0L) {
            // 非暂停状态下被系统销毁：保留最新状态与游标，下次启动无损回放。
            // 若 initState 尚未完成（snapshotLastTs == 0），不覆盖既有持久态。
            runCatching {
                repo.saveCollectorMeta(
                    CollectorMeta(
                        timelineState = snapshotMachine.encode(),
                        audioState = snapshotAudio.encode(),
                        lastEventTs = snapshotLastTs,
                        freshStart = false,
                        lastCleanupAt = snapshotCleanupAt,
                        migratedFromSp = true,
                    ),
                )
            }
        }
        proConfig.close()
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
