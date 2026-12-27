package com.wuyi.jianzhi.util

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.wuyi.jianzhi.core.data.ProConfigKeys
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 专业版模块配置（开关 + 排序）的本地持久化与配置模板文件读写。
 * 只存模块配置，不含任何使用记录 / 时间数据。
 */
class ProConfigStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * 读取持久化配置；存储损坏或格式非法时回退到默认（全部启用 + 默认顺序）。
     * v0.3.0：模板 JSON 仍只存开关+排序；展示层子项开关单独存在 module_children_json，
     * 旧版本没有该字段时按子项全部启用补齐。
     */
    fun load(): Map<String, ModuleSetting> {
        val defaults = ProTemplate.defaultSettings()
        val raw = prefs.getString(KEY_TEMPLATE, null) ?: return defaults
        val base = when (val result = ProTemplate.parse(raw, defaults)) {
            is TemplateParseResult.Ok -> result.settings
            is TemplateParseResult.Error -> defaults
        }
        val childRaw = prefs.getString(KEY_CHILDREN, null) ?: return base
        val childRoot = runCatching { JSONObject(childRaw) }.getOrNull() ?: return base
        return base.mapValues { (id, setting) ->
            val manifest = BuiltinModules.find(id)
            if (manifest == null || manifest.children.isEmpty()) {
                setting
            } else {
                val obj = childRoot.optJSONObject(id)
                setting.copy(
                    children = manifest.children.associate { c ->
                        c.id to (obj?.optBoolean(c.id, setting.children[c.id] ?: true) ?: (setting.children[c.id] ?: true))
                    },
                )
            }
        }
    }

    fun save(settings: Map<String, ModuleSetting>) {
        val normalized = ProTemplate.normalize(settings)
        val childRoot = JSONObject()
        for ((id, setting) in normalized) {
            if (setting.children.isEmpty()) continue
            val o = JSONObject()
            setting.children.forEach { (childId, enabled) -> o.put(childId, enabled) }
            childRoot.put(id, o)
        }
        prefs.edit()
            .putString(KEY_TEMPLATE, ProTemplate.toJson(normalized))
            .putString(KEY_CHILDREN, childRoot.toString())
            .apply()
    }

    /** 导出配置模板到 下载/简知/jianzhi_pro_template_时间.json（MediaStore Downloads）。返回提示文案。 */
    fun exportToDownloads(settings: Map<String, ModuleSetting>): String {
        val content = ProTemplate.toJson(settings)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(Date())
        val fileName = "jianzhi_pro_template_$stamp.json"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, MIME_JSON)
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
            // 写入失败时清掉空文件，避免残留 0 字节模板。
            runCatching { resolver.delete(uri, null, null) }
            throw ok.exceptionOrNull() ?: IllegalStateException("无法写入导出文件")
        }
        return "已导出：下载/简知/$fileName"
    }

    companion object {
        private const val PREFS_NAME = ProConfigKeys.PREFS
        private const val KEY_TEMPLATE = ProConfigKeys.KEY_TEMPLATE
        private const val KEY_CHILDREN = ProConfigKeys.KEY_CHILDREN
        private const val MIME_JSON = "application/json"
        private const val MAX_IMPORT_BYTES = 64 * 1024

        /**
         * 读取用户通过系统文件选择器选中的模板文本。限制 64 KB，避免误选超大文件。
         * 在 IO 线程调用。
         */
        fun readText(context: Context, uri: Uri): String {
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                var total = 0
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > MAX_IMPORT_BYTES) {
                        throw IllegalArgumentException("文件过大（模板最大 64 KB）")
                    }
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            } ?: throw IllegalStateException("无法读取所选文件")
            return bytes.toString(Charsets.UTF_8)
        }
    }
}
