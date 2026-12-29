package com.alice.tusi.studio

import org.json.JSONArray
import org.json.JSONObject

enum class StudioPlateShape(val id: String, val label: String) {
    SQUIRCLE("squircle", "超椭圆"),
    ROUNDED("rounded", "圆角方"),
    CIRCLE("circle", "正圆"),
    TEARDROP("teardrop", "水滴");

    companion object {
        fun fromId(id: String?): StudioPlateShape =
            entries.firstOrNull { it.id == id } ?: SQUIRCLE
    }
}

enum class StudioPlateOverlay(val id: String, val label: String) {
    NONE("none", "无"),
    GLOSS_ARC("gloss_arc", "高光弧"),
    GLASS_RIM("glass_rim", "细玻描边"),
    WATER_DROPLET("droplet", "露珠穹顶"),
    PRISM("prism", "棱镜色散"),
    SUN_WINDOW("sun_window", "暖阳窗棂"),
    LIQUID_CHROME("chrome", "液银流框"),
    GOLD_FRAME("gold_frame", "鎏金细框");

    companion object {
        fun fromId(id: String?): StudioPlateOverlay =
            entries.firstOrNull { it.id == id } ?: NONE
    }
}

enum class StudioColorHarmony(val id: String, val label: String) {
    NONE("none", "原色"),
    FILM("film", "暖阳胶片"),
    MORANDI("morandi", "莫兰迪"),
    FUJI("fuji", "富士负片"),
    KODAK("kodak", "柯达金卷"),
    CYBER("cyber", "赛博冷青"),
    MATCHA("matcha", "奶油抹茶"),
    NOIR("noir", "黑银单色"),
    VAPOR("vapor", "蒸汽波"),
    NOTHING_RED("nothing_red", "Nothing红");

    companion object {
        fun fromId(id: String?): StudioColorHarmony =
            entries.firstOrNull { it.id == id } ?: NONE
    }
}

enum class StudioFgEffect(val id: String, val label: String) {
    ORIGINAL("original", "原色"),
    MONO_WHITE("mono_white", "纯白"),
    MONO_CHARCOAL("mono_charcoal", "深炭"),
    MONO_CUSTOM("mono_custom", "莫奈纯色"),
    DUOTONE_GOLD("gold", "香槟鎏金"),
    DUOTONE_CHROME("chrome", "液态铬银"),
    INK_OUTLINE("ink", "漫画描边"),
    STICKER("sticker", "贴纸白边");

    companion object {
        fun fromId(id: String?): StudioFgEffect =
            entries.firstOrNull { it.id == id } ?: ORIGINAL
    }
}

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
    BRAND_TINT("brand_tint", "跟随品牌色", 0xFF475569.toInt(), 0x26FFFFFF),
    LIQUID_GLASS("liquid_glass", "液态玻璃", 0x55FFFFFF, 0x80FFFFFF.toInt()),
    OBSIDIAN_GOLD("obsidian_gold", "黑曜鎏金", 0xFF18191D.toInt(), 0xCCD8B268.toInt()),
    GRADIENT_AURORA("aurora", "极光玻璃", 0xFF38BDF8.toInt(), 0x70FFFFFF),
    KEYCAP("keycap", "立体键帽", 0xFF2B2F38.toInt(), 0x4DFFFFFF),
    OUTLINE_NEON("outline_neon", "极简线框", 0x181E293B, 0xE638BDF8.toInt()),
    CUSTOM_COLOR("custom", "自定义色", 0xFF3B6DF6.toInt(), 0x33FFFFFF);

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
    val contrast: Int = 0, // -30..30
    val hueShift: Int = 0, // -180..180
    val opacityPercent: Int = 100, // 40..100
    val fgEffect: StudioFgEffect = StudioFgEffect.ORIGINAL,
    val fgAccentArgb: Int = 0xFF5B8DEF.toInt(),
    val emboss: Int = 0, // 0..100
    val glow: Int = 0, // 0..100
    val shadow: Int = 0, // 0..100
    val harmony: StudioColorHarmony = StudioColorHarmony.NONE,
    val harmonyStrength: Int = 75, // 0..100
) {
    val isIdentity: Boolean
        get() = scalePercent == 100 &&
            brightness == 0 &&
            saturation == 100 &&
            warmth == 0 &&
            contrast == 0 &&
            hueShift == 0 &&
            opacityPercent == 100 &&
            fgEffect == StudioFgEffect.ORIGINAL &&
            emboss == 0 &&
            glow == 0 &&
            shadow == 0 &&
            harmony == StudioColorHarmony.NONE
}

