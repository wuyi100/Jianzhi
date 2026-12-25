package com.wuyi.jianzhi.core.collect.oem

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.wuyi.jianzhi.core.engine.oem.OemBrand
import com.wuyi.jianzhi.core.engine.oem.OemSettingsTarget

/**
 * 把纯 Kotlin 的引导分支落到 Android Settings Intent。
 * 厂商后台页的 Activity 名称随系统版本变化，按候选列表逐个尝试；失败就回退应用详情页。
 */
object OemSettingsNavigator {
    fun open(context: Context, brand: OemBrand, target: OemSettingsTarget): Boolean {
        val appDetails = appDetailsIntent(context)
        if (target == OemSettingsTarget.OEM_BACKGROUND_SETTINGS) {
            for (intent in oemBackgroundIntents(brand)) {
                if (start(context, intent)) return true
            }
            return start(context, appDetails)
        }
        val intent = when (target) {
            OemSettingsTarget.USAGE_ACCESS -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            OemSettingsTarget.NOTIFICATION_ACCESS -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            OemSettingsTarget.BATTERY_OPTIMIZATION -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            OemSettingsTarget.APP_DETAILS -> appDetails
            OemSettingsTarget.OEM_BACKGROUND_SETTINGS -> appDetails
        }
        return start(context, intent) || (intent != appDetails && start(context, appDetails))
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) {
        false
    }

    private fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

    private fun oemBackgroundIntents(brand: OemBrand): List<Intent> = when (brand) {
        OemBrand.XIAOMI -> listOf(
            componentIntent("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        )
        OemBrand.VIVO -> listOf(
            componentIntent("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
            componentIntent("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
        )
        OemBrand.OPPO -> listOf(
            componentIntent("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            componentIntent("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
        )
        OemBrand.HONOR -> listOf(
            componentIntent("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            componentIntent("com.honor.systemmanager", "com.honor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        )
        OemBrand.HUAWEI -> listOf(
            componentIntent("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        )
        else -> emptyList()
    }

    private fun componentIntent(pkg: String, cls: String): Intent =
        Intent().setComponent(ComponentName(pkg, cls))
}