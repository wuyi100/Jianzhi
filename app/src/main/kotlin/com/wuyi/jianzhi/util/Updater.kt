package com.wuyi.jianzhi.util

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** 检查更新：只读取公开 GitHub Release 信息，不上传任何数据。 */
object Updater {
    private const val API = "https://api.github.com/repos/wuyi100/Jianzhi/releases/latest"
    private const val RELEASES = "https://github.com/wuyi100/Jianzhi/releases"
    private const val MAX_BODY_BYTES = 256 * 1024

    fun latestRelease(): String {
        return try {
            val conn = (URL(API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Jianzhi-Android")
            }
            try {
                if (conn.responseCode != 200) {
                    return "检查更新失败（HTTP ${conn.responseCode}），可能仓库尚未发布 Release"
                }
                val body = conn.inputStream.use { input ->
                    val buf = ByteArray(4096)
                    val out = java.io.ByteArrayOutputStream()
                    var total = 0
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_BODY_BYTES) throw IllegalStateException("响应体过大")
                        out.write(buf, 0, n)
                    }
                    out.toString(Charsets.UTF_8.name())
                }
                val json = JSONObject(body)
                val tag = json.optString("tag_name", "")
                val html = json.optString("html_url", RELEASES)
                if (tag.isBlank()) "未找到发布版本" else "最新版本：$tag\n$html"
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            "检查更新失败：${e.message}"
        }
    }
}
