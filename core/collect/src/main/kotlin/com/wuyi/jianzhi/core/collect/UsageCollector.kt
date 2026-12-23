package com.wuyi.jianzhi.core.collect

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import com.wuyi.jianzhi.core.engine.EventType
import com.wuyi.jianzhi.core.engine.RawEvent

/**
 * 从 UsageStatsManager 读取事件流，只映射时间统计需要的 6 类事件。
 */
class UsageCollector(context: Context) {
    private val usm = context.applicationContext.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager

    /** 返回 [begin, end] 区间内的事件（按时间升序）。 */
    fun pollEvents(begin: Long, end: Long): List<RawEvent> {
        val out = ArrayList<RawEvent>()
        val events: UsageEvents = try {
            usm.queryEvents(begin, end)
        } catch (e: SecurityException) {
            return emptyList()
        } ?: return emptyList()
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val type = mapType(e.eventType) ?: continue
            out += RawEvent(e.timeStamp, type, e.packageName?.takeIf { it.isNotBlank() })
        }
        out.sortBy { it.ts }
        return out
    }

    private fun mapType(t: Int): EventType? = when (t) {
        UsageEvents.Event.ACTIVITY_RESUMED -> EventType.ACTIVITY_RESUMED
        UsageEvents.Event.ACTIVITY_PAUSED -> EventType.ACTIVITY_PAUSED
        UsageEvents.Event.SCREEN_INTERACTIVE -> EventType.SCREEN_INTERACTIVE
        UsageEvents.Event.SCREEN_NON_INTERACTIVE -> EventType.SCREEN_NON_INTERACTIVE
        UsageEvents.Event.KEYGUARD_SHOWN -> EventType.KEYGUARD_SHOWN
        UsageEvents.Event.KEYGUARD_HIDDEN -> EventType.KEYGUARD_HIDDEN
        else -> null
    }
}
