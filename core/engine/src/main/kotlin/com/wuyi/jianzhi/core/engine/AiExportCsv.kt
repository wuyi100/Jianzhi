package com.wuyi.jianzhi.core.engine

/**
 * v0.3.1 AI 导出的单个 CSV 文件：
 * - 第一行 record_type=summary 汇总行；
 * - 后续 record_type=app 每个应用一行；
 * - 最后一组列 h00_ms..h23_ms 为 24 个本地时钟小时桶。
 *
 * 标签分布由外部 AI 按 tag_name 对 app 行分组汇总。
 */
object AiExportCsv {
    private val HOUR_COLUMNS = (0 until 24).map { "h%02d_ms".format(it) }

    fun buildCsv(payload: AiExportPayload): String {
        val sb = StringBuilder()
        val header = listOf(
            "record_type", "range_start", "range_end", "package", "app_name",
            "tag_id", "tag_name", "foreground_ms", "background_audio_ms", "total_ms",
            "foreground_original_ms", "corrected",
        ) + HOUR_COLUMNS
        sb.appendLine(header.joinToString(","))
        sb.appendLine(buildSummaryRow(payload))
        for (app in payload.apps) sb.appendLine(buildAppRow(payload, app))
        return sb.toString()
    }

    private fun buildSummaryRow(p: AiExportPayload): String {
        val cells = ArrayList<String>()
        cells += "summary"
        cells += p.startDate
        cells += p.endDate
        cells += ""
        cells += ""
        cells += ""
        cells += ""
        cells += p.foregroundMs.toString()
        cells += p.backgroundAudioMs.toString()
        cells += p.totalMs.toString()
        cells += p.foregroundOriginalMs.toString()
        cells += p.corrected.toString()
        for (i in 0 until 24) cells += p.hourlyMs.getOrElse(i) { 0L }.toString()
        return cells.joinToString(",") { escape(it) }
    }

    private fun buildAppRow(p: AiExportPayload, app: AiExportApp): String {
        val cells = ArrayList<String>()
        cells += "app"
        cells += p.startDate
        cells += p.endDate
        cells += app.pkg
        cells += app.name
        cells += app.tagId
        cells += app.tagName
        cells += app.foregroundMs.toString()
        cells += app.backgroundAudioMs.toString()
        cells += app.totalMs.toString()
        cells += app.foregroundOriginalMs.toString()
        cells += app.corrected.toString()
        for (i in 0 until 24) cells += app.hourlyMs.getOrElse(i) { 0L }.toString()
        return cells.joinToString(",") { escape(it) }
    }

    /** RFC 4180：含逗号、双引号、换行时加双引号，内部双引号翻倍。 */
    private fun escape(value: String): String {
        val needQuote = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (!needQuote) value else "\"" + value.replace("\"", "\"\"") + "\""
    }
}