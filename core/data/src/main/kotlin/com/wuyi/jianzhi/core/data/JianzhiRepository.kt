package com.wuyi.jianzhi.core.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Environment
import android.provider.MediaStore
import com.wuyi.jianzhi.core.engine.Aggregation
import com.wuyi.jianzhi.core.engine.CorrectionRecord
import com.wuyi.jianzhi.core.engine.DaySummary
import com.wuyi.jianzhi.core.engine.EventType
import com.wuyi.jianzhi.core.engine.RawEvent
import com.wuyi.jianzhi.core.engine.Retention
import com.wuyi.jianzhi.core.engine.Session
import com.wuyi.jianzhi.core.engine.SessionKind
import com.wuyi.jianzhi.core.engine.TimeFormat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale

class DbHelper(context: Context) : SQLiteOpenHelper(context.applicationContext, "jianzhi.db", null, 3) {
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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL(CREATE_SESSION_AGG)
        if (oldVersion < 3) db.execSQL(CREATE_CORRECTIONS)
    }

    companion object {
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
    }
}

/**
 * 本地仓储：原始事件与区间明细按保留天数清理；超期区间先按时段聚合成 session_agg 再删明细；系统数字。
 * 所有方法线程安全。
 */
class JianzhiRepository(context: Context) {
    private val appContext = context.applicationContext
    private val helper = DbHelper(appContext)
    private val lock = Any()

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

    fun storeSessions(sessions: List<Session>) = synchronized(lock) {
        if (sessions.isEmpty()) return
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            for (s in sessions) {
                if (s.end <= s.start) continue
                val cv = ContentValues().apply {
                    put("kind", s.kind.name)
                    put("pkg", s.pkg ?: "")
                    put("start", s.start)
                    put("end", s.end)
                }
                db.insert("sessions", null, cv)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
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
     * 单日汇总（默认应用 BUG-003 修正记录）。
     * applyCorrections=false 用于对照窗口展示「修正前原始实测」。
     */
    fun summary(
        day: LocalDate,
        excluded: Set<String>,
        open: List<Session> = emptyList(),
        applyCorrections: Boolean = true,
    ): DaySummary {
        val zone = ZoneId.systemDefault()
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = start + 86_400_000L
        val closed = sessionsBetween(start, end) + aggregatedBetween(start, end)
        val base = Aggregation.summarize(closed + open, start, end, excluded)
        return if (applyCorrections) Aggregation.applyCorrections(base, corrections(day)) else base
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
    ): DaySummary {
        val end = if (endInclusive.isBefore(startInclusive)) startInclusive else endInclusive
        val days = buildList {
            var d = startInclusive
            while (!d.isAfter(end)) {
                add(d)
                d = d.plusDays(1)
            }
        }
        val list = days.map { d ->
            summary(d, excluded, open, applyCorrections = true)
        }
        return if (list.size == 1) list[0] else Aggregation.merge(list)!!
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
            for (a in split.aggregated) {
                val pkg = a.pkg ?: ""
                val existing = db.rawQuery(
                    "SELECT ms FROM session_agg WHERE hour_start = ? AND kind = ? AND pkg = ?",
                    arrayOf(a.hourStart.toString(), a.kind.name, pkg)
                ).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
                val cv = ContentValues().apply {
                    put("hour_start", a.hourStart)
                    put("kind", a.kind.name)
                    put("pkg", pkg)
                    put("ms", existing + a.ms)
                }
                db.insertWithOnConflict("session_agg", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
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
            db.setTransactionSuccessful()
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
