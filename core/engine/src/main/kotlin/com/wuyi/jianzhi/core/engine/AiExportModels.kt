package com.wuyi.jianzhi.core.engine

/** v0.3.1 AI 导出：时间范围内一条系统修正摘要。 */
data class AiExportCorrection(
    val date: String,
    val pkg: String,
    val appName: String,
    val originalMs: Long,
    val systemMs: Long,
    val confirmedAt: Long,
)

/** v0.3.1 AI 导出：单个应用行（已应用修正后的有效值 + 修正前前台值）。 */
data class AiExportApp(
    val pkg: String,
    val name: String,
    val tagId: String,
    val tagName: String,
    val foregroundMs: Long,
    val backgroundAudioMs: Long,
    val foregroundOriginalMs: Long,
    val corrected: Boolean,
    val hourlyMs: List<Long>,
) {
    val totalMs: Long get() = foregroundMs + backgroundAudioMs
}

/** v0.3.1 AI 导出载荷；JSON / CSV 共用，不包含任何设备或系统信息。 */
data class AiExportPayload(
    val startDate: String,
    val endDate: String,
    val days: Int,
    val generatedAt: String,
    val screenMs: Long,
    val foregroundMs: Long,
    val backgroundAudioMs: Long,
    val totalMs: Long,
    val foregroundOriginalMs: Long,
    val hourlyMs: List<Long>,
    val hourlyScreenMs: List<Long>,
    val tags: List<TagStat>,
    val apps: List<AiExportApp>,
    val corrections: List<AiExportCorrection>,
) {
    val corrected: Boolean
        get() = foregroundMs != foregroundOriginalMs || corrections.isNotEmpty()
}