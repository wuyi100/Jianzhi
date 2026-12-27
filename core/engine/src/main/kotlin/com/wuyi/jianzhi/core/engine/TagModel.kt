package com.wuyi.jianzhi.core.engine

/**
 * v0.3.1 标签体系（应用级）。
 *
 * 首版 UI 每个 App 只选一个标签；底层用 TagShare(weight) 列表表示，
 * 为后续「多标签 + 比例」预留，不需要迁移数据结构。
 */
data class Tag(
    val id: String,
    val name: String,
    val builtin: Boolean,
    val sortOrder: Int,
)

/** App 与标签的关联；首版固定 weight = 1f；未来可按比例拆分。 */
data class TagShare(
    val tagId: String,
    val weight: Float = 1f,
)

/** 某个标签在当前时间范围内的统计。apps 里的时长已按权重拆分。 */
data class TagStat(
    val tagId: String,
    val name: String,
    val totalMs: Long,
    val foregroundMs: Long,
    val backgroundAudioMs: Long,
    val share: Float,
    val apps: List<AppSummary>,
)

object BuiltinTags {
    const val LEARNING = "builtin_learning"
    const val WORK = "builtin_work"
    const val SOCIAL = "builtin_social"
    const val ENTERTAINMENT = "builtin_entertainment"
    const val LIFE = "builtin_life"
    const val TOOLS = "builtin_tools"
    const val FINANCE = "builtin_finance"
    const val UNCATEGORIZED = "builtin_uncategorized"

    /** 自定义标签名称最大长度（常量，后续改这里即可）。 */
    const val TAG_NAME_MAX_LEN = 12

    /** 8 个内置标签，顺序固定；未分类最后且永远兜底。 */
    val ALL: List<Tag> = listOf(
        Tag(LEARNING, "学习", true, 0),
        Tag(WORK, "工作", true, 1),
        Tag(SOCIAL, "社交", true, 2),
        Tag(ENTERTAINMENT, "娱乐", true, 3),
        Tag(LIFE, "生活", true, 4),
        Tag(TOOLS, "工具", true, 5),
        Tag(FINANCE, "金融", true, 6),
        Tag(UNCATEGORIZED, "未分类", true, 7),
    )

    val IDS: Set<String> = ALL.map { it.id }.toSet()

    fun find(id: String): Tag? = ALL.firstOrNull { it.id == id }

    fun isBuiltin(id: String): Boolean = id in IDS
}

/**
 * 常见 App 的默认标签映射（按包名精确匹配）。
 * 用户手动设置优先；未命中统一归「未分类」。后续改映射只改这里。
 */
