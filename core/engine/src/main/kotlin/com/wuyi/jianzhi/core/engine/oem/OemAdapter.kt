package com.wuyi.jianzhi.core.engine.oem

/**
 * 厂商适配分支（v0.2.2 / REQ-007）。
 *
 * 纯 Kotlin 策略层：不依赖 Android API，方便在 JVM 单元测试里用模拟 Build 信息验证分支选择。
 * 真正的 Settings Intent 跳转放在 core:collect 的 OemSettingsNavigator，UI 放在 app 的 OemGuideDialog。
 */
enum class OemBrand(val key: String) {
    XIAOMI("xiaomi"),
    VIVO("vivo"),
    OPPO("oppo"),
    HONOR("honor"),
    HUAWEI("huawei"),
    HARMONY("harmony"),
    OTHER("other"),
}

/** 从 Android Build 读取的只读设备信息；harmonyVersion 来自可选的系统属性探测。 */
data class DeviceIdentity(
    val manufacturer: String,
    val brand: String,
    val model: String = "",
    val display: String = "",
    val fingerprint: String = "",
    val hardware: String = "",
    val osVersion: String = "",
    val harmonyVersion: String = "",
)

/** 引导页里可跳转的目标类型；具体 Intent 由 Android 层按厂商分支解析。 */
enum class OemSettingsTarget {
    USAGE_ACCESS,
    NOTIFICATION_ACCESS,
    BATTERY_OPTIMIZATION,
    APP_DETAILS,
    OEM_BACKGROUND_SETTINGS,
}

data class OemGuideStep(
    val title: String,
    val description: String,
    val target: OemSettingsTarget? = null,
    val targetLabel: String = "",
)

data class OemGuide(
    val brand: OemBrand,
    val displayName: String,
    val systemName: String,
    val supported: Boolean,
    val steps: List<OemGuideStep>,
    val manualCheckNote: String = "厂商自启动 / 关联启动 / 后台活动 / 多任务锁通常没有公开 API 可可靠检测；下面只展示操作说明，请手动确认，不伪造「已开启」状态。",
    val unsupportedNote: String? = null,
)

interface OemAdapter {
    val brand: OemBrand
    val displayName: String
    val systemName: String
    val supported: Boolean
    val steps: List<OemGuideStep>

    fun guide(): OemGuide = OemGuide(
        brand = brand,
        displayName = displayName,
        systemName = systemName,
        supported = supported,
        steps = steps,
        unsupportedNote = if (!supported) "鸿蒙 / HarmonyOS NEXT 暂未适配，当前版本不提供后台保活引导。" else null,
    )
}

class XiaomiAdapter : OemAdapter {
    override val brand = OemBrand.XIAOMI
    override val displayName = "小米"
    override val systemName = "MIUI / HyperOS"
    override val supported = true
    override val steps = listOf(
        OemGuideStep(
            "允许后台自动启动",
            "系统设置 → 应用设置 → 应用管理 → 简知 → 自启动，允许自启动；不同 HyperOS 版本可能叫「后台自动启动」。",
            OemSettingsTarget.OEM_BACKGROUND_SETTINGS,
            "打开厂商后台设置",
        ),
        OemGuideStep(
            "省电策略设为无限制",
            "应用信息 → 省电策略 / 电池 → 选择「无限制」；并在最近任务里给简知加锁，避免被清理。",
            OemSettingsTarget.APP_DETAILS,
            "打开应用详情",
        ),
        OemGuideStep(
            "关闭闲置应用暂停",
            "如系统提供「闲置应用暂停 / 应用休眠」选项，请将简知排除在外。",
            OemSettingsTarget.BATTERY_OPTIMIZATION,
            "打开电池优化设置",
        ),
    )
}

class VivoAdapter : OemAdapter {
    override val brand = OemBrand.VIVO
    override val displayName = "vivo"
    override val systemName = "OriginOS / Funtouch"
    override val supported = true
    override val steps = listOf(
        OemGuideStep(
            "i管家允许自启动",
            "i管家 → 应用管理 → 权限管理 → 自启动，允许简知自启动。",
            OemSettingsTarget.OEM_BACKGROUND_SETTINGS,
            "打开厂商后台设置",
        ),
        OemGuideStep(
            "后台耗电管理放行",
            "设置 → 电池 → 后台耗电管理 / 后台高耗电，允许简知在后台运行。",
            OemSettingsTarget.BATTERY_OPTIMIZATION,
            "打开电池设置",
        ),
        OemGuideStep(
            "多任务后台白名单",
            "最近任务里下拉或点锁定，将简知加入后台白名单。",
            OemSettingsTarget.APP_DETAILS,
            "打开应用详情",
        ),
    )
}

class OppoAdapter : OemAdapter {
    override val brand = OemBrand.OPPO
    override val displayName = "OPPO"
    override val systemName = "ColorOS"
    override val supported = true
    override val steps = listOf(
        OemGuideStep(
            "允许自启动 / 关联启动",
            "设置 → 应用 → 应用管理 → 简知 → 权限 / 启动管理，允许自启动和关联启动。",
            OemSettingsTarget.OEM_BACKGROUND_SETTINGS,
            "打开厂商后台设置",
        ),
        OemGuideStep(
            "允许后台行为",
            "应用信息 → 耗电管理 / 电池 → 允许后台行为、允许应用电池管理。",
            OemSettingsTarget.APP_DETAILS,
            "打开应用详情",
        ),
        OemGuideStep(
            "多任务锁定",
            "在最近任务中锁定简知，减少后台被清理。",
            OemSettingsTarget.BATTERY_OPTIMIZATION,
            "打开电池优化设置",
        ),
    )
}

