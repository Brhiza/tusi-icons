package com.alice.toast.assistant.vendor

private data class SimpleVendorAdapter(
    override val id: VendorId,
    override val displayName: String,
    override val authRequirement: VendorAuthRequirement,
    override val supportedExtensions: Set<String>,
    override val implemented: Boolean,
    override val statusSummary: String,
) : VendorAdapter

object VendorRegistry {
    val vivoAdapter: VendorAdapter = SimpleVendorAdapter(
        id = VendorId.VIVO,
        displayName = "vivo / iQOO（OriginOS）",
        authRequirement = VendorAuthRequirement.REQUIRED_FOR_INSTALL,
        supportedExtensions = setOf("itz"),
        implemented = true,
        statusSummary = "已支持占位热替换与备份还原",
    )

    private val huaweiAdapter: VendorAdapter = SimpleVendorAdapter(
        id = VendorId.HUAWEI,
        displayName = "华为（EMUI 10–12 / 鸿蒙 2–4）",
        authRequirement = VendorAuthRequirement.NONE,
        supportedExtensions = setOf("hwt"),
        implemented = true,
        statusSummary = "支持直写 Huawei/Themes/ (.hwt)",
    )

    private val huaweiHarmonyNextAdapter: VendorAdapter = SimpleVendorAdapter(
        id = VendorId.HUAWEI,
        displayName = "华为（HarmonyOS 5–6 / NEXT）",
        authRequirement = VendorAuthRequirement.NONE,
        supportedExtensions = emptySet(),
        implemented = false,
        statusSummary = "纯血鸿蒙 5/6 暂不支持第三方本地 .hwt 主题包导入",
    )

    private val honorAdapter: VendorAdapter = SimpleVendorAdapter(
        id = VendorId.HONOR,
        displayName = "荣耀（MagicOS 7–11）",
        authRequirement = VendorAuthRequirement.OPTIONAL,
        supportedExtensions = setOf("hnt"),
        implemented = true,
        statusSummary = "支持直写 Honor/Themes/ / 可选 Shizuku 沙盒 (.hnt，≤96 MB)",
    )

    private val oppoAdapter: VendorAdapter = SimpleVendorAdapter(
        id = VendorId.OPPO,
        displayName = "OPPO / 一加 / 真我（ColorOS 12–17）",
        authRequirement = VendorAuthRequirement.NONE,
        supportedExtensions = setOf("apk", "theme"),
        implemented = true,
        statusSummary = "免授权 · 原生 APK 零试用 + .theme 导出",
    )

    private val xiaomiAdapter: VendorAdapter = SimpleVendorAdapter(
        id = VendorId.XIAOMI,
        displayName = "小米 / Redmi（澎湃 OS 1–4 / MIUI）",
        authRequirement = VendorAuthRequirement.OPTIONAL,
        supportedExtensions = setOf("mtz", "zip"),
        implemented = false,
        statusSummary = "预留接入 .mtz（澎湃 1–4）与 Root 挂载包导出",
    )

    private val genericAdapter: VendorAdapter = SimpleVendorAdapter(
        id = VendorId.GENERIC,
        displayName = "通用 Android",
        authRequirement = VendorAuthRequirement.NONE,
        supportedExtensions = setOf("itz", "zip"),
        implemented = false,
        statusSummary = "支持浏览、导入与从已装吐司包合成主题",
    )

    fun allAdapters(): List<VendorAdapter> = listOf(
        vivoAdapter,
        huaweiAdapter,
        honorAdapter,
        oppoAdapter,
        xiaomiAdapter,
        genericAdapter,
    )

    fun adapterFor(detected: DetectedDeviceVendor): VendorAdapter = when (detected.vendorId) {
        VendorId.VIVO -> vivoAdapter
        VendorId.HUAWEI -> if (detected.isHarmonyNext) huaweiHarmonyNextAdapter else huaweiAdapter
        VendorId.HONOR -> honorAdapter
        VendorId.OPPO -> oppoAdapter
        VendorId.XIAOMI -> xiaomiAdapter
        VendorId.GENERIC -> genericAdapter
    }

    fun adapterForId(vendorId: VendorId): VendorAdapter = when (vendorId) {
        VendorId.VIVO -> vivoAdapter
        VendorId.HUAWEI -> huaweiAdapter
        VendorId.HONOR -> honorAdapter
        VendorId.OPPO -> oppoAdapter
        VendorId.XIAOMI -> xiaomiAdapter
        VendorId.GENERIC -> genericAdapter
    }
}
