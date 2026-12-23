package com.wuyi.jianzhi.core.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Environment
import android.provider.MediaStore
import com.wuyi.jianzhi.core.engine.Aggregation
import com.wuyi.jianzhi.core.engine.DaySummary
import com.wuyi.jianzhi.core.engine.EventType
import com.wuyi.jianzhi.core.engine.RawEvent
import com.wuyi.jianzhi.core.engine.Session
import com.wuyi.jianzhi.core.engine.SessionKind
import com.wuyi.jianzhi.core.engine.TimeFormat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

class DbHelper(context: Context) : SQLiteOpenHelper(context.applicationContext, "jianzhi.db", null, 1) {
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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS raw_events")
        db.execSQL("DROP TABLE IF EXISTS sessions")
        db.execSQL("DROP TABLE IF EXISTS system_numbers")
        onCreate(db)
    }
}

/**
 * 本地仓储：原始事件（默认保留 30 天）、已闭合区间（长期保留）、系统数字。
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

    fun summary(day: LocalDate, excluded: Set<String>, open: List<Session> = emptyList()): DaySummary {
        val zone = java.time.ZoneId.systemDefault()
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = start + 86_400_000L
        val closed = sessionsBetween(start, end)
        return Aggregation.summarize(closed + open, start, end, excluded)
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

    /** 只清理原始事件；已闭合区间长期保留（聚合数据）。retentionDays<=0 表示永久。 */
    fun cleanupRaw(now: Long, retentionDays: Int): Int = synchronized(lock) {
        if (retentionDays <= 0) return 0
        val cutoff = now - retentionDays * 86_400_000L
        helper.writableDatabase.delete("raw_events", "ts < ?", arrayOf(cutoff.toString()))
    }

    fun clearAll() = synchronized(lock) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            db.delete("raw_events", null, null)
            db.delete("sessions", null, null)
            db.delete("system_numbers", null, null)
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
                    LocalDate.ofEpochDay((s.dayStart / 86_400_000L)).toString(),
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
            o.put("date", LocalDate.ofEpochDay((s.dayStart / 86_400_000L)).toString())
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
}