data class StudioBackdropConfig(
    val preset: StudioBackdropPreset = StudioBackdropPreset.NONE,
    val foregroundScalePercent: Int = 82, // 55..100
    val shape: StudioPlateShape = StudioPlateShape.SQUIRCLE,
    val cornerPercent: Int = 26, // 8..50
    val customColorArgb: Int = 0xFF3B6DF6.toInt(),
    val overlay: StudioPlateOverlay = StudioPlateOverlay.NONE,
    val overlayStrength: Int = 72, // 0..100
) {
    val isEnabled: Boolean get() = preset != StudioBackdropPreset.NONE
    val hasVisualEffect: Boolean get() = isEnabled || overlay != StudioPlateOverlay.NONE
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

    data object MaskedOriginal : IconOverride()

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
        MaskedOriginal -> JSONObject()
            .put("type", "masked")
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
            "masked" -> MaskedOriginal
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
            .put("contrast", tone.contrast)
            .put("hueShift", tone.hueShift)
            .put("opacityPercent", tone.opacityPercent)
            .put("fgEffect", tone.fgEffect.id)
            .put("fgAccentArgb", tone.fgAccentArgb)
            .put("emboss", tone.emboss)
            .put("glow", tone.glow)
            .put("shadow", tone.shadow)
            .put("harmony", tone.harmony.id)
            .put("harmonyStrength", tone.harmonyStrength)
        val bgObj = JSONObject()
            .put("preset", backdrop.preset.id)
            .put("foregroundScalePercent", backdrop.foregroundScalePercent)
            .put("shape", backdrop.shape.id)
            .put("cornerPercent", backdrop.cornerPercent)
            .put("customColorArgb", backdrop.customColorArgb)
            .put("overlay", backdrop.overlay.id)
            .put("overlayStrength", backdrop.overlayStrength)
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
                    contrast = toneObj.optInt("contrast", 0).coerceIn(-30, 30),
                    hueShift = toneObj.optInt("hueShift", 0).coerceIn(-180, 180),
                    opacityPercent = toneObj.optInt("opacityPercent", 100).coerceIn(40, 100),
                    fgEffect = StudioFgEffect.fromId(toneObj.optString("fgEffect")),
                    fgAccentArgb = toneObj.optInt("fgAccentArgb", 0xFF5B8DEF.toInt()),
                    emboss = toneObj.optInt("emboss", 0).coerceIn(0, 100),
                    glow = toneObj.optInt("glow", 0).coerceIn(0, 100),
                    shadow = toneObj.optInt("shadow", 0).coerceIn(0, 100),
                    harmony = StudioColorHarmony.fromId(toneObj.optString("harmony")),
                    harmonyStrength = toneObj.optInt("harmonyStrength", 75).coerceIn(0, 100),
                )
            } else {
                StudioToneConfig()
            }
            val bgObj = obj.optJSONObject("backdrop")
            val bg = if (bgObj != null) {
                StudioBackdropConfig(
                    preset = StudioBackdropPreset.fromId(bgObj.optString("preset")),
                    foregroundScalePercent = bgObj.optInt("foregroundScalePercent", 82).coerceIn(55, 100),
                    shape = StudioPlateShape.fromId(bgObj.optString("shape")),
                    cornerPercent = bgObj.optInt("cornerPercent", 26).coerceIn(8, 50),
                    customColorArgb = bgObj.optInt("customColorArgb", 0xFF3B6DF6.toInt()),
                    overlay = StudioPlateOverlay.fromId(bgObj.optString("overlay")),
                    overlayStrength = bgObj.optInt("overlayStrength", 72).coerceIn(0, 100),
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
