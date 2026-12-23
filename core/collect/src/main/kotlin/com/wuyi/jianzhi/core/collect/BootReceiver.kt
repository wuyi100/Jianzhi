package com.wuyi.jianzhi.core.collect

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.wuyi.jianzhi.core.data.AppPrefs

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = AppPrefs(context)
        if (prefs.paused || !prefs.onboardingSeen) return
        if (!PermissionUtils.hasUsageAccess(context)) return
        CollectorService.start(context)
    }
}
