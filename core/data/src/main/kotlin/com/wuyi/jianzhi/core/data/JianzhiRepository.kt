package com.wuyi.jianzhi.core.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Environment
import android.provider.MediaStore
import com.wuyi.jianzhi.core.engine.Aggregation
import com.wuyi.jianzhi.core.engine.AiExportApp
import com.wuyi.jianzhi.core.engine.AiExportCorrection
import com.wuyi.jianzhi.core.engine.AiExportCsv
import com.wuyi.jianzhi.core.engine.AiExportPayload
import com.wuyi.jianzhi.core.engine.BuiltinTags
import com.wuyi.jianzhi.core.engine.CorrectionRecord
import com.wuyi.jianzhi.core.engine.DaySummary
import com.wuyi.jianzhi.core.engine.EventType
import com.wuyi.jianzhi.core.engine.RawEvent
import com.wuyi.jianzhi.core.engine.Retention
import com.wuyi.jianzhi.core.engine.Session
import com.wuyi.jianzhi.core.engine.SessionKind
import com.wuyi.jianzhi.core.engine.Tag
import com.wuyi.jianzhi.core.engine.TagAggregation
import com.wuyi.jianzhi.core.engine.TagResolver
import com.wuyi.jianzhi.core.engine.TagShare
import com.wuyi.jianzhi.core.engine.TimeFormat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale
import java.util.UUID

/** v0.3.1 AI 导出格式（默认 JSON；可选 CSV / 两份）。 */
enum class AiExportFormat(val label: String) {
    JSON("JSON"),
    CSV("CSV"),
    BOTH("JSON + CSV"),
}

/** 采集游标与状态机快照，保存在 SQLite 单行 collector_meta 表中，与 raw_events / sessions 同事务提交。 */
data class CollectorMeta(
    val timelineState: String = "",
    val audioState: String = "",
    val lastEventTs: Long = 0L,
    val freshStart: Boolean = true,
    val lastCleanupAt: Long = 0L,
    val migratedFromSp: Boolean = false,
)

/** 单日汇总与原始汇总、修正记录的一次性读取结果（避免重复扫表）。 */
data class DaySummaryPair(
    val raw: DaySummary,
    val effective: DaySummary,
    val corrections: Map<String, CorrectionRecord>,
)

/** 多日汇总的一次性读取结果（同时提供修正前与修正后口径）。 */
data class RangeSummaryPair(
    val raw: DaySummary,
    val effective: DaySummary,
)

