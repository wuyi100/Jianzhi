package com.wuyi.jianzhi.core.collect.oem

import android.os.Build
import com.wuyi.jianzhi.core.engine.oem.DeviceIdentity

/** 读取当前设备 Build 信息；鸿蒙版本属性用反射只读探测，读不到就返回空。 */
object DeviceIdentityReader {
    fun read(): DeviceIdentity = DeviceIdentity(
        manufacturer = Build.MANUFACTURER.orEmpty(),
        brand = Build.BRAND.orEmpty(),
        model = Build.MODEL.orEmpty(),
        display = Build.DISPLAY.orEmpty(),
        fingerprint = Build.FINGERPRINT.orEmpty(),
        hardware = Build.HARDWARE.orEmpty(),
        osVersion = Build.VERSION.RELEASE.orEmpty(),
        harmonyVersion = harmonyVersion(),
    )

    private fun harmonyVersion(): String {
        val keys = listOf(
            "hw_sc.build.platform.version",
            "ro.build.version.harmony",
            "ro.build.harmony.version",
        )
        for (k in keys) {
            val v = systemProperty(k)
            if (v.isNotBlank()) return v
        }
        return ""
    }

    private fun systemProperty(key: String): String = try {
        val clazz = Class.forName("android.os.SystemProperties")
        val method = clazz.getMethod("get", String::class.java)
        (method.invoke(null, key) as? String).orEmpty()
    } catch (e: Exception) {
        ""
    }
}