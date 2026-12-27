package com.wuyi.jianzhi.util

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.floor

/** 专业版三层模块类型（方案 §3.2 / 手册 §2）。 */
enum class ModuleType(val key: String, val label: String) {
    SOURCE("source", "数据源层"),
    PROCESSOR("processor", "处理层"),
    VIEW("view", "展示层"),
    ;

    companion object {
        fun fromKey(key: String): ModuleType? = entries.firstOrNull { it.key == key }
    }
}

/** 展示层可单独开关的子项（v0.3.0 REQ-009）。 */
data class ModuleChild(val id: String, val label: String)

/** 模块 manifest（方案 §3.3 / 手册 §2）。v0.3 只管理内置模块，不加载外部代码。 */
data class ModuleManifest(
    val id: String,
    val name: String,
    /** v0.3.1：配置页模块名旁的一行小字说明（这个模块干什么的）。 */
    val description: String,
    val version: String,
    val type: ModuleType,
    val requiredPermissions: List<String>,
    val inputs: List<String>,
    val outputs: List<String>,
    val configSchema: String,
    val limitations: List<String>,
    val children: List<ModuleChild> = emptyList(),
    val origin: String = BuiltinModules.ORIGIN,
)

/** 内置模块清单。字段与 scheme §3.3 的 manifest 约定一致。 */
object BuiltinModules {
    const val ORIGIN = "builtin"
    private const val VERSION = "1.1.0"
    private const val CONFIG_SCHEMA = "enable: boolean；order: number；children: map（v0.3 开关真实联动）"
    private const val NO_PERMISSION = "无（内部模块）"