class DbHelper private constructor(context: Context) : SQLiteOpenHelper(context.applicationContext, "jianzhi.db", null, 5) {
    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        runCatching {
            db.rawQuery("PRAGMA busy_timeout = 5000", null).use { it.moveToFirst() }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE raw_events(
                _id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts INTEGER NOT NULL,
                type TEXT NOT NULL,
                pkg TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL("CREATE UNIQUE INDEX idx_raw_unique ON raw_events(ts, type, pkg)")
        db.execSQL("CREATE INDEX idx_raw_ts ON raw_events(ts)")
        db.execSQL(
            """
            CREATE TABLE sessions(
                _id INTEGER PRIMARY KEY AUTOINCREMENT,
                kind TEXT NOT NULL,
                pkg TEXT NOT NULL DEFAULT '',
                start INTEGER NOT NULL,
                end INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_sessions_range ON sessions(start, end)")
        db.execSQL(
            """
            CREATE TABLE system_numbers(
                day TEXT PRIMARY KEY,
                minutes INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(CREATE_SESSION_AGG)
        db.execSQL(CREATE_CORRECTIONS)
        db.execSQL(CREATE_TAGS)
        db.execSQL(CREATE_APP_TAG_LINKS)
        db.execSQL(CREATE_APP_TAG_INDEX)
        db.execSQL(CREATE_COLLECTOR_META)
        seedBuiltinTags(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL(CREATE_SESSION_AGG)
        if (oldVersion < 3) db.execSQL(CREATE_CORRECTIONS)
        if (oldVersion < 4) {
            db.execSQL(CREATE_TAGS)
            db.execSQL(CREATE_APP_TAG_LINKS)
            db.execSQL(CREATE_APP_TAG_INDEX)
            seedBuiltinTags(db)
        }
        if (oldVersion < 5) {
            db.execSQL(CREATE_COLLECTOR_META)
        }
    }

    companion object {
        @Volatile
        private var instance: DbHelper? = null

        fun getInstance(context: Context): DbHelper =
            instance ?: synchronized(this) {
                instance ?: DbHelper(context.applicationContext).also { instance = it }
            }

        const val CREATE_COLLECTOR_META =
            "CREATE TABLE IF NOT EXISTS collector_meta(" +
                "id INTEGER PRIMARY KEY CHECK(id = 1), " +
                "timeline_state TEXT NOT NULL DEFAULT '', " +
                "audio_state TEXT NOT NULL DEFAULT '', " +
                "last_event_ts INTEGER NOT NULL DEFAULT 0, " +
                "fresh_start INTEGER NOT NULL DEFAULT 1, " +
                "last_cleanup_at INTEGER NOT NULL DEFAULT 0, " +
                "migrated_from_sp INTEGER NOT NULL DEFAULT 0)"
        const val CREATE_SESSION_AGG =
            "CREATE TABLE IF NOT EXISTS session_agg(" +
                "hour_start INTEGER NOT NULL, " +
                "kind TEXT NOT NULL, " +
                "pkg TEXT NOT NULL DEFAULT '', " +
                "ms INTEGER NOT NULL, " +
                "PRIMARY KEY(hour_start, kind, pkg))"

        const val CREATE_CORRECTIONS =
            "CREATE TABLE IF NOT EXISTS corrections(" +
                "day TEXT NOT NULL, " +
                "pkg TEXT NOT NULL DEFAULT '', " +
                "system_ms INTEGER NOT NULL, " +
                "original_ms INTEGER NOT NULL, " +
                "confirmed_at INTEGER NOT NULL, " +
                "PRIMARY KEY(day, pkg))"

        const val CREATE_TAGS =
            "CREATE TABLE IF NOT EXISTS tags(" +
                "id TEXT PRIMARY KEY, " +
                "name TEXT NOT NULL, " +
                "builtin INTEGER NOT NULL DEFAULT 0, " +
                "sort_order INTEGER NOT NULL DEFAULT 0, " +
                "created_at INTEGER NOT NULL)"

        const val CREATE_APP_TAG_LINKS =
            "CREATE TABLE IF NOT EXISTS app_tag_links(" +
                "pkg TEXT NOT NULL, " +
                "tag_id TEXT NOT NULL, " +
                "weight REAL NOT NULL DEFAULT 1.0, " +
                "PRIMARY KEY(pkg, tag_id))"

        const val CREATE_APP_TAG_INDEX =
            "CREATE INDEX IF NOT EXISTS idx_app_tag_links_tag ON app_tag_links(tag_id)"

        /** 内置 8 类标签种子；onCreate 与 v3→v4 迁移共用。 */
        fun seedBuiltinTags(db: SQLiteDatabase) {
            for (t in BuiltinTags.ALL) {
                val cv = ContentValues().apply {
                    put("id", t.id)
                    put("name", t.name)
                    put("builtin", 1)
                    put("sort_order", t.sortOrder)
                    put("created_at", 0L)
                }
                db.insertWithOnConflict("tags", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
            }
        }
    }
}

/**
 * 本地仓储：原始事件与区间明细按保留天数清理；超期区间先按时段聚合成 session_agg 再删明细；系统数字。
 * 进程内共享同一个 DbHelper 与锁，避免多线程/多组件并发写事务撞锁。
 */
class JianzhiRepository(context: Context) {
    private val appContext = context.applicationContext
    private val helper = DbHelper.getInstance(appContext)
    private val lock = PROCESS_LOCK

    companion object {
        private val PROCESS_LOCK = Any()
        private val RESET_EPOCH = java.util.concurrent.atomic.AtomicLong(0L)

        @Volatile
        private var instance: JianzhiRepository? = null

        fun getInstance(context: Context): JianzhiRepository =
            instance ?: synchronized(PROCESS_LOCK) {
                instance ?: JianzhiRepository(context.applicationContext).also { instance = it }
            }
    }

    val currentResetEpoch: Long get() = RESET_EPOCH.get()

    // ---------- 采集游标与原子提交（v5 collector_meta） ----------

    /**
     * 读取 collector_meta；若尚未从旧版 SharedPreferences 迁移过，则一次性原子导入并标记 migrated_from_sp = 1。
     * 旧 SP 键保持不动，避免回滚降级丢失状态。
     */
    fun readCollectorMeta(legacyPrefs: AppPrefs? = null): CollectorMeta = synchronized(lock) {
        val db = helper.writableDatabase
        val existing = queryCollectorMeta(db)
        if (existing != null && existing.migratedFromSp) return@synchronized existing
        if (existing != null && legacyPrefs == null) return@synchronized existing
        val migrated = if (legacyPrefs != null) {
            CollectorMeta(
                timelineState = legacyPrefs.timelineState,
                audioState = legacyPrefs.audioState,
                lastEventTs = legacyPrefs.lastEventTs,
                freshStart = legacyPrefs.freshStart,
                lastCleanupAt = legacyPrefs.lastCleanupAt,
                migratedFromSp = true,
            )
        } else {
            CollectorMeta(migratedFromSp = false)
        }
        writeCollectorMetaLocked(db, migrated)
        migrated
    }

    fun saveCollectorMeta(meta: CollectorMeta, expectedResetEpoch: Long? = null): Boolean = synchronized(lock) {
        if (expectedResetEpoch != null && RESET_EPOCH.get() != expectedResetEpoch) return@synchronized false
        writeCollectorMetaLocked(helper.writableDatabase, meta)
        true
    }

    /** 更新 collector_meta 中的 last_cleanup_at（供 AppViewModel 启动清理与服务共享）。 */
    fun recordCleanupAt(ts: Long) = synchronized(lock) {
        val db = helper.writableDatabase
        val existing = queryCollectorMeta(db) ?: CollectorMeta(migratedFromSp = false)
        writeCollectorMetaLocked(db, existing.copy(lastCleanupAt = ts))
    }

    /** 时钟回拨后删除晚于 now 的原始事件，避免后续重复命中 CONFLICT_IGNORE 造成空转写事务。 */
    fun deleteFutureEvents(now: Long) = synchronized(lock) {
        helper.writableDatabase.delete("raw_events", "ts > ?", arrayOf(now.toString()))
    }

    /**
     * 单事务原子提交：去重插入 raw_events → 仅将真正新插入且不倒退的事件喂给状态机 → 写闭合 sessions → 更新 collector_meta。
     * - 使用编译 SQLiteStatement INSERT OR IGNORE 区分唯一冲突(-1L)与真实磁盘/IO 异常（会抛出并回滚）；
     * - 若 expectedResetEpoch 已变更（发生 clearAll），在锁内直接放弃提交，防止清空前旧段复活。
     */
    fun commitUsageBatch(
        events: List<RawEvent>,
        machine: com.wuyi.jianzhi.core.engine.TimelineMachine,
        fallbackCursorTs: Long,
        audioState: String,
        audioClosed: List<Session>,
        freshStart: Boolean,
        lastCleanupAt: Long,
        expectedResetEpoch: Long? = null,
    ): CollectorMeta? = synchronized(lock) {
        if (expectedResetEpoch != null && RESET_EPOCH.get() != expectedResetEpoch) return@synchronized null
        val db = helper.writableDatabase
        // 在副本上推进状态机，避免 SQLite 事务回滚时污染调用方的内存状态。
        val working = com.wuyi.jianzhi.core.engine.TimelineMachine(machine.state)
        db.beginTransaction()
        try {
            var maxInsertedTs = fallbackCursorTs
            val newlyInserted = ArrayList<RawEvent>()
            if (events.isNotEmpty()) {
                val rawStmt = db.compileStatement(
                    "INSERT OR IGNORE INTO raw_events(ts, type, pkg) VALUES (?, ?, ?)"
                )
                try {
                    for (e in events) {
                        rawStmt.clearBindings()
                        rawStmt.bindLong(1, e.ts)
                        rawStmt.bindString(2, e.type.name)
                        rawStmt.bindString(3, e.pkg ?: "")
                        val row = rawStmt.executeInsert()
                        if (row != -1L) {
                            newlyInserted += e
                            if (e.ts > maxInsertedTs) maxInsertedTs = e.ts
                        }
                    }
                } finally {
                    rawStmt.close()
                }
            }
            val closed = ArrayList<Session>(audioClosed.size + 4)
            for (e in newlyInserted) {
                // 仅推进不早于当前游标的新事件，避免迟到/重放事件倒灌活状态机。
                if (e.ts >= fallbackCursorTs) {
                    closed += working.onEvent(e)
                }
            }
            closed += audioClosed
            if (closed.isNotEmpty()) {
                val sessStmt = db.compileStatement(
                    "INSERT INTO sessions(kind, pkg, start, end) VALUES (?, ?, ?, ?)"
                )
                try {
                    for (s in closed) {
                        if (s.end <= s.start) continue
                        sessStmt.clearBindings()
                        sessStmt.bindString(1, s.kind.name)
                        sessStmt.bindString(2, s.pkg ?: "")
                        sessStmt.bindLong(3, s.start)
                        sessStmt.bindLong(4, s.end)
                        sessStmt.executeInsert()
                    }
                } finally {
                    sessStmt.close()
                }
            }
            val nextMeta = CollectorMeta(
                timelineState = working.state.encode(),
                audioState = audioState,
                lastEventTs = maxInsertedTs,
                freshStart = freshStart,
                lastCleanupAt = lastCleanupAt,
                migratedFromSp = true,
            )
            writeCollectorMetaLocked(db, nextMeta)
            db.setTransactionSuccessful()
            nextMeta
        } finally {
            db.endTransaction()
        }
    }

    private fun queryCollectorMeta(db: SQLiteDatabase): CollectorMeta? =
        db.rawQuery(
            "SELECT timeline_state, audio_state, last_event_ts, fresh_start, last_cleanup_at, migrated_from_sp " +
                "FROM collector_meta WHERE id = 1",
            null
        ).use { c ->
            if (!c.moveToFirst()) return@use null
            CollectorMeta(
                timelineState = c.getString(0),
                audioState = c.getString(1),
                lastEventTs = c.getLong(2),
                freshStart = c.getInt(3) != 0,
                lastCleanupAt = c.getLong(4),
                migratedFromSp = c.getInt(5) != 0,
            )
        }

    private fun writeCollectorMetaLocked(db: SQLiteDatabase, meta: CollectorMeta) {
        val stmt = db.compileStatement(
            "INSERT OR REPLACE INTO collector_meta(" +
                "id, timeline_state, audio_state, last_event_ts, fresh_start, last_cleanup_at, migrated_from_sp" +
                ") VALUES (1, ?, ?, ?, ?, ?, ?)"
        )
        try {
            stmt.bindString(1, meta.timelineState)
            stmt.bindString(2, meta.audioState)
            stmt.bindLong(3, meta.lastEventTs)
            stmt.bindLong(4, if (meta.freshStart) 1L else 0L)
            stmt.bindLong(5, meta.lastCleanupAt)
            stmt.bindLong(6, if (meta.migratedFromSp) 1L else 0L)
            stmt.executeInsert()
        } finally {
            stmt.close()
        }
    }

    // ---------- 写入 ----------

    fun ingest(events: List<RawEvent>): Int = synchronized(lock) {
        if (events.isEmpty()) return 0
        val db = helper.writableDatabase
        db.beginTransaction()
        var inserted = 0
        try {
            for (e in events) {
                val cv = ContentValues().apply {
                    put("ts", e.ts)
                    put("type", e.type.name)
                    put("pkg", e.pkg ?: "")
                }
                val row = db.insertWithOnConflict("raw_events", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
                if (row != -1L) inserted++
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        inserted
    }

    fun storeSessions(sessions: List<Session>, expectedResetEpoch: Long? = null): Boolean = synchronized(lock) {
        if (expectedResetEpoch != null && RESET_EPOCH.get() != expectedResetEpoch) return@synchronized false
        if (sessions.isEmpty()) return@synchronized true
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val stmt = db.compileStatement(
                "INSERT INTO sessions(kind, pkg, start, end) VALUES (?, ?, ?, ?)"
            )
            try {
                for (s in sessions) {
                    if (s.end <= s.start) continue
                    stmt.clearBindings()
                    stmt.bindString(1, s.kind.name)
                    stmt.bindString(2, s.pkg ?: "")
                    stmt.bindLong(3, s.start)
                    stmt.bindLong(4, s.end)
                    stmt.executeInsert()
                }
            } finally {
                stmt.close()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        true
    }

    // ---------- 读取 ----------

    fun eventsAfter(tsInclusive: Long): List<RawEvent> = synchronized(lock) {
        val out = ArrayList<RawEvent>()
        helper.readableDatabase.rawQuery(
            "SELECT ts, type, pkg FROM raw_events WHERE ts >= ? ORDER BY ts ASC, _id ASC",
            arrayOf(tsInclusive.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val type = runCatching { EventType.valueOf(c.getString(1)) }.getOrNull() ?: continue
                out += RawEvent(c.getLong(0), type, c.getString(2).ifBlank { null })
            }
        }
        out
    }

    fun sessionsBetween(start: Long, end: Long): List<Session> = synchronized(lock) {
        val out = ArrayList<Session>()
        helper.readableDatabase.rawQuery(
            "SELECT kind, pkg, start, end FROM sessions WHERE end > ? AND start < ? ORDER BY start ASC",
            arrayOf(start.toString(), end.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val kind = runCatching { SessionKind.valueOf(c.getString(0)) }.getOrNull() ?: continue
                out += Session(kind, c.getString(1).ifBlank { null }, c.getLong(2), c.getLong(3))
            }
        }
        out
    }

    /**
     * 单日一次性读取（修正前 raw、修正后 effective、以及当天修正记录），避免重复扫表。
     * 使用 plusDays(1).atStartOfDay(zone) 处理 23h/25h 夏令时切换日。
     */
    fun summaryPair(
        day: LocalDate,
        excluded: Set<String>,
        open: List<Session> = emptyList(),
    ): DaySummaryPair {
        val zone = ZoneId.systemDefault()
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        // 在同一把锁内读取 sessions / session_agg / corrections，避免与 cleanup() 交错双计。
        val (closed, recs) = synchronized(lock) {
            (sessionsBetween(start, end) + aggregatedBetween(start, end)) to corrections(day)
        }
        val raw = Aggregation.summarize(closed + open, start, end, excluded)
        val effective = Aggregation.applyCorrections(raw, recs)
        return DaySummaryPair(raw, effective, recs)
    }

    /**
     * 单日汇总（默认应用 BUG-003 修正记录）。
     * applyCorrections=false 用于对照窗口展示「修正前原始实测」。
     */
    fun summary(
        day: LocalDate,
        excluded: Set<String>,
        open: List<Session> = emptyList(),
        applyCorrections: Boolean = true,
    ): DaySummary {
        val pair = summaryPair(day, excluded, open)
        return if (applyCorrections) pair.effective else pair.raw
    }

    /**
     * 按起止日期（含首尾）一次范围查询同时返回修正前与修正后多日汇总。
     * 将旧版 30×3=90 条逐日 SQL 压缩为 3 条范围 SQL（sessions / session_agg / corrections）。
     */
    fun summaryRangePair(
        startInclusive: LocalDate,
        endInclusive: LocalDate,
        excluded: Set<String>,
        open: List<Session> = emptyList(),
    ): RangeSummaryPair {
        val end = if (endInclusive.isBefore(startInclusive)) startInclusive else endInclusive
        if (startInclusive == end) {
            val single = summaryPair(startInclusive, excluded, open)
            return RangeSummaryPair(single.raw, single.effective)
        }
        val zone = ZoneId.systemDefault()
        val rangeStartMs = startInclusive.atStartOfDay(zone).toInstant().toEpochMilli()
        val rangeEndMs = end.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        // 在同一把锁内读取 sessions / session_agg / corrections，避免与 cleanup() 交错双计。
        val (closed, allCorrections) = synchronized(lock) {
            (sessionsBetween(rangeStartMs, rangeEndMs) + aggregatedBetween(rangeStartMs, rangeEndMs)) to
                correctionsRange(startInclusive, end)
        }
        val allSessions = closed + open

        val rawList = ArrayList<DaySummary>()
        val effList = ArrayList<DaySummary>()
        var d = startInclusive
        while (!d.isAfter(end)) {
            val ds = d.atStartOfDay(zone).toInstant().toEpochMilli()
            val de = d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val daySessions = allSessions.filter { it.end > ds && it.start < de }
            val raw = Aggregation.summarize(daySessions, ds, de, excluded)
            val recs = allCorrections[d].orEmpty()
            rawList += raw
            effList += if (recs.isEmpty()) raw else Aggregation.applyCorrections(raw, recs)
            d = d.plusDays(1)
        }
        return RangeSummaryPair(
            raw = Aggregation.merge(rawList)!!,
            effective = Aggregation.merge(effList)!!,
        )
    }

    /**
     * v0.3.0 REQ-008：按起止日期（含首尾）汇总。
     * 复用单日 summary 与 Aggregation.merge，多日按本地时钟小时跨天累计。
     * open 只在 rangeEnd 是当天时由调用方传入。
     */
    fun summaryRange(
        startInclusive: LocalDate,
        endInclusive: LocalDate,
        excluded: Set<String>,
        open: List<Session> = emptyList(),
        applyCorrections: Boolean = true,
    ): DaySummary {
        val pair = summaryRangePair(startInclusive, endInclusive, excluded, open)
        return if (applyCorrections) pair.effective else pair.raw
    }

    /** v0.3.0 BUG-003：读取某天的修正记录（key 为包名，空字符串表示前台总量）。 */
    fun corrections(day: LocalDate): Map<String, CorrectionRecord> = synchronized(lock) {
        val out = LinkedHashMap<String, CorrectionRecord>()
        helper.readableDatabase.rawQuery(
            "SELECT pkg, system_ms, original_ms, confirmed_at FROM corrections WHERE day = ?",
            arrayOf(day.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val pkg = c.getString(0)
                out[pkg] = CorrectionRecord(pkg, c.getLong(1), c.getLong(2), c.getLong(3))
            }
        }
        out
    }

    /** 用一组新修正记录整体替换某天的修正（调用方已让用户确认覆盖）。 */
    fun replaceCorrections(day: LocalDate, records: Map<String, CorrectionRecord>) = synchronized(lock) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            db.delete("corrections", "day = ?", arrayOf(day.toString()))
            for (r in records.values) {
                val cv = ContentValues().apply {
                    put("day", day.toString())
                    put("pkg", r.pkg)
                    put("system_ms", r.systemMs)
                    put("original_ms", r.originalMs)
                    put("confirmed_at", r.confirmedAt)
                }
                db.insertWithOnConflict("corrections", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun clearCorrections(day: LocalDate) = synchronized(lock) {
        helper.writableDatabase.delete("corrections", "day = ?", arrayOf(day.toString()))
    }

    /** v0.3.1 AI 导出：单条 SQL 范围读取每天的修正记录；无记录的日期不放进结果。 */
    fun correctionsRange(
        startInclusive: LocalDate,
        endInclusive: LocalDate,
    ): Map<LocalDate, Map<String, CorrectionRecord>> = synchronized(lock) {
        val end = if (endInclusive.isBefore(startInclusive)) startInclusive else endInclusive
        val out = LinkedHashMap<LocalDate, MutableMap<String, CorrectionRecord>>()
        helper.readableDatabase.rawQuery(
            "SELECT day, pkg, system_ms, original_ms, confirmed_at FROM corrections " +
                "WHERE day >= ? AND day <= ? ORDER BY day ASC, pkg ASC",
            arrayOf(startInclusive.toString(), end.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val day = runCatching { LocalDate.parse(c.getString(0)) }.getOrNull() ?: continue
                val pkg = c.getString(1)
                out.getOrPut(day) { LinkedHashMap() }[pkg] =
                    CorrectionRecord(pkg, c.getLong(2), c.getLong(3), c.getLong(4))
            }
        }
        out
    }

    // ---------- v0.3.1 标签体系（app 级单标签，底层按多标签权重预留） ----------

    /** 全部标签：内置在前（按 sort_order），自定义按创建时间追加。 */
    fun tags(): List<Tag> = synchronized(lock) {
        val out = ArrayList<Tag>()
        helper.readableDatabase.rawQuery(
            "SELECT id, name, builtin, sort_order FROM tags " +
                "ORDER BY builtin DESC, sort_order ASC, created_at ASC, id ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out += Tag(
                    id = c.getString(0),
                    name = c.getString(1),
                    builtin = c.getInt(2) != 0,
                    sortOrder = c.getInt(3),
                )
            }
        }
        out
    }

    /** App 的用户手动标签映射（未出现在表里的 App 走内置默认 / 未分类）。 */
    fun appTagLinks(): Map<String, List<TagShare>> = synchronized(lock) {
        val out = HashMap<String, MutableList<TagShare>>()
        helper.readableDatabase.rawQuery(
            "SELECT pkg, tag_id, weight FROM app_tag_links ORDER BY pkg ASC, tag_id ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val pkg = c.getString(0)
                val tagId = c.getString(1)
                val w = c.getFloat(2)
                if (pkg.isNotBlank() && tagId.isNotBlank() && w > 0f) {
                    out.getOrPut(pkg) { ArrayList() } += TagShare(tagId, w)
                }
            }
        }
        out
    }

    /** 首版单标签写入：覆盖该 App 的旧映射，写入 weight = 1.0。 */
    fun setAppTag(pkg: String, tagId: String): Result<Unit> = synchronized(lock) {
        if (pkg.isBlank()) return@synchronized Result.failure(IllegalArgumentException("包名不能为空"))
        if (tags().none { it.id == tagId }) return@synchronized Result.failure(IllegalArgumentException("标签不存在"))
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            db.delete("app_tag_links", "pkg = ?", arrayOf(pkg))
            val cv = ContentValues().apply {
                put("pkg", pkg)
                put("tag_id", tagId)
                put("weight", 1.0f)
            }
            db.insertWithOnConflict("app_tag_links", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } catch (e: Exception) {
            return@synchronized Result.failure(e)
        } finally {
            db.endTransaction()
        }
        Result.success(Unit)
    }

    /** 专业模式：新建自定义标签（仅基础文字名称）。 */
    fun addCustomTag(rawName: String): Result<Tag> = synchronized(lock) {
        val name = rawName.trim()
        val err = validateTagName(name, excludeId = null)
        if (err != null) return@synchronized Result.failure(IllegalArgumentException(err))
        val now = System.currentTimeMillis()
        val all = tags()
        val nextSort = (all.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val id = "custom_${now}_${UUID.randomUUID().toString().take(8)}"
        val db = helper.writableDatabase
        val cv = ContentValues().apply {
            put("id", id)
            put("name", name)
            put("builtin", 0)
            put("sort_order", nextSort)
            put("created_at", now)
        }
        val row = db.insertWithOnConflict("tags", null, cv, SQLiteDatabase.CONFLICT_ABORT)
        if (row == -1L) Result.failure(IllegalStateException("新建标签失败"))
        else Result.success(Tag(id, name, false, nextSort))
    }

    /** 专业模式：自定义标签改名；内置标签不可改名。 */
    fun renameCustomTag(id: String, rawName: String): Result<Tag> = synchronized(lock) {
        val name = rawName.trim()
        val existing = tags().firstOrNull { it.id == id }
            ?: return@synchronized Result.failure(IllegalArgumentException("标签不存在"))
        if (existing.builtin) return@synchronized Result.failure(IllegalArgumentException("内置标签不可改名"))
        val err = validateTagName(name, excludeId = id)
        if (err != null) return@synchronized Result.failure(IllegalArgumentException(err))
        val db = helper.writableDatabase
        val cv = ContentValues().apply { put("name", name) }
        val rows = db.update("tags", cv, "id = ? AND builtin = 0", arrayOf(id))
        if (rows <= 0) Result.failure(IllegalStateException("改名失败"))
        else Result.success(existing.copy(name = name))
    }

    /** 专业模式：删除自定义标签；对应 App 事务内回退到「未分类」。内置不可删除。 */
    fun deleteCustomTag(id: String): Result<Unit> = synchronized(lock) {
        val existing = tags().firstOrNull { it.id == id }
            ?: return@synchronized Result.failure(IllegalArgumentException("标签不存在"))
        if (existing.builtin) return@synchronized Result.failure(IllegalArgumentException("内置标签不可删除"))
        val uncategorized = tags().firstOrNull { it.id == BuiltinTags.UNCATEGORIZED }?.id
            ?: BuiltinTags.UNCATEGORIZED
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val pkgs = ArrayList<String>()
            db.rawQuery("SELECT DISTINCT pkg FROM app_tag_links WHERE tag_id = ?", arrayOf(id)).use { c ->
                while (c.moveToNext()) pkgs += c.getString(0)
            }
            for (pkg in pkgs) {
                db.delete("app_tag_links", "pkg = ?", arrayOf(pkg))
                val cv = ContentValues().apply {
                    put("pkg", pkg)
                    put("tag_id", uncategorized)
                    put("weight", 1.0f)
                }
                db.insertWithOnConflict("app_tag_links", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.delete("tags", "id = ? AND builtin = 0", arrayOf(id))
            db.setTransactionSuccessful()
        } catch (e: Exception) {
            return@synchronized Result.failure(e)
        } finally {
            db.endTransaction()
        }
        Result.success(Unit)
    }

    private fun validateTagName(name: String, excludeId: String?): String? {
        if (name.isEmpty()) return "标签名称不能为空"
        if (name.length > BuiltinTags.TAG_NAME_MAX_LEN) {
            return "标签名称最多 ${BuiltinTags.TAG_NAME_MAX_LEN} 个字符"
        }
        val dup = tags().any { it.id != excludeId && it.name.equals(name, ignoreCase = true) }
        if (dup) return "已存在同名标签"
        return null
    }

    /** 已聚合的旧时段（session_agg）还原成区间，与明细合并后再汇总。 */
    private fun aggregatedBetween(start: Long, end: Long): List<Session> = synchronized(lock) {
        val out = ArrayList<Session>()
        helper.readableDatabase.rawQuery(
            "SELECT hour_start, kind, pkg, ms FROM session_agg WHERE hour_start >= ? AND hour_start < ?",
            arrayOf(start.toString(), end.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val kind = runCatching { SessionKind.valueOf(c.getString(1)) }.getOrNull() ?: continue
                val ms = c.getLong(3)
                if (ms <= 0) continue
                val hs = c.getLong(0)
                out += Session(kind, c.getString(2).ifBlank { null }, hs, hs + minOf(ms, 3_600_000L))
            }
        }
        out
    }

    fun systemMinutes(day: LocalDate): Long? = synchronized(lock) {
        helper.readableDatabase.rawQuery(
            "SELECT minutes FROM system_numbers WHERE day = ?", arrayOf(day.toString())
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
    }

    fun setSystemMinutes(day: LocalDate, minutes: Long?) = synchronized(lock) {
        val db = helper.writableDatabase
        if (minutes == null) {
            db.delete("system_numbers", "day = ?", arrayOf(day.toString()))
        } else {
            val cv = ContentValues().apply {
                put("day", day.toString())
                put("minutes", minutes)
                put("updated_at", System.currentTimeMillis())
            }
            db.insertWithOnConflict("system_numbers", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    // ---------- 保留与清理 ----------

    /**
     * 按保留天数清理（方案 §4：明细最长 30 天硬上限）：
     * - 传入 <=0（旧版"永久"）或 >30（旧版 90/365）时，一律按 30 天执行；
     * - raw_events：早于截止时间的原始事件直接删除；
     * - sessions：早于截止时间的区间明细按「本地小时 + 类型 + 包名」聚合进 session_agg 后删除，
     *   跨越截止时间的区间只聚合旧部分并把 start 截到截止时间，保证不重复计算；
     * - session_agg 聚合结果与 system_numbers 长期保留，不随明细删除。
     */
    fun cleanup(now: Long, retentionDays: Int): Int = synchronized(lock) {
        val zone = ZoneId.systemDefault()
        val cutoff = Retention.cutoff(now, retentionDays)
        val db = helper.writableDatabase
        var deletedEvents = 0
        db.beginTransaction()
        try {
            // 1) 把旧区间的旧部分按小时聚合
            val oldSessions = ArrayList<Session>()
            db.rawQuery(
                "SELECT kind, pkg, start, end FROM sessions WHERE start < ?",
                arrayOf(cutoff.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    val kind = runCatching { SessionKind.valueOf(c.getString(0)) }.getOrNull() ?: continue
                    oldSessions += Session(kind, c.getString(1).ifBlank { null }, c.getLong(2), c.getLong(3))
                }
            }
            val split = Retention.split(oldSessions, cutoff, zone)
            if (split.aggregated.isNotEmpty()) {
                // 兼容 minSdk 29 (SQLite 3.22，无 ON CONFLICT DO UPDATE)：
                // 单条 SELECT 预取现有聚合桶进 HashMap，再用编译 SQLiteStatement 批量 INSERT OR REPLACE，消除 N+1。
                val minHour = split.aggregated.minOf { it.hourStart }
                val maxHour = split.aggregated.maxOf { it.hourStart }
                val existingMap = HashMap<Triple<Long, String, String>, Long>(split.aggregated.size)
                db.rawQuery(
                    "SELECT hour_start, kind, pkg, ms FROM session_agg WHERE hour_start >= ? AND hour_start <= ?",
                    arrayOf(minHour.toString(), maxHour.toString())
                ).use { c ->
                    while (c.moveToNext()) {
                        val key = Triple(c.getLong(0), c.getString(1), c.getString(2))
                        existingMap[key] = c.getLong(3)
                    }
                }
                val stmt = db.compileStatement(
                    "INSERT OR REPLACE INTO session_agg(hour_start, kind, pkg, ms) VALUES (?, ?, ?, ?)"
                )
                try {
                    for (a in split.aggregated) {
                        val pkg = a.pkg ?: ""
                        val key = Triple(a.hourStart, a.kind.name, pkg)
                        val totalMs = (existingMap[key] ?: 0L) + a.ms
                        existingMap[key] = totalMs
                        stmt.clearBindings()
                        stmt.bindLong(1, a.hourStart)
                        stmt.bindString(2, a.kind.name)
                        stmt.bindString(3, pkg)
                        stmt.bindLong(4, totalMs)
                        stmt.executeInsert()
                    }
                } finally {
                    stmt.close()
                }
            }
            // 2) 删除完全早于截止的区间；跨越截止的区间截掉旧部分
            db.delete("sessions", "end <= ?", arrayOf(cutoff.toString()))
            db.execSQL(
                "UPDATE sessions SET start = ? WHERE start < ? AND end > ?",
                arrayOf(cutoff, cutoff, cutoff)
            )
            // 3) 删除超期原始事件
            deletedEvents = db.delete("raw_events", "ts < ?", arrayOf(cutoff.toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        deletedEvents
    }

    fun clearAll() = synchronized(lock) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            db.delete("raw_events", null, null)
            db.delete("sessions", null, null)
            db.delete("session_agg", null, null)
            db.delete("system_numbers", null, null)
            db.delete("corrections", null, null)
            writeCollectorMetaLocked(
                db,
                CollectorMeta(
                    timelineState = "",
                    audioState = "",
                    lastEventTs = System.currentTimeMillis(),
                    freshStart = true,
                    lastCleanupAt = 0L,
                    migratedFromSp = true,
                ),
            )
            db.setTransactionSuccessful()
            // 仅在事务成功后递增，确保所有并发在途采集写入被拦截放弃。
            RESET_EPOCH.incrementAndGet()
        } finally {
            db.endTransaction()
        }
    }

    // ---------- 导出（本地 CSV / JSON，写入 下载/简知/，无需存储权限） ----------

    fun exportCsv(days: Int, excluded: Set<String>, open: List<Session>): String = export(
        days = days, excluded = excluded, open = open,
        ext = "csv", mime = "text/csv",
    ) { summaries ->
        val sb = StringBuilder()
        sb.appendLine("date,screen_min,foreground_min,background_audio_min,total_min,excluded_foreground_min,apps")
        for (s in summaries) {
            val apps = s.apps.joinToString(";") { "${it.pkg}:${it.ms / 60000L}" }
            sb.appendLine(
                listOf(
                    localDateOfDayStart(s.dayStart).toString(),
                    s.screenMs / 60000L,
                    s.foregroundMs / 60000L,
                    s.backgroundAudioMs / 60000L,
                    s.totalMs / 60000L,
                    s.excludedForegroundMs / 60000L,
                    apps,
                ).joinToString(",")
            )
        }
        sb.toString()
    }

    fun exportJson(days: Int, excluded: Set<String>, open: List<Session>): String = export(
        days = days, excluded = excluded, open = open,
        ext = "json", mime = "application/json",
    ) { summaries ->
        val arr = JSONArray()
        for (s in summaries) {
            val o = JSONObject()
            o.put("date", localDateOfDayStart(s.dayStart).toString())
            o.put("screenMs", s.screenMs)
            o.put("foregroundMs", s.foregroundMs)
            o.put("backgroundAudioMs", s.backgroundAudioMs)
            o.put("totalMs", s.totalMs)
            o.put("excludedForegroundMs", s.excludedForegroundMs)
            val apps = JSONArray()
            for (a in s.apps) {
                apps.put(JSONObject().put("pkg", a.pkg).put("ms", a.ms).put("minutes", a.ms / 60000L))
            }
            o.put("apps", apps)
            arr.put(o)
        }
        arr.toString(2)
    }

    // ---------- v0.3.1 AI 数据导出（JSON / CSV 聚合摘要） ----------

    fun exportAi(
        startInclusive: LocalDate,
        endInclusive: LocalDate,
        format: AiExportFormat,
        excluded: Set<String>,
        open: List<Session> = emptyList(),
    ): String {
        val start = startInclusive
        val end = if (endInclusive.isBefore(start)) start else endInclusive
        val days = (ChronoUnit.DAYS.between(start, end).toInt() + 1).coerceAtLeast(1)
        val rangePair = summaryRangePair(start, end, excluded, open)
        val effective = rangePair.effective
        val raw = rangePair.raw
        val tags = tags()
        val links = appTagLinks()
        val tagStats = TagAggregation.aggregate(effective, tags, links)
        val tagsById = tags.associateBy { it.id }
        val rawApps = raw.appSummaries.associateBy { it.pkg }

        val apps = effective.appSummaries.map { a ->
            val resolvedId = TagResolver.primaryTagId(a.pkg, links)
                .let { if (tagsById.containsKey(it)) it else BuiltinTags.UNCATEGORIZED }
            val tagName = tagsById[resolvedId]?.name ?: "未分类"
            val originalFg = rawApps[a.pkg]?.foregroundMs ?: 0L
            AiExportApp(
                pkg = a.pkg,
                name = appLabel(a.pkg),
                tagId = resolvedId,
                tagName = tagName,
                foregroundMs = a.foregroundMs,
                backgroundAudioMs = a.backgroundAudioMs,
                foregroundOriginalMs = originalFg,
                corrected = a.foregroundMs != originalFg,
                hourlyMs = effective.appHourlyMs[a.pkg] ?: List(24) { 0L },
            )
        }

        val corrections = ArrayList<AiExportCorrection>()
        correctionsRange(start, end).forEach { (day, map) ->
            for ((pkg, r) in map) {
                corrections += AiExportCorrection(
                    date = day.toString(),
                    pkg = pkg,
                    appName = if (pkg.isEmpty()) "前台总量" else appLabel(pkg),
                    originalMs = r.originalMs,
                    systemMs = r.systemMs,
                    confirmedAt = r.confirmedAt,
                )
            }
        }
        corrections.sortWith(compareBy({ it.date }, { it.pkg }))

        val payload = AiExportPayload(
            startDate = start.toString(),
            endDate = end.toString(),
            days = days,
            generatedAt = OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
            screenMs = effective.screenMs,
            foregroundMs = effective.foregroundMs,
            backgroundAudioMs = effective.backgroundAudioMs,
            totalMs = effective.totalMs,
            foregroundOriginalMs = raw.foregroundMs,
            hourlyMs = effective.hourlyMs,
            hourlyScreenMs = effective.hourlyScreenMs,
            tags = tagStats,
            apps = apps,
            corrections = corrections,
        )

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(Date())
        val base = "jianzhi_ai_${start}_${end}_${stamp}"
        val written = ArrayList<String>()
        if (format == AiExportFormat.JSON || format == AiExportFormat.BOTH) {
            written += writeDownload("$base.json", "application/json", buildAiJson(payload, tagsById))
        }
        if (format == AiExportFormat.CSV || format == AiExportFormat.BOTH) {
            written += writeDownload("$base.csv", "text/csv", AiExportCsv.buildCsv(payload))
        }
        return if (written.size == 1) {
            "已导出：下载/简知/${written[0]}"
        } else {
            "已导出：下载/简知/${written.joinToString("、")}"
        }
    }

    private fun buildAiJson(p: AiExportPayload, tagsById: Map<String, Tag>): String {
        val root = JSONObject()

        val fields = JSONObject().apply {
            put("summary.totalMs", "前台应用 + 后台音频总计（毫秒，已应用系统修正）")
            put("summary.foregroundOriginalMs", "系统修正前的前台总时长（毫秒）")
            put("hourly[].totalMs", "0..23 本地时钟小时的总时长（跨天累计，毫秒）")
            put("tags[].totalMs", "该标签下所有应用的总时长（前台 + 后台音频，毫秒）")
            put("tags[].share", "该标签占范围总时长的比例（0..1）")
            put("apps[].foregroundMs", "修正后的应用前台时长（毫秒）")
            put("apps[].foregroundOriginalMs", "修正前的应用前台实测时长（毫秒）")
            put("apps[].hourlyMs", "该应用 24 个本地小时桶的总时长（毫秒）")
            put("corrections", "系统中确认过的修正记录：date 日期，pkg 为空表示前台总量，originalMs 为原实测，systemMs 为系统修正值")
        }
        val meta = JSONObject().apply {
            put("app", "简知")
            put("schemaVersion", 1)
            put("generatedAt", p.generatedAt)
            put("range", JSONObject().apply {
                put("start", p.startDate)
                put("end", p.endDate)
                put("days", p.days)
            })
            put("units", "milliseconds")
            put(
                "description",
                "本文件由简知在本机生成，用于给外部 AI 分析使用。数据仅包含所选时间范围的聚合统计，不包含设备信息、系统信息、原始事件、会话明细、页面文本或输入内容。"
            )
            put("fields", fields)
            put("privacy", "不含设备型号、系统版本、系统账户信息、原始事件、会话明细、页面文本、聊天内容或输入内容。")
        }
        root.put("meta", meta)

        root.put("summary", JSONObject().apply {
            put("screenMs", p.screenMs)
            put("foregroundMs", p.foregroundMs)
            put("backgroundAudioMs", p.backgroundAudioMs)
            put("totalMs", p.totalMs)
            put("foregroundOriginalMs", p.foregroundOriginalMs)
            put("corrected", p.corrected)
        })

        val hourly = JSONArray()
        for (i in 0 until 24) {
            hourly.put(JSONObject().apply {
                put("hour", i)
                put("totalMs", p.hourlyMs.getOrElse(i) { 0L })
                put("screenMs", p.hourlyScreenMs.getOrElse(i) { 0L })
            })
        }
        root.put("hourly", hourly)

        val tags = JSONArray()
        for (t in p.tags) {
            val builtin = tagsById[t.tagId]?.builtin ?: false
            val share = Math.round(t.share.toDouble() * 10000.0) / 10000.0
            tags.put(JSONObject().apply {
                put("id", t.tagId)
                put("name", t.name)
                put("builtin", builtin)
                put("totalMs", t.totalMs)
                put("foregroundMs", t.foregroundMs)
                put("backgroundAudioMs", t.backgroundAudioMs)
                put("share", share)
            })
        }
        root.put("tags", tags)

        val apps = JSONArray()
        for (a in p.apps) {
            val hours = JSONArray()
            for (i in 0 until 24) hours.put(a.hourlyMs.getOrElse(i) { 0L })
            apps.put(JSONObject().apply {
                put("pkg", a.pkg)
                put("name", a.name)
                put("tagId", a.tagId)
                put("tagName", a.tagName)
                put("foregroundMs", a.foregroundMs)
                put("backgroundAudioMs", a.backgroundAudioMs)
                put("totalMs", a.totalMs)
                put("foregroundOriginalMs", a.foregroundOriginalMs)
                put("corrected", a.corrected)
                put("hourlyMs", hours)
            })
        }
        root.put("apps", apps)

        val corrections = JSONArray()
        for (c in p.corrections) {
            corrections.put(JSONObject().apply {
                put("date", c.date)
                put("pkg", c.pkg)
                put("appName", c.appName)
                put("originalMs", c.originalMs)
                put("systemMs", c.systemMs)
                put("confirmedAt", c.confirmedAt)
            })
        }
        root.put("corrections", corrections)
        return root.toString(2)
    }

    private fun appLabel(pkg: String): String = runCatching {
        val pm = appContext.packageManager
        val info = pm.getApplicationInfo(pkg, 0)
        pm.getApplicationLabel(info).toString().ifBlank { pkg }
    }.getOrDefault(pkg)

    private fun writeDownload(fileName: String, mime: String, content: String): String {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/简知")
        }
        val resolver = appContext.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("无法创建导出文件")
        val ok = runCatching {
            resolver.openOutputStream(uri)?.use { os ->
                os.write(content.toByteArray(Charsets.UTF_8))
            } ?: throw IllegalStateException("无法写入导出文件")
        }
        if (ok.isFailure) {
            runCatching { resolver.delete(uri, null, null) }
            throw ok.exceptionOrNull() ?: IllegalStateException("无法写入导出文件")
        }
        return fileName
    }

    private fun export(
        days: Int,
        excluded: Set<String>,
        open: List<Session>,
        ext: String,
        mime: String,
        render: (List<DaySummary>) -> String,
    ): String {
        val today = LocalDate.now()
        val range = (days.coerceAtLeast(1) - 1 downTo 0).map { today.minusDays(it.toLong()) }
        val summaries = range.map { d ->
            summary(d, excluded, if (d == today) open else emptyList())
        }
        val content = render(summaries)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(Date())
        val fileName = "jianzhi_export_${stamp}.$ext"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/简知")
        }
        val uri = appContext.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("无法创建导出文件")
        appContext.contentResolver.openOutputStream(uri)?.use { os ->
            os.write(content.toByteArray(Charsets.UTF_8))
        }
        return "已导出：下载/简知/$fileName"
    }

    /** 供界面显示导出说明用。 */
    fun formatDuration(ms: Long): String = TimeFormat.duration(ms)

    /** dayStart 是本地零点时间戳；必须按系统时区还原日期，不能直接 / 86400000（会在东八区差一天）。 */
    private fun localDateOfDayStart(dayStart: Long): LocalDate =
        Instant.ofEpochMilli(dayStart).atZone(ZoneId.systemDefault()).toLocalDate()
}

