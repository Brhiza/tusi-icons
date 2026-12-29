package com.alice.tusi.studio

import org.json.JSONArray
import org.json.JSONObject

enum class StudioBackdropPreset(
    val id: String,
    val label: String,
    val fillArgb: Int,
    val borderArgb: Int,
) {
    NONE("none", "透明原样", 0x00000000, 0x00000000),
    CERAMIC_WHITE("ceramic_white", "浅瓷白", 0xFFFBF9F6.toInt(), 0x1A000000),
    WARM_CREAM("warm_cream", "暖米白", 0xFFF4EDE2.toInt(), 0x1F5D4028),
    FROST_GRAY("frost_gray", "磨砂灰", 0xFFE6E9EE.toInt(), 0x1C0F172A),
    DARK_CHARCOAL("dark_charcoal", "深炭黑", 0xFF202226.toInt(), 0x33FFFFFF),
    BRAND_TINT("brand_tint", "跟随品牌色", 0xFF475569.toInt(), 0x26FFFFFF);

    companion object {
        fun fromId(id: String?): StudioBackdropPreset =
            entries.firstOrNull { it.id == id } ?: NONE
    }
}

data class StudioToneConfig(
    val scalePercent: Int = 100, // 70..120
    val brightness: Int = 0, // -40..40
    val saturation: Int = 100, // 0..160
    val warmth: Int = 0, // -30..30
) {
    val isIdentity: Boolean
        get() = scalePercent == 100 && brightness == 0 && saturation == 100 && warmth == 0
}

data class StudioBackdropConfig(
    val preset: StudioBackdropPreset = StudioBackdropPreset.NONE,
    val foregroundScalePercent: Int = 82, // 55..100
) {
    val isEnabled: Boolean get() = preset != StudioBackdropPreset.NONE
}

sealed class IconOverride {
    data class StyleIcon(
        val styleId: String,
        val iconId: String,
        val useSeries: Boolean = false,
    ) : IconOverride()

    data class GenericIcon(
        val styleId: String,
        val genericId: String,
    ) : IconOverride()

    data class LocalImage(
        val fileName: String,
    ) : IconOverride()

    data object KeepOriginal : IconOverride()

    fun toJson(): JSONObject = when (this) {
        is StyleIcon -> JSONObject()
            .put("type", "style")
            .put("styleId", styleId)
            .put("iconId", iconId)
            .put("useSeries", useSeries)
        is GenericIcon -> JSONObject()
            .put("type", "generic")
            .put("styleId", styleId)
            .put("genericId", genericId)
        is LocalImage -> JSONObject()
            .put("type", "local")
            .put("fileName", fileName)
        KeepOriginal -> JSONObject()
            .put("type", "original")
    }

    companion object {
        fun fromJson(obj: JSONObject): IconOverride? = when (obj.optString("type")) {
            "style" -> {
                val style = obj.optString("styleId").trim()
                val icon = obj.optString("iconId").trim()
                if (style.isEmpty() || icon.isEmpty()) null
                else StyleIcon(style, icon, obj.optBoolean("useSeries", false))
            }
            "generic" -> {
                val style = obj.optString("styleId").trim()
                val gid = obj.optString("genericId").trim()
                if (style.isEmpty() || gid.isEmpty()) null
                else GenericIcon(style, gid)
            }
            "local" -> {
                val file = obj.optString("fileName").trim()
                if (file.isEmpty() || file.contains('/') || file.contains("..")) null
                else LocalImage(file)
            }
            "original" -> KeepOriginal
            else -> null
        }
    }
}