    val ALL: List<ModuleManifest> = listOf(
        // ---- source ----
        ModuleManifest(
            id = "source.usage_stats",
            name = "系统 UsageStats",
            description = "采集系统应用切换 / 亮灭屏 / 锁屏事件，算出前台与屏幕在线时长。",
            version = VERSION,
            type = ModuleType.SOURCE,
            requiredPermissions = listOf("使用情况访问（UsageStatsManager）"),
            inputs = listOf("系统 UsageEvents：应用进 / 退前台、亮 / 灭屏、锁屏 / 解锁"),
            outputs = listOf("原始事件 raw_events；屏幕在线 / 前台应用基础区间"),
            configSchema = CONFIG_SCHEMA,
            limitations = listOf("需要系统「使用情况访问」", "不同厂商 ROM 的事件粒度可能不同"),
        ),
        ModuleManifest(
            id = "source.media_session",
            name = "通知使用权 + MediaSession",
            description = "读取媒体播放状态，补充后台音频时长。",
            version = VERSION,
            type = ModuleType.SOURCE,
            requiredPermissions = listOf("通知使用权（NotificationListenerService）"),
            inputs = listOf("MediaSession 播放状态"),
            outputs = listOf("后台音频时长"),
            configSchema = CONFIG_SCHEMA,
            limitations = listOf("只能看到媒体会话，不能读取通知内容", "前台播放时不重复计入后台"),
        ),
        ModuleManifest(
            id = "source.accessibility_placeholder",
            name = "无障碍（占位）",
            description = "页面识别占位；只记录窗口包名/类名在内存，不读页面文字。",
            version = VERSION,
            type = ModuleType.SOURCE,
            requiredPermissions = listOf("无障碍服务（可选）"),
            inputs = listOf("当前窗口包名 / 类名（仅内存）"),
            outputs = listOf("占位：不参与计时校正"),
            configSchema = CONFIG_SCHEMA,
            limitations = listOf("不读页面文字", "只把包名 / 类名记在内存，不落库", "未开启也能正常统计"),
        ),
        // ---- processor ----
        ModuleManifest(
            id = "processor.timeline",
            name = "时间线状态机",
            description = "把原始事件整理成前台 / 后台 / 亮灭屏的连续时间段。",
            version = VERSION,
            type = ModuleType.PROCESSOR,
            requiredPermissions = listOf(NO_PERMISSION),
            inputs = listOf("原始事件 raw_events"),
            outputs = listOf("区间明细 sessions（前台 / 后台 / 亮灭屏）"),
            configSchema = CONFIG_SCHEMA,
            limitations = listOf("依赖系统事件顺序", "跨天按本地时区切分"),
        ),
        ModuleManifest(
            id = "processor.aggregation",
            name = "聚合",
            description = "把时间段汇总成首页卡片、排行、小时分布所需的统计结果。",
            version = VERSION,
            type = ModuleType.PROCESSOR,
            requiredPermissions = listOf(NO_PERMISSION),
            inputs = listOf("区间明细 sessions"),
            outputs = listOf("session_agg（按本地小时 + 类型 + 包名）", "DaySummary"),
            configSchema = CONFIG_SCHEMA,
            limitations = listOf("只按本地小时聚合，不保留页面原文", "关闭后首页统计显示不可用"),
        ),
        ModuleManifest(
            id = "processor.comparison",
            name = "对照",
            description = "把简知实测与系统 UsageStats / 屏幕使用时间做对照，可确认修正。",
            version = VERSION,
            type = ModuleType.PROCESSOR,
            requiredPermissions = listOf(NO_PERMISSION),
            inputs = listOf("本应用实测", "系统 UsageStats（自动读取）", "系统数字（手动输入 / 截图 OCR）", "排除名单"),
            outputs = listOf("实证对照结果（本应用实测 / 系统数字 / 差值）"),
            configSchema = CONFIG_SCHEMA,
            limitations = listOf("系统 UsageStats 自动读取，可确认覆盖修正", "厂商屏幕使用时间仍需手动输入 / 本机 OCR", "不同系统统计口径可能不同"),
        ),
        ModuleManifest(
            id = "processor.retention",
            name = "保留清理",
            description = "把超期明细压缩成长期小时聚合，再按 30 天上限清理原始记录。",
            version = VERSION,
            type = ModuleType.PROCESSOR,
            requiredPermissions = listOf(NO_PERMISSION),
            inputs = listOf("raw_events", "sessions"),
            outputs = listOf("session_agg", "system_numbers"),
            configSchema = CONFIG_SCHEMA,
            limitations = listOf("明细最长 30 天硬上限", "每 6 小时清理一次", "聚合摘要与系统数字长期保留", "关闭后跳过自动清理"),
        ),
        ModuleManifest(
            id = "processor.oem_adaptation",
            name = "厂商后台适配",
            description = "按手机品牌给出后台保活引导入口，并恢复后台缺失时段。",
            version = VERSION,
            type = ModuleType.PROCESSOR,
            requiredPermissions = listOf(NO_PERMISSION),
            inputs = listOf("Build 品牌信息", "标准权限状态"),
            outputs = listOf("统一安卓框架 + 品牌分支引导", "后台缺失时段回放恢复"),
            configSchema = CONFIG_SCHEMA,
            limitations = listOf(
                "覆盖小米 / vivo / OPPO / 荣耀 / 华为 Android 分支",
                "鸿蒙与 iOS 暂不支持",
                "厂商自启动 / 后台活动开关只做手动引导，不伪造检测状态",
                "不自动修改系统设置",
            ),
        ),
        // ---- view ----
        ModuleManifest(
            id = "view.cards",
            name = "四卡片（概览）",
            description = "首页四张概览卡片：总计使用、屏幕在线、前台应用、后台音频。",
            version = VERSION,
            type = ModuleType.VIEW,
            requiredPermissions = listOf(NO_PERMISSION),
            inputs = listOf("DaySummary（totalMs / screenMs / foregroundMs / backgroundAudioMs）"),
            outputs = listOf("首页四卡片"),
            configSchema = CONFIG_SCHEMA,
            limitations = listOf("总开关关闭时隐藏全部四张卡片", "支持逐个卡片子项开关"),
            children = listOf(
                ModuleChild("total", "总计使用"),
                ModuleChild("screen", "屏幕在线"),
                ModuleChild("foreground", "前台应用"),
                ModuleChild("background_audio", "后台音频"),
            ),
        ),
        ModuleManifest(
            id = "view.hourly_chart",
            name = "24 小时图",
            description = "首页 24 小时使用分布柱状图，按本地小时统计。",
            version = VERSION,
            type = ModuleType.VIEW,
            requiredPermissions = listOf(NO_PERMISSION),
            inputs = listOf("DaySummary.hourlyMs"),
            outputs = listOf("24 小时分布柱状图"),
            configSchema = CONFIG_SCHEMA,
            limitations = listOf("按本地小时聚合", "关闭后隐藏首页 24 小时分布卡"),
            children = listOf(ModuleChild("hourly_chart", "24 小时分布")),
        ),
        ModuleManifest(
            id = "view.ranking",
            name = "排行",
            description = "首页应用使用排行卡片与完整排行列表（前台 + 后台音频）。",
            version = VERSION,
            type = ModuleType.VIEW,
            requiredPermissions = listOf(NO_PERMISSION),
            inputs = listOf("DaySummary.appSummaries", "DaySummary.audioApps"),
            outputs = listOf("统一应用使用排行", "完整应用排行", "单应用详情"),
            configSchema = CONFIG_SCHEMA,
            limitations = listOf("首页预览前 8 个应用", "完整列表按总时长（前台 + 后台音频）降序", "已排除系统组件与推送保活通道", "关闭后隐藏排行卡并禁用卡片跳转"),
            children = listOf(ModuleChild("ranking", "应用使用排行")),
        ),
        ModuleManifest(
            id = "view.comparison_dialog",
            name = "实证对照",
            description = "首页实证对照入口，打开与系统数字对照和修正的对话框。",
            version = VERSION,
            type = ModuleType.VIEW,
            requiredPermissions = listOf(NO_PERMISSION),
            inputs = listOf("本应用实测", "系统 UsageStats", "系统数字"),
            outputs = listOf("实证对照对话框"),
            configSchema = CONFIG_SCHEMA,
            limitations = listOf("自动读取系统 UsageStats", "厂商屏幕使用时间仍需手动输入或截图识别", "关闭后隐藏首页实证对照入口"),
            children = listOf(ModuleChild("comparison", "实证对照入口")),
        ),
        ModuleManifest(
            id = "view.pro_view",
            name = "可视化视图",
            description = "首页可视化视图入口，展示占比 / 时间线 / 折线图 / 柱状图。",
            version = VERSION,
            type = ModuleType.VIEW,
            requiredPermissions = listOf(NO_PERMISSION),
            inputs = listOf(
                "DaySummary.hourlyMs",
                "DaySummary.apps",
                "DaySummary.audioApps",
                "DaySummary.appSummaries",
                "排除名单统计",
                "已排除系统组件前台时长",
            ),
            outputs = listOf("可视化视图对话框（占比 / 时间线 / 折线图 / 柱状图）", "数据底部弹层"),
            configSchema = CONFIG_SCHEMA,
            limitations = listOf("简洁版与专业版均可用，不依赖专业版入口", "关闭后隐藏首页可视化视图入口", "保留旧模块 id 以兼容既有配置模板"),
            children = listOf(ModuleChild("pro_view", "可视化视图入口")),
        ),
        ModuleManifest(
            id = "view.date_range",
            name = "时间范围",
            description = "首页「时间范围」按钮与日期范围选择入口（今天 / 近 3 天 / 近 7 天 / 自定义）。",
            version = VERSION,
            type = ModuleType.VIEW,
            requiredPermissions = listOf(NO_PERMISSION),
            inputs = listOf("用户选择的起止日期"),
            outputs = listOf("首页时间范围按钮与日期范围弹窗"),
            configSchema = CONFIG_SCHEMA,
            limitations = listOf("关闭后隐藏首页时间范围按钮", "不影响底层日期查询与 AI 导出自己的时间范围选择"),
            children = listOf(ModuleChild("date_range", "时间范围按钮")),
        ),
        ModuleManifest(
            id = "view.tags",
            name = "标签",
            description = "首页「标签」入口与标签弹窗：按当前范围展示标签分布和应用统计。",
            version = VERSION,
            type = ModuleType.VIEW,
            requiredPermissions = listOf(NO_PERMISSION),
            inputs = listOf("DaySummary.appSummaries", "标签映射（app_tag_links + 默认映射）"),
            outputs = listOf("首页标签按钮与标签弹窗"),
            configSchema = CONFIG_SCHEMA,
            limitations = listOf("关闭后隐藏首页标签按钮并收起标签弹窗", "不影响底层标签数据与 AI 导出中的标签字段"),
            children = listOf(ModuleChild("tag_button", "标签入口与弹窗")),
        ),
    )

