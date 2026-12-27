package com.wuyi.jianzhi.core.data

import android.content.Context
import android.content.SharedPreferences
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

/**
 * 内存缓存版模块开关读取器：避免采集循环每 tick 反复解析整段 JSON。
 * 使用强引用 OnSharedPreferenceChangeListener（SP 内部用 WeakHashMap 保存 listener），
 * 调用方不再使用时可调用 close() 注销监听。
 */
class ProRuntimeConfig(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences(ProConfigKeys.PREFS, Context.MODE_PRIVATE)

    @Volatile
    private var enabledCache: Map<String, Boolean> = parseEnabledMap(sp.getString(ProConfigKeys.KEY_TEMPLATE, null))

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == ProConfigKeys.KEY_TEMPLATE) {
            enabledCache = parseEnabledMap(sp.getString(ProConfigKeys.KEY_TEMPLATE, null))
        }
    }

    init {
        sp.registerOnSharedPreferenceChangeListener(listener)
    }

    fun isModuleEnabled(id: String): Boolean = enabledCache[id] ?: true

    fun close() {
        sp.unregisterOnSharedPreferenceChangeListener(listener)
    }

    private companion object {
        fun parseEnabledMap(raw: String?): Map<String, Boolean> {
            if (raw.isNullOrBlank()) return emptyMap()
            return runCatching {
                val arr = JSONObject(raw).optJSONArray("modules") ?: return emptyMap()
                val map = HashMap<String, Boolean>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    if (id.isNotEmpty()) map[id] = o.optBoolean("enabled", true)
                }
                map
            }.getOrDefault(emptyMap())
        }
    }
}
