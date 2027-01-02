package com.alice.toast.assistant.vendor

import android.os.Build
import com.alice.tusi.deploy.OemBrand
import com.alice.tusi.deploy.OemBrandDetector
import iconkit.ThemeArchive

object DeviceVendorDetector {
    fun detectCurrentDevice(shellProps: Map<String, String> = emptyMap()): DetectedDeviceVendor {
        val propKeys = listOf(
            "hw_sc.build.platform.version",
            "ro.build.ohos.version",
            "ro.build.version.emui",
            "ro.vivo.os.build.display.id",
            "ro.vivo.os.version",
            "ro.mi.os.version.name",
            "ro.mi.os.version.code",
            "ro.miui.ui.version.name",
            "ro.miui.ui.version.code",
            "ro.oplus.theme.version",
            "ro.build.version.opporom",
            "ro.build.version.oplusrom",
            "ro.build.version.magic",
        )
        val merged = LinkedHashMap<String, String>(shellProps)
        for (key in propKeys) {
            if (merged[key].isNullOrBlank()) {
                val value = readSystemPropertyFallback(key)
                if (value.isNotBlank()) merged[key] = value
            }
        }
        return detectVendor(
            manufacturer = Build.MANUFACTURER.orEmpty(),
            brand = Build.BRAND.orEmpty(),
            model = Build.MODEL.orEmpty(),
            displayId = Build.DISPLAY.orEmpty(),
            props = merged,
        )
    }

    private fun readSystemPropertyFallback(key: String): String = runCatching {
        val cls = Class.forName("android.os.SystemProperties")
        val get = cls.getMethod("get", String::class.java, String::class.java)
        (get.invoke(null, key, "") as? String).orEmpty()
    }.getOrDefault("")
}

internal fun detectVendor(
    manufacturer: String,
    brand: String,
    model: String,
    displayId: String,
    props: Map<String, String> = emptyMap(),
): DetectedDeviceVendor {
    val maker = manufacturer.trim().lowercase()
    val br = brand.trim().lowercase()
    val combined = "$maker $br"
    val harmonyPlatform = props["hw_sc.build.platform.version"].orEmpty().trim()
    val ohosVersion = props["ro.build.ohos.version"].orEmpty().trim()
    val emuiVersion = props["ro.build.version.emui"].orEmpty().trim()
    val harmonyMajor = Regex("""^(\d+)""").find(harmonyPlatform)?.groupValues?.getOrNull(1)?.toIntOrNull()
    val isHarmonyNext = (harmonyMajor != null && harmonyMajor >= 5) ||
        (ohosVersion.isNotBlank() && !displayId.contains("EMUI", ignoreCase = true) && harmonyMajor == null)

    val vendorId = when (OemBrandDetector.detect(brand, manufacturer)) {
        OemBrand.VIVO -> VendorId.VIVO
        OemBrand.HONOR -> VendorId.HONOR
        OemBrand.HUAWEI -> VendorId.HUAWEI
        OemBrand.OPPO -> VendorId.OPPO
        OemBrand.XIAOMI -> VendorId.XIAOMI
        OemBrand.SAMSUNG, OemBrand.GENERIC -> VendorId.GENERIC
    }

    val osSummary = when (vendorId) {
        VendorId.VIVO -> props["ro.vivo.os.build.display.id"]?.takeIf { it.isNotBlank() }
            ?: props["ro.vivo.os.version"]?.takeIf { it.isNotBlank() }
            ?: displayId
        VendorId.HUAWEI -> when {
            isHarmonyNext -> "HarmonyOS NEXT ${harmonyPlatform.ifBlank { ohosVersion }}".trim()
            else -> ThemeArchive.detectHuaweiOsLabel(harmonyPlatform, emuiVersion).ifBlank { displayId }
        }
        VendorId.HONOR -> ThemeArchive.detectHonorOsLabel(props["ro.build.version.magic"].orEmpty())
            .ifBlank { displayId }
        VendorId.OPPO -> formatColorOsSummary(
            oplusRom = props["ro.build.version.oplusrom"].orEmpty(),
            oppoRom = props["ro.build.version.opporom"].orEmpty(),
            themeVer = props["ro.oplus.theme.version"].orEmpty(),
            fallback = displayId,
        )
        VendorId.XIAOMI -> props["ro.mi.os.version.name"]?.takeIf { it.isNotBlank() }
            ?: props["ro.miui.ui.version.name"]?.takeIf { it.isNotBlank() }
            ?: displayId
        VendorId.GENERIC -> displayId
    }

    return DetectedDeviceVendor(
        vendorId = vendorId,
        manufacturer = manufacturer,
        brand = brand,
        model = model,
        osSummary = osSummary,
        isHarmonyNext = vendorId == VendorId.HUAWEI && isHarmonyNext,
    )
}

private fun formatColorOsSummary(
    oplusRom: String,
    oppoRom: String,
    themeVer: String,
    fallback: String,
): String {
    val rom = oplusRom.trim().ifBlank { oppoRom.trim() }
    if (rom.isNotEmpty()) {
        val stripped = rom.replace(Regex("""(?i)^ColorOS\s*[_-]?\s*"""), "").trim()
        return if (stripped.isEmpty()) "ColorOS" else "ColorOS $stripped"
    }
    val tv = themeVer.trim()
    if (tv.matches(Regex("""^\d{4,6}$""")) && tv.length >= 5) {
        return "ColorOS ${tv.substring(0, 2)}"
    }
    return fallback
}