    fun byType(type: ModuleType): List<ModuleManifest> = ALL.filter { it.type == type }

    fun find(id: String): ModuleManifest? = ALL.firstOrNull { it.id == id }

    /** 该模块在所属层内的默认顺序（按 ALL 中声明顺序）。 */
    fun defaultOrder(type: ModuleType, id: String): Int =
        byType(type).indexOfFirst { it.id == id }.coerceAtLeast(0)
}

/**
 * 单个模块的持久化配置：启用状态 + 层内排序（数值越小越靠前）+ 子项开关。
 * children 只对含子项的展示层模块有意义；旧配置缺少 children 时按全部启用补齐。
 */
data class ModuleSetting(
    val enabled: Boolean,
    val order: Int,
    val children: Map<String, Boolean> = emptyMap(),
)

sealed class TemplateParseResult {
    data class Ok(
        val settings: Map<String, ModuleSetting>,
        val unknownIds: List<String>,
        val missingIds: List<String>,
    ) : TemplateParseResult()

    data class Error(val message: String) : TemplateParseResult()
}

/**
 * 配置模板的编解码与校验（手册 §6）。
 *
 * 模板结构：{"version":1,"modules":[{"id","type","enabled","order"}]}
 * 只包含模块配置，不包含任何使用记录 / 时间数据。order 为同层内序号（0 起，越小越靠前）。
 */
