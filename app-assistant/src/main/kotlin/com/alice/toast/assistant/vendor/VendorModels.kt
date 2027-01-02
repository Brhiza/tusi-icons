package com.alice.toast.assistant.vendor

object VendorFeatureFlags {
    const val MULTI_OEM_ENABLED: Boolean = false
}

enum class VendorId(val label: String, val formatHint: String) {
    VIVO("vivo / iQOO", ".itz"),
    HUAWEI("华为", ".hwt"),
    HONOR("荣耀", ".hnt"),
    OPPO("OPPO / 一加 / 真我", "APK / .theme"),
    XIAOMI("小米 / Redmi", ".mtz / Magisk"),
    GENERIC("通用 Android", "APK / .zip"),
}

enum class VendorAuthRequirement {
    REQUIRED_FOR_INSTALL,
    OPTIONAL,
    NONE,
}

data class DetectedDeviceVendor(
    val vendorId: VendorId,
    val manufacturer: String,
    val brand: String,
    val model: String,
    val osSummary: String,
    val isHarmonyNext: Boolean = false,
)

interface VendorAdapter {
    val id: VendorId
    val displayName: String
    val authRequirement: VendorAuthRequirement
    val supportedExtensions: Set<String>
    val implemented: Boolean
    val statusSummary: String
}