data class MixRecipe(
    val id: String,
    val name: String,
    val primaryStyleId: String = "toast",
    val overrides: Map<String, IconOverride> = emptyMap(),
    val enabledSeries: Set<String> = emptySet(),
    val enableRegionBadge: Boolean = false,
    val tone: StudioToneConfig = StudioToneConfig(),
    val backdrop: StudioBackdropConfig = StudioBackdropConfig(),
    val unadaptedMask: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    fun toJsonString(): String {
        val ovObj = JSONObject()
        overrides.forEach { (k, v) -> ovObj.put(k, v.toJson()) }
        val seriesArr = JSONArray()
        enabledSeries.sorted().forEach { seriesArr.put(it) }
        val toneObj = JSONObject()
            .put("scalePercent", tone.scalePercent)
            .put("brightness", tone.brightness)
            .put("saturation", tone.saturation)
            .put("warmth", tone.warmth)
        val bgObj = JSONObject()
            .put("preset", backdrop.preset.id)
            .put("foregroundScalePercent", backdrop.foregroundScalePercent)
        return JSONObject()
            .put("schemaVersion", 1)
            .put("id", id)
            .put("name", name)
            .put("primaryStyleId", primaryStyleId)
            .put("overrides", ovObj)
            .put("enabledSeries", seriesArr)
            .put("enableRegionBadge", enableRegionBadge)
            .put("tone", toneObj)
            .put("backdrop", bgObj)
            .put("unadaptedMask", unadaptedMask)
            .put("updatedAtMs", updatedAtMs)
            .toString(2)
    }

    fun fingerprint(): String {
        val raw = "${primaryStyleId}|${overrides.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" }}|" +
            "${enabledSeries.sorted().joinToString(",")}|$enableRegionBadge|$tone|$backdrop|$unadaptedMask"
        return raw.hashCode().toString(16)
    }

    companion object {
        fun fromJsonString(jsonText: String, fallbackId: String = "default"): MixRecipe {
            val obj = JSONObject(jsonText)
            val ovMap = LinkedHashMap<String, IconOverride>()
            val ovObj = obj.optJSONObject("overrides")
            if (ovObj != null) {
                val keys = ovObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val vObj = ovObj.optJSONObject(k) ?: continue
                    val parsed = IconOverride.fromJson(vObj) ?: continue
                    ovMap[k] = parsed
                }
            }
            val series = LinkedHashSet<String>()
            val seriesArr = obj.optJSONArray("enabledSeries")
            if (seriesArr != null) {
                for (i in 0 until seriesArr.length()) {
                    val s = seriesArr.optString(i).trim()
                    if (s.isNotEmpty()) series.add(s)
                }
            }
            val toneObj = obj.optJSONObject("tone")
            val tone = if (toneObj != null) {
                StudioToneConfig(
                    scalePercent = toneObj.optInt("scalePercent", 100).coerceIn(70, 120),
                    brightness = toneObj.optInt("brightness", 0).coerceIn(-40, 40),
                    saturation = toneObj.optInt("saturation", 100).coerceIn(0, 160),
                    warmth = toneObj.optInt("warmth", 0).coerceIn(-30, 30),
                )
            } else {
                StudioToneConfig()
            }
            val bgObj = obj.optJSONObject("backdrop")
            val bg = if (bgObj != null) {
                StudioBackdropConfig(
                    preset = StudioBackdropPreset.fromId(bgObj.optString("preset")),
                    foregroundScalePercent = bgObj.optInt("foregroundScalePercent", 82).coerceIn(55, 100),
                )
            } else {
                StudioBackdropConfig()
            }
            val id = obj.optString("id").trim().ifEmpty { fallbackId }
                .replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val name = obj.optString("name").trim().ifEmpty { "默认方案" }
            val primary = obj.optString("primaryStyleId").trim().ifEmpty { "toast" }
            return MixRecipe(
                id = id,
                name = name,
                primaryStyleId = primary,
                overrides = ovMap,
                enabledSeries = series,
                enableRegionBadge = obj.optBoolean("enableRegionBadge", false),
                tone = tone,
                backdrop = bg,
                unadaptedMask = obj.optBoolean("unadaptedMask", false),
                updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis()),
            )
        }
    }
}
