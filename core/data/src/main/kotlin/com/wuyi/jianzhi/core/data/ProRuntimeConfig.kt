package com.wuyi.jianzhi.core.data

import android.content.Context
import org.json.JSONObject

/**
 * v0.3.0 REQ-009：供采集服务读取的专业模式模块开关（只读）。
 * 与 app 模块的 ProConfigStore 共用同一个 SharedPreferences 与模板 JSON；
 * 解析失败或找不到模块时默认启用（与旧版本行为一致）。
 */
object ProConfigKeys {
    const val PREFS = "jianzhi_pro_config"
    const val KEY_TEMPLATE = "module_template_json"
    const val KEY_CHILDREN = "module_children_json"
}

class ProRuntimeConfig(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences(ProConfigKeys.PREFS, Context.MODE_PRIVATE)

    fun isModuleEnabled(id: String): Boolean {
        val raw = sp.getString(ProConfigKeys.KEY_TEMPLATE, null) ?: return true
        return runCatching {
            val arr = JSONObject(raw).optJSONArray("modules") ?: return true
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("id") == id) return o.optBoolean("enabled", true)
            }
            true
        }.getOrDefault(true)
    }
}