object ProTemplate {
    const val VERSION = 1
    const val MAX_ORDER = 99
    const val MANUAL_URL = "https://github.com/wuyi100/Jianzhi/blob/main/docs/PRO_MANUAL.md"

    /** 默认配置：全部启用，按内置声明顺序排序。 */
    fun defaultSettings(): Map<String, ModuleSetting> {
        val out = LinkedHashMap<String, ModuleSetting>()
        for (type in ModuleType.entries) {
            BuiltinModules.byType(type).forEachIndexed { index, m ->
                out[m.id] = ModuleSetting(
                    enabled = true,
                    order = index,
                    children = m.children.associate { it.id to true },
                )
            }
        }
        return out
    }

    /** 同层内按 order 排序；order 相同则按内置声明顺序，保证稳定。 */
    fun ordered(type: ModuleType, settings: Map<String, ModuleSetting>): List<ModuleManifest> =
        BuiltinModules.byType(type).withIndex().sortedWith(
            compareBy({ settings[it.value.id]?.order ?: Int.MAX_VALUE }, { it.index }),
        ).map { it.value }

    /** 将每层顺序规范化为 0..n-1，缺失的模块补默认值（启用 + 声明位置）。 */
    fun normalize(settings: Map<String, ModuleSetting>): Map<String, ModuleSetting> {
        val result = HashMap<String, ModuleSetting>()
        for (type in ModuleType.entries) {
            val list = BuiltinModules.byType(type)
            val ordered = list.withIndex().sortedWith(
                compareBy({ settings[it.value.id]?.order ?: Int.MAX_VALUE }, { it.index }),
            )
            ordered.forEachIndexed { index, entry ->
                val m = entry.value
                val id = m.id
                val old = settings[id] ?: ModuleSetting(
                    enabled = true,
                    order = index,
                    children = m.children.associate { it.id to true },
                )
                val children = if (m.children.isEmpty()) emptyMap() else m.children.associate { c ->
                    c.id to (old.children[c.id] ?: true)
                }
                result[id] = old.copy(order = index, children = children)
            }
        }
        val out = LinkedHashMap<String, ModuleSetting>()
        for (m in BuiltinModules.ALL) {
            result[m.id]?.let { out[m.id] = it }
        }
        return out
    }

