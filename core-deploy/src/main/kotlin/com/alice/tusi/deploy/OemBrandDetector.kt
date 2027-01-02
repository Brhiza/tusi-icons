package com.alice.tusi.deploy

import android.os.Build
import java.util.Locale

enum class OemBrand {
    VIVO,
    HUAWEI,
    HONOR,
    OPPO,
    XIAOMI,
    SAMSUNG,
    GENERIC,
}

/**
 * Pure brand classification using public Build fields only (zero SystemProperties reflection).
 */
object OemBrandDetector {
    fun detect(brandRaw: String?, manufacturerRaw: String?): OemBrand {
        val brand = brandRaw.orEmpty().trim().lowercase(Locale.ROOT)
        val maker = manufacturerRaw.orEmpty().trim().lowercase(Locale.ROOT)
        val combined = "$brand $maker"
        return when {
            "vivo" in combined || "iqoo" in combined -> OemBrand.VIVO
            "xiaomi" in combined || "redmi" in combined || "poco" in combined || "blackshark" in combined -> OemBrand.XIAOMI
            "honor" in combined || "hihonor" in combined -> OemBrand.HONOR
            "huawei" in combined -> OemBrand.HUAWEI
            "oppo" in combined || "oneplus" in combined || "realme" in combined || "oplus" in combined -> OemBrand.OPPO
            "samsung" in combined -> OemBrand.SAMSUNG
            else -> OemBrand.GENERIC
        }
    }

    fun detectCurrent(): OemBrand = detect(Build.BRAND, Build.MANUFACTURER)
}