class HonorAdapter : OemAdapter {
    override val brand = OemBrand.HONOR
    override val displayName = "荣耀"
    override val systemName = "MagicOS"
    override val supported = true
    override val steps = listOf(
        OemGuideStep(
            "应用启动管理改为手动",
            "设置 → 应用 → 应用启动管理 → 找到简知 → 关闭「自动管理」，手动打开允许自启动、允许关联启动、允许后台活动。",
            OemSettingsTarget.OEM_BACKGROUND_SETTINGS,
            "打开启动管理",
        ),
        OemGuideStep(
            "电池优化设为不限制",
            "应用信息 → 电池 → 省电管理，将简知设为不限制 / 允许后台耗电。",
            OemSettingsTarget.BATTERY_OPTIMIZATION,
            "打开电池优化设置",
        ),
        OemGuideStep(
            "多任务加锁",
            "最近任务中给简知加锁，避免被系统清理。",
            OemSettingsTarget.APP_DETAILS,
            "打开应用详情",
        ),
    )
}

class HuaweiAdapter : OemAdapter {
    override val brand = OemBrand.HUAWEI
    override val displayName = "华为"
    override val systemName = "Android / EMUI"
    override val supported = true
    override val steps = listOf(
        OemGuideStep(
            "应用启动管理改为手动",
            "设置 → 应用 → 应用启动管理 → 找到简知 → 关闭「自动管理」，手动允许自启动、关联启动、后台活动。",
            OemSettingsTarget.OEM_BACKGROUND_SETTINGS,
            "打开启动管理",
        ),
        OemGuideStep(
            "电池优化放行",
            "应用信息 → 电池 → 更多电池设置 / 电池优化，将简知设为不允许优化。",
            OemSettingsTarget.BATTERY_OPTIMIZATION,
            "打开电池优化设置",
        ),
        OemGuideStep(
            "多任务锁定",
            "最近任务中给简知加锁，减少后台被杀。",
            OemSettingsTarget.APP_DETAILS,
            "打开应用详情",
        ),
    )
}

class HarmonyAdapter : OemAdapter {
    override val brand = OemBrand.HARMONY
    override val displayName = "鸿蒙"
    override val systemName = "HarmonyOS / HarmonyOS NEXT"
    override val supported = false
    override val steps = emptyList<OemGuideStep>()
}

class DefaultAndroidAdapter : OemAdapter {
    override val brand = OemBrand.OTHER
    override val displayName = "其他 Android"
    override val systemName = "Android"
    override val supported = true
    override val steps = listOf(
        OemGuideStep(
            "检查电池优化",
            "系统设置 → 电池 → 电池优化，将简知设为不限制。",
            OemSettingsTarget.BATTERY_OPTIMIZATION,
            "打开电池优化设置",
        ),
        OemGuideStep(
            "检查应用后台设置",
            "应用信息 → 电池 / 后台限制，允许简知后台活动；不同厂商的菜单名称可能不同。",
            OemSettingsTarget.APP_DETAILS,
            "打开应用详情",
        ),
    )
}

object OemDetector {
    fun detect(identity: DeviceIdentity): OemBrand {
        val all = listOf(
            identity.manufacturer,
            identity.brand,
            identity.model,
            identity.display,
            identity.fingerprint,
            identity.hardware,
            identity.osVersion,
            identity.harmonyVersion,
        ).joinToString(" ").lowercase()

        // 鸿蒙 / HarmonyOS / OpenHarmony 优先识别，避免误入华为 EMUI 分支。
        if (identity.harmonyVersion.isNotBlank() ||
            listOf("harmonyos", "harmony", "openharmony", "ohos").any { it in all }
        ) {
            return OemBrand.HARMONY
        }

        val maker = "${identity.manufacturer} ${identity.brand}".lowercase()
        return when {
            listOf("xiaomi", "redmi", "poco").any { it in maker } -> OemBrand.XIAOMI
            listOf("vivo", "iqoo").any { it in maker } -> OemBrand.VIVO
            listOf("oppo", "realme", "oneplus").any { it in maker } -> OemBrand.OPPO
            listOf("honor", "hihonor").any { it in maker } -> OemBrand.HONOR
            "huawei" in maker -> OemBrand.HUAWEI
            else -> OemBrand.OTHER
        }
    }
}

object OemAdapterRegistry {
    private val adapters: List<OemAdapter> = listOf(
        XiaomiAdapter(),
        VivoAdapter(),
        OppoAdapter(),
        HonorAdapter(),
        HuaweiAdapter(),
        HarmonyAdapter(),
        DefaultAndroidAdapter(),
    )

    fun adapterFor(identity: DeviceIdentity): OemAdapter {
        val brand = OemDetector.detect(identity)
        return adapters.first { it.brand == brand }
    }

    fun all(): List<OemAdapter> = adapters
}