object DefaultAppTags {
    val MAP: Map<String, String> = mapOf(
        // 学习
        "com.chaoxing.mobile" to BuiltinTags.LEARNING,
        "com.youdao.dict" to BuiltinTags.LEARNING,
        "com.eusoft.eudic" to BuiltinTags.LEARNING,
        "cn.xuexi.android" to BuiltinTags.LEARNING,

        // 工作 / 办公
        "com.tencent.wework" to BuiltinTags.WORK,
        "com.alibaba.android.rimet" to BuiltinTags.WORK,
        "com.ss.android.lark" to BuiltinTags.WORK,
        "com.tencent.docs" to BuiltinTags.WORK,
        "cn.wps.moffice_eng" to BuiltinTags.WORK,
        "com.microsoft.office.word" to BuiltinTags.WORK,
        "com.microsoft.office.excel" to BuiltinTags.WORK,
        "com.microsoft.office.powerpoint" to BuiltinTags.WORK,
        "com.tencent.androidqqmail" to BuiltinTags.WORK,
        "com.google.android.gm" to BuiltinTags.WORK,

        // 社交
        "com.tencent.mm" to BuiltinTags.SOCIAL,
        "com.tencent.mobileqq" to BuiltinTags.SOCIAL,
        "com.sina.weibo" to BuiltinTags.SOCIAL,
        "org.telegram.messenger" to BuiltinTags.SOCIAL,
        "com.zhihu.android" to BuiltinTags.SOCIAL,

        // 娱乐
        "com.ss.android.ugc.aweme" to BuiltinTags.ENTERTAINMENT,
        "com.smile.gifmaker" to BuiltinTags.ENTERTAINMENT,
        "tv.danmaku.bili" to BuiltinTags.ENTERTAINMENT,
        "com.qiyi.video" to BuiltinTags.ENTERTAINMENT,
        "com.tencent.qqlive" to BuiltinTags.ENTERTAINMENT,
        "com.youku.phone" to BuiltinTags.ENTERTAINMENT,
        "com.ss.android.article.video" to BuiltinTags.ENTERTAINMENT,
        "com.netease.cloudmusic" to BuiltinTags.ENTERTAINMENT,
        "com.tencent.qqmusic" to BuiltinTags.ENTERTAINMENT,
        "com.kugou.android" to BuiltinTags.ENTERTAINMENT,
        "com.spotify.music" to BuiltinTags.ENTERTAINMENT,
        "com.tencent.tmgp.sgame" to BuiltinTags.ENTERTAINMENT,
        "com.tencent.tmgp.pubgmhd" to BuiltinTags.ENTERTAINMENT,

        // 生活
        "com.taobao.taobao" to BuiltinTags.LIFE,
        "com.jingdong.app.mall" to BuiltinTags.LIFE,
        "com.xunmeng.pinduoduo" to BuiltinTags.LIFE,
        "com.sankuai.meituan" to BuiltinTags.LIFE,
        "me.ele" to BuiltinTags.LIFE,
        "com.dianping.v1" to BuiltinTags.LIFE,
        "com.xingin.xhs" to BuiltinTags.LIFE,
        "com.autonavi.minimap" to BuiltinTags.LIFE,
        "com.tencent.map" to BuiltinTags.LIFE,
        "com.baidu.BaiduMap" to BuiltinTags.LIFE,
        "com.sdu.didi.psnger" to BuiltinTags.LIFE,
        "com.xiaomi.smarthome" to BuiltinTags.LIFE,

        // 工具
        "com.android.chrome" to BuiltinTags.TOOLS,
        "com.quark.browser" to BuiltinTags.TOOLS,
        "com.UCMobile" to BuiltinTags.TOOLS,
        "com.tencent.mtt" to BuiltinTags.TOOLS,
        "com.baidu.searchbox" to BuiltinTags.TOOLS,
        "com.miui.notes" to BuiltinTags.TOOLS,
        "com.android.calculator2" to BuiltinTags.TOOLS,
        "com.miui.calculator" to BuiltinTags.TOOLS,

        // 金融
        "com.eg.android.AlipayGphone" to BuiltinTags.FINANCE,
        "com.unionpay" to BuiltinTags.FINANCE,
        "com.icbc" to BuiltinTags.FINANCE,
        "com.chinamworld.main" to BuiltinTags.FINANCE,
        "com.android.bankabc" to BuiltinTags.FINANCE,
        "com.bankcomm.Bankcomm" to BuiltinTags.FINANCE,
        "com.cmbchina.ccd.pluto.cmbActivity" to BuiltinTags.FINANCE,
        "com.antfortune.wealth" to BuiltinTags.FINANCE,
    )
}

object TagResolver {
    fun defaultTagId(
        pkg: String,
        defaultMap: Map<String, String> = DefaultAppTags.MAP,
    ): String = defaultMap[pkg] ?: BuiltinTags.UNCATEGORIZED

    /**
     * 解析某个包的标签份额：
     * 1) 用户手动设置过（app_tag_links 有行）→ 用用户设置；
     * 2) 否则用内置常见 App 映射；
     * 3) 都没有 → 未分类。
     */
    fun resolve(
        pkg: String,
        userLinks: Map<String, List<TagShare>>,
        defaultMap: Map<String, String> = DefaultAppTags.MAP,
    ): List<TagShare> {
        val manual = userLinks[pkg].orEmpty().filter { it.weight > 0f && it.tagId.isNotBlank() }
        if (manual.isNotEmpty()) return manual
        return listOf(TagShare(defaultTagId(pkg, defaultMap), 1f))
    }

    /** 首版 UI 单标签：取解析结果的第一项。 */
    fun primaryTagId(
        pkg: String,
        userLinks: Map<String, List<TagShare>>,
        defaultMap: Map<String, String> = DefaultAppTags.MAP,
    ): String = resolve(pkg, userLinks, defaultMap).first().tagId
}

