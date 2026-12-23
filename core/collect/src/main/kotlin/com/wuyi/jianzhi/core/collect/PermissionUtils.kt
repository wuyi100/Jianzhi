package com.wuyi.jianzhi.core.collect

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.text.TextUtils
import androidx.core.app.NotificationManagerCompat

data class PermissionStatus(
    val usageAccess: Boolean = false,
    /** 需要「使用情况访问」，否则无法读取使用事件 */
    val accessibility: Boolean = false,
    /** 需要「通知使用权」，用于后台音频采样 */
    val notificationListener: Boolean = false,
    val notifications: Boolean = true,
    val batteryUnrestricted: Boolean = false,
) {
    /** 能否开始基本采集（使用情况访问） */
    val canCollect: Boolean get() = usageAccess

    /** 核心权限是否齐全（使用情况访问 + 后台音频所需通知使用权） */
    val coreReady: Boolean get() = usageAccess && notificationListener
}

object PermissionUtils {

    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = try {
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } catch (e: Exception) {
            AppOpsManager.MODE_ERRORED
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun isAccessibilityEnabled(context: Context): Boolean {
        val expected = ComponentName(context, JianzhiAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return containsComponent(enabled, expected)
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val expected = ComponentName(context, JianzhiNotificationListener::class.java)
        val enabled = Settings.Secure.getString(
            context.contentResolver, "enabled_notification_listeners"
        ) ?: return false
        return containsComponent(enabled, expected)
    }

    private fun containsComponent(enabled: String, expected: ComponentName): Boolean {
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabled)
        while (splitter.hasNext()) {
            val c = ComponentName.unflattenFromString(splitter.next()) ?: continue
            if (c.packageName == expected.packageName && c.className == expected.className) return true
        }
        return false
    }

    fun status(context: Context): PermissionStatus {
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return PermissionStatus(
            usageAccess = hasUsageAccess(context),
            accessibility = isAccessibilityEnabled(context),
            notificationListener = isNotificationListenerEnabled(context),
            notifications = NotificationManagerCompat.from(context).areNotificationsEnabled(),
            batteryUnrestricted = power.isIgnoringBatteryOptimizations(context.packageName),
        )
    }

    fun usageSettingsIntent(): Intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)

    fun accessibilitySettingsIntent(): Intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)

    fun notificationListenerSettingsIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

    fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

    fun batterySettingsIntent(): Intent =
        if (Build.VERSION.SDK_INT >= 23) Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        else Intent(Settings.ACTION_SETTINGS)
}