    /** 上移 / 下移：delta = -1 或 +1，交换后重新规整为 0..n-1。 */
    fun move(
        type: ModuleType,
        id: String,
        delta: Int,
        settings: Map<String, ModuleSetting>,
    ): Map<String, ModuleSetting> {
        val list = ordered(type, settings).toMutableList()
        val from = list.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in list.indices) return settings
        val tmp = list[from]
        list[from] = list[to]
        list[to] = tmp
        val next = settings.toMutableMap()
        list.forEachIndexed { index, m ->
            val old = next[m.id] ?: ModuleSetting(enabled = true, order = index)
            next[m.id] = old.copy(order = index)
        }
        return next
    }

    /**
     * 总开关：开启/关闭模块时，若有子项则同步把所有子项设为相同状态，
     * 这样总开关关掉后重开不会出现「部分子项仍关闭」的歧义。
     */
    fun setEnabled(settings: Map<String, ModuleSetting>, id: String, enabled: Boolean): Map<String, ModuleSetting> {
        val manifest = BuiltinModules.find(id) ?: return settings
        val next = settings.toMutableMap()
        val old = next[id] ?: ModuleSetting(
            enabled = true,
            order = BuiltinModules.defaultOrder(manifest.type, id),
            children = manifest.children.associate { it.id to true },
        )
        val children = if (manifest.children.isEmpty()) old.children
        else manifest.children.associate { it.id to enabled }
        next[id] = old.copy(enabled = enabled, children = children)
        return next
    }

    /** 子项开关：只改单个子项；若模块总开关关闭，子项选择保留但实际仍不可见。 */
    fun setChildEnabled(
        settings: Map<String, ModuleSetting>,
        id: String,
        childId: String,
        enabled: Boolean,
    ): Map<String, ModuleSetting> {
        val manifest = BuiltinModules.find(id) ?: return settings
        if (manifest.children.none { it.id == childId }) return settings
        val next = settings.toMutableMap()
        val old = next[id] ?: defaultSettings()[id] ?: return settings
        val children = manifest.children.associate { c ->
            c.id to if (c.id == childId) enabled else (old.children[c.id] ?: true)
        }
        next[id] = old.copy(children = children)
        return next
    }

    /** 模块是否启用（缺省视为启用）。 */
    fun isEnabled(settings: Map<String, ModuleSetting>, id: String): Boolean = settings[id]?.enabled ?: true

    /** 模块总开关 + 子项都启用时返回 true（用于首页展示联动）。 */
    fun isChildEnabled(settings: Map<String, ModuleSetting>, id: String, childId: String): Boolean {
        val s = settings[id] ?: return true
        if (!s.enabled) return false
        return s.children[childId] ?: true
    }

    fun enabledCount(settings: Map<String, ModuleSetting>): Int = settings.values.count { it.enabled }

    /** 导出：字段与手册 §6 一致；顺序按层 + order 排列，便于人工阅读。 */
    fun toJson(settings: Map<String, ModuleSetting>): String {
        val normalized = normalize(settings)
        val root = JSONObject()
        root.put("version", VERSION)
        val modules = JSONArray()
        for (type in ModuleType.entries) {
            for (m in ordered(type, normalized)) {
                val s = normalized[m.id] ?: ModuleSetting(enabled = true, order = 0)
                modules.put(
                    JSONObject()
                        .put("id", m.id)
                        .put("type", m.type.key)
                        .put("enabled", s.enabled)
                        .put("order", s.order),
                )
            }
        }
        root.put("modules", modules)
        return root.toString(2)
    }

    /**
     * 导入校验：JSON 合法、version 整数且为 1、modules 为非空数组；
     * 每项 id / type / enabled / order 类型与范围合法；id 不得重复；内置模块 type 必须与定义一致。
     * 未知模块条目被忽略（v0.2 不加载外部代码），模板未包含的内置模块保留当前配置。
     */
    fun parse(text: String, current: Map<String, ModuleSetting>): TemplateParseResult {
        val raw = text.trim()
        if (raw.isEmpty()) return TemplateParseResult.Error("文件内容为空")
        val root = try {
            JSONObject(raw)
        } catch (e: Exception) {
            return TemplateParseResult.Error("不是合法的 JSON 文件")
        }
        if (!root.has("version")) return TemplateParseResult.Error("缺少 version 字段")
        val version = asIntInRange(root.opt("version"), Int.MIN_VALUE, Int.MAX_VALUE)
            ?: return TemplateParseResult.Error("version 需为整数")
        if (version != VERSION) {
            return TemplateParseResult.Error("不支持的模板版本：$version（当前仅支持 $VERSION）")
        }
        val modulesValue = root.opt("modules")
        if (modulesValue !is JSONArray) return TemplateParseResult.Error("缺少 modules 数组")
        if (modulesValue.length() == 0) return TemplateParseResult.Error("modules 不能为空")

        val imported = LinkedHashMap<String, ModuleSetting>()
        val unknown = ArrayList<String>()
        val seen = HashSet<String>()
        for (i in 0 until modulesValue.length()) {
            val item = modulesValue.opt(i)
            if (item !is JSONObject) return TemplateParseResult.Error("modules[$i] 不是对象")
            val idValue = item.opt("id")
            if (idValue !is String || idValue.isBlank()) {
                return TemplateParseResult.Error("modules[$i].id 缺失或类型错误")
            }
            val id = idValue.trim()
            if (!seen.add(id)) return TemplateParseResult.Error("模块重复：$id")
            val typeValue = item.opt("type")
            if (typeValue !is String) return TemplateParseResult.Error("modules[$i].type 缺失或类型错误")
            val type = ModuleType.fromKey(typeValue)
                ?: return TemplateParseResult.Error("modules[$i].type 非法：$typeValue（仅支持 source / processor / view）")
            val enabledValue = item.opt("enabled")
            if (enabledValue !is Boolean) {
                return TemplateParseResult.Error("modules[$i].enabled 缺失或类型错误")
            }
            val order = asIntInRange(item.opt("order"), 0, MAX_ORDER)
                ?: return TemplateParseResult.Error("modules[$i].order 需为 0..$MAX_ORDER 的整数")
            val builtin = BuiltinModules.find(id)
            if (builtin == null) {
                // v0.2 不加载外部模块，未知条目只忽略。
                unknown += id
                continue
            }
            if (builtin.type != type) {
                return TemplateParseResult.Error("模块 $id 的 type 与内置定义不一致")
            }
            val keptChildren = current[id]?.children ?: builtin.children.associate { it.id to true }
            imported[id] = ModuleSetting(enabled = enabledValue, order = order, children = keptChildren)
        }

        val merged = current.toMutableMap()
        merged.putAll(imported)
        val normalized = normalize(merged)
        val missing = BuiltinModules.ALL.map { it.id }.filter { it !in imported }
        return TemplateParseResult.Ok(normalized, unknown, missing)
    }

    private fun asIntInRange(value: Any?, min: Int, max: Int): Int? {
        val number = value as? Number ?: return null
        val d = number.toDouble()
        if (d.isNaN() || d.isInfinite() || d != floor(d)) return null
        if (d < min || d > max) return null
        return d.toInt()
    }
}