object TagAggregation {
    /**
     * 把 DaySummary（已应用系统修正的有效值）按当前标签映射汇总。
     * - 前台 + 后台音频都计入所属标签，与首页「总计使用」口径一致；
     * - 支持底层多标签权重；每个 App 的时长拆分后总和保持与原始值一致；
     * - 返回只含 totalMs > 0 的标签，按总时长降序；share 为占 summary.totalMs 比例。
     */
    fun aggregate(
        summary: DaySummary,
        tags: List<Tag>,
        userLinks: Map<String, List<TagShare>>,
        defaultMap: Map<String, String> = DefaultAppTags.MAP,
    ): List<TagStat> {
        if (tags.isEmpty()) return emptyList()
        val tagById = tags.associateBy { it.id }
        val order = tags.withIndex().associate { it.value.id to it.index }
        val fallbackId = tagById[BuiltinTags.UNCATEGORIZED]?.id ?: tags.first().id

        data class Acc(
            var fg: Long = 0L,
            var audio: Long = 0L,
            val appFg: HashMap<String, Long> = HashMap(),
            val appAudio: HashMap<String, Long> = HashMap(),
        )

        val acc = HashMap<String, Acc>()

        fun canonical(id: String): String = if (tagById.containsKey(id)) id else fallbackId

        for (app in summary.appSummaries) {
            if (app.totalMs <= 0L) continue
            val shares = TagResolver.resolve(app.pkg, userLinks, defaultMap)
                .filter { it.weight > 0f && it.tagId.isNotBlank() }
                .map { it.copy(tagId = canonical(it.tagId)) }
            if (shares.isEmpty()) {
                val accOne = acc.getOrPut(fallbackId) { Acc() }
                accOne.fg += app.foregroundMs
                accOne.audio += app.backgroundAudioMs
                accOne.appFg[app.pkg] = (accOne.appFg[app.pkg] ?: 0L) + app.foregroundMs
                accOne.appAudio[app.pkg] = (accOne.appAudio[app.pkg] ?: 0L) + app.backgroundAudioMs
                continue
            }
            // 同一 App 若重复指向同一标签，先合并权重，避免重复计数。
            val grouped = LinkedHashMap<String, Float>()
            for (s in shares) grouped[s.tagId] = (grouped[s.tagId] ?: 0f) + s.weight
            val ids = grouped.keys.toList()
            val weights = grouped.values.map { it.toDouble() }
            val fgParts = splitLong(app.foregroundMs, weights)
            val audioParts = splitLong(app.backgroundAudioMs, weights)
            for (i in ids.indices) {
                val id = ids[i]
                val a = acc.getOrPut(id) { Acc() }
                a.fg += fgParts[i]
                a.audio += audioParts[i]
                a.appFg[app.pkg] = (a.appFg[app.pkg] ?: 0L) + fgParts[i]
                a.appAudio[app.pkg] = (a.appAudio[app.pkg] ?: 0L) + audioParts[i]
            }
        }

        val total = summary.totalMs.coerceAtLeast(0L)
        return acc.mapNotNull { (id, a) ->
            val allPkgs = a.appFg.keys + a.appAudio.keys
            val apps = allPkgs.map { pkg ->
                AppSummary(pkg, a.appFg[pkg] ?: 0L, a.appAudio[pkg] ?: 0L)
            }.filter { it.totalMs > 0L }.sortedByDescending { it.totalMs }
            val totalMs = a.fg + a.audio
            if (totalMs <= 0L) null else TagStat(
                tagId = id,
                name = tagById[id]?.name ?: id,
                totalMs = totalMs,
                foregroundMs = a.fg,
                backgroundAudioMs = a.audio,
                share = if (total <= 0L) 0f else (totalMs.toDouble() / total.toDouble()).toFloat(),
                apps = apps,
            )
        }.sortedWith(
            compareByDescending<TagStat> { it.totalMs }
                .thenBy { order[it.tagId] ?: Int.MAX_VALUE }
        )
    }

    /**
     * 按权重拆分时长；使用向下取整 + 余数补到第一项，保证拆分后总和 == total。
     */
    internal fun splitLong(total: Long, weights: List<Double>): List<Long> {
        if (weights.isEmpty()) return emptyList()
        if (weights.size == 1) return listOf(total)
        val sum = weights.sum()
        if (sum <= 0.0) {
            val out = MutableList(weights.size) { 0L }
            out[0] = total
            return out
        }
        val out = MutableList(weights.size) { 0L }
        var assigned = 0L
        for (i in weights.indices) {
            val v = kotlin.math.floor(total.toDouble() * weights[i] / sum).toLong()
            out[i] = v
            assigned += v
        }
        out[0] += total - assigned
        return out
    }
}