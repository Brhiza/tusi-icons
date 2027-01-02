package com.alice.tusi.studio

import com.alice.tusi.catalog.OriginalsCatalogStore
import com.alice.tusi.catalog.SecurityIo
import com.alice.tusi.catalog.normalizeStyleId
import org.json.JSONArray
import org.json.JSONObject

private val SAFE_STUDIO_ID_RE = Regex("^[a-z0-9_]+$")
private val SAFE_LOCAL_PNG_RE = Regex("^[A-Za-z0-9_-]+\\.png$")
private val SAFE_PLATE_ASSET_RE = Regex("^(?:[a-z0-9_]+|custom:plate_[A-Za-z0-9_-]+\\.png)$")
private val SAFE_EXPORT_PKG_RE = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")
private const val MAX_RECIPE_NAME_LEN = 40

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

enum class StudioPlateOverlay(val id: String, val label: String, val assetName: String? = null) {
    NONE("none", "无"),
    RAINDROPS("raindrops", "雨滴水珠", "raindrops"),
    GOLD_FLAKES("gold_flakes", "洒金箔片", "gold_flakes"),
    FROST_RIM("frost_rim", "霜白冰边", "frost_rim"),
    VINTAGE_FILM("vintage_film", "复古胶片", "vintage_film"),
    WATER_DROPLET("dew_dome", "露珠穹顶", "dew_dome"),
    PRISM("prism_crystal", "棱镜色散", "prism_crystal"),
    SUN_WINDOW("sun_window", "暖阳窗棂", "sun_window"),
    LIQUID_CHROME("liquid_chrome", "液银流框", "liquid_chrome"),
    OPAL_PEARL("opal_pearl", "贝母流光", "opal_pearl"),
    AMBER_CAUSTIC("amber_caustic", "琥珀流金", "amber_caustic"),
    GLOSS_ARC("gloss_arc", "经典高光弧"),
    GLASS_RIM("glass_rim", "细玻描边");

    companion object {
        fun fromId(id: String?): StudioPlateOverlay = when (id) {
            "droplet" -> WATER_DROPLET
            "prism" -> PRISM
            "chrome" -> LIQUID_CHROME
            else -> entries.firstOrNull { it.id == id } ?: NONE
        }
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
    IMAGE_PLATE("image_plate", "实拍材质", 0x00000000, 0x00000000),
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
    val plateAssetId: String = "",
    val overlay: StudioPlateOverlay = StudioPlateOverlay.NONE,
    val overlayStrength: Int = 72, // 0..100
) {
    val isEnabled: Boolean get() = preset != StudioBackdropPreset.NONE &&
        (preset != StudioBackdropPreset.IMAGE_PLATE || plateAssetId.isNotBlank())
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

    data class OriginalIcon(
        val styleId: String,
        val originalRef: String,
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
        is OriginalIcon -> JSONObject()
            .put("type", "official_original")
            .put("styleId", styleId)
            .put("originalRef", originalRef)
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
                val normStyle = normalizeStyleId(style)
                if (!SAFE_STUDIO_ID_RE.matches(normStyle) || !SAFE_STUDIO_ID_RE.matches(icon)) null
                else StyleIcon(style, icon, obj.optBoolean("useSeries", false))
            }
            "generic" -> {
                val style = obj.optString("styleId").trim()
                val gid = obj.optString("genericId").trim()
                val normStyle = normalizeStyleId(style)
                if (!SAFE_STUDIO_ID_RE.matches(normStyle) || !SAFE_STUDIO_ID_RE.matches(gid)) null
                else GenericIcon(style, gid)
            }
            "local" -> {
                val file = obj.optString("fileName").trim()
                if (!SAFE_LOCAL_PNG_RE.matches(file)) null
                else LocalImage(file)
            }
            "official_original" -> {
                val style = obj.optString("styleId").trim()
                val ref = obj.optString("originalRef").trim()
                val normStyle = normalizeStyleId(style)
                if (!SAFE_STUDIO_ID_RE.matches(normStyle) || !OriginalsCatalogStore.isValidOriginalRef(ref)) null
                else OriginalIcon(style, ref)
            }
            "masked" -> MaskedOriginal
            "original" -> KeepOriginal
            else -> null
        }
    }
}

/**
 * Recipe storing global DIY appearance plus strictly isolated per-style icon overrides & series.
 * Legacy top-level `overrides` and `enabledSeries` remain supported as fallback for `primaryStyleId`.
 */
data class MixRecipe(
    val id: String,
    val name: String,
    val primaryStyleId: String = "toast",
    val overrides: Map<String, IconOverride> = emptyMap(),
    val enabledSeries: Set<String> = emptySet(),
    val overridesByStyle: Map<String, Map<String, IconOverride>> = emptyMap(),
    val enabledSeriesByStyle: Map<String, Set<String>> = emptyMap(),
    val preferOriginalsByStyle: Map<String, Boolean> = emptyMap(),
    val enableRegionBadge: Boolean = false,
    val regionOverrides: Map<String, Boolean> = emptyMap(),
    val appearanceCode: String = "",
    val appearanceCodeByStyle: Map<String, String> = emptyMap(),
    val tone: StudioToneConfig = StudioToneConfig(),
    val backdrop: StudioBackdropConfig = StudioBackdropConfig(),
    val unadaptedMask: Boolean = false,
    val unadaptedMaskByStyle: Map<String, Boolean> = emptyMap(),
    val exportAppLabel: String = "",
    val exportPackageName: String = "",
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    fun appearanceCodeFor(styleId: String = primaryStyleId): String {
        val norm = normalizeStyleId(styleId)
        val scoped = appearanceCodeByStyle[norm]
        if (scoped != null) return scoped
        return if (norm == normalizeStyleId(primaryStyleId)) appearanceCode else ""
    }

    fun withAppearanceCodeFor(styleId: String, code: String): MixRecipe {
        val norm = normalizeStyleId(styleId)
        val clean = code.trim()
        val nextMap = LinkedHashMap(appearanceCodeByStyle)
        if (clean.isEmpty()) nextMap.remove(norm) else nextMap[norm] = clean
        return copy(
            appearanceCodeByStyle = nextMap,
            appearanceCode = if (norm == normalizeStyleId(primaryStyleId)) clean else appearanceCode,
        )
    }

    fun unadaptedMaskFor(styleId: String = primaryStyleId): Boolean {
        val norm = normalizeStyleId(styleId)
        val scoped = unadaptedMaskByStyle[norm]
        if (scoped != null) return scoped
        return if (norm == normalizeStyleId(primaryStyleId)) unadaptedMask else false
    }

    fun withUnadaptedMaskFor(styleId: String, enabled: Boolean): MixRecipe {
        val norm = normalizeStyleId(styleId)
        val nextMap = LinkedHashMap(unadaptedMaskByStyle)
        if (enabled) nextMap[norm] = true else nextMap.remove(norm)
        return copy(
            unadaptedMaskByStyle = nextMap,
            unadaptedMask = if (norm == normalizeStyleId(primaryStyleId)) enabled else unadaptedMask,
        )
    }

    fun withPrimaryStyle(styleId: String): MixRecipe {
        val prevNorm = normalizeStyleId(primaryStyleId)
        val nextNorm = normalizeStyleId(styleId)
        if (prevNorm == nextNorm && primaryStyleId == styleId) return this

        val nextAppMap = LinkedHashMap(appearanceCodeByStyle)
        val prevCode = appearanceCodeFor(prevNorm).trim()
        if (prevCode.isEmpty()) nextAppMap.remove(prevNorm) else nextAppMap[prevNorm] = prevCode

        val nextMaskMap = LinkedHashMap(unadaptedMaskByStyle)
        if (unadaptedMaskFor(prevNorm)) nextMaskMap[prevNorm] = true else nextMaskMap.remove(prevNorm)

        val targetCode = nextAppMap[nextNorm].orEmpty()
        val targetMask = nextMaskMap[nextNorm] == true
        return copy(
            primaryStyleId = styleId,
            appearanceCodeByStyle = nextAppMap,
            appearanceCode = targetCode,
            unadaptedMaskByStyle = nextMaskMap,
            unadaptedMask = targetMask,
        )
    }
    fun overridesFor(styleId: String = primaryStyleId): Map<String, IconOverride> {
        val norm = normalizeStyleId(styleId)
        val scoped = overridesByStyle[norm]
        if (scoped != null) return scoped
        return if (norm == normalizeStyleId(primaryStyleId)) overrides else emptyMap()
    }

    fun enabledSeriesFor(styleId: String = primaryStyleId): Set<String> {
        val norm = normalizeStyleId(styleId)
        val scoped = enabledSeriesByStyle[norm]
        if (scoped != null) return scoped
        return if (norm == normalizeStyleId(primaryStyleId)) enabledSeries else emptySet()
    }

    fun preferOriginalsFor(styleId: String = primaryStyleId): Boolean {
        val norm = normalizeStyleId(styleId)
        if (OriginalsCatalogStore.originalsPoolKeyForStyle(norm) == null) return false
        return preferOriginalsByStyle[norm] == true
    }

    fun withPreferOriginalsFor(styleId: String, enabled: Boolean): MixRecipe {
        val norm = normalizeStyleId(styleId)
        val next = LinkedHashMap(preferOriginalsByStyle)
        if (enabled && OriginalsCatalogStore.originalsPoolKeyForStyle(norm) != null) {
            next[norm] = true
        } else {
            next.remove(norm)
        }
        return copy(preferOriginalsByStyle = next)
    }

    fun isRegionBadgeEnabledFor(packageName: String): Boolean =
        regionOverrides[packageName] ?: enableRegionBadge

    fun withRegionBadgeForPackage(packageName: String, enabled: Boolean): MixRecipe {
        val next = LinkedHashMap(regionOverrides)
        if (enabled == enableRegionBadge) next.remove(packageName) else next[packageName] = enabled
        return copy(regionOverrides = next)
    }

    fun withGlobalRegionBadge(enabled: Boolean): MixRecipe =
        copy(enableRegionBadge = enabled, regionOverrides = emptyMap())

    fun withOverridesFor(styleId: String, next: Map<String, IconOverride>): MixRecipe {
        val norm = normalizeStyleId(styleId)
        val nextMap = LinkedHashMap(overridesByStyle)
        nextMap[norm] = LinkedHashMap(next)
        return copy(
            overridesByStyle = nextMap,
            overrides = if (norm == normalizeStyleId(primaryStyleId)) emptyMap() else overrides,
        )
    }

    fun withEnabledSeriesFor(styleId: String, next: Set<String>): MixRecipe {
        val norm = normalizeStyleId(styleId)
        val nextMap = LinkedHashMap(enabledSeriesByStyle)
        nextMap[norm] = LinkedHashSet(next)
        return copy(
            enabledSeriesByStyle = nextMap,
            enabledSeries = if (norm == normalizeStyleId(primaryStyleId)) emptySet() else enabledSeries,
        )
    }

    fun toJsonString(): String {
        val normPrimary = normalizeStyleId(primaryStyleId)
        val mergedOvByStyle = LinkedHashMap<String, Map<String, IconOverride>>()
        overridesByStyle.forEach { (k, v) -> mergedOvByStyle[normalizeStyleId(k)] = v }
        if (!mergedOvByStyle.containsKey(normPrimary) && overrides.isNotEmpty()) {
            mergedOvByStyle[normPrimary] = overrides
        }
        val ovByStyleObj = JSONObject()
        mergedOvByStyle.forEach { (sid, map) ->
            val inner = JSONObject()
            map.forEach { (comp, ov) -> inner.put(comp, ov.toJson()) }
            ovByStyleObj.put(sid, inner)
        }

        val mergedSeriesByStyle = LinkedHashMap<String, Set<String>>()
        enabledSeriesByStyle.forEach { (k, v) -> mergedSeriesByStyle[normalizeStyleId(k)] = v }
        if (!mergedSeriesByStyle.containsKey(normPrimary) && enabledSeries.isNotEmpty()) {
            mergedSeriesByStyle[normPrimary] = enabledSeries
        }
        val seriesByStyleObj = JSONObject()
        mergedSeriesByStyle.forEach { (sid, set) ->
            val arr = JSONArray()
            set.sorted().forEach { arr.put(it) }
            seriesByStyleObj.put(sid, arr)
        }

        val activeOvObj = JSONObject()
        overridesFor(normPrimary).forEach { (k, v) -> activeOvObj.put(k, v.toJson()) }
        val activeSeriesArr = JSONArray()
        enabledSeriesFor(normPrimary).sorted().forEach { activeSeriesArr.put(it) }

        val preferOrigObj = JSONObject()
        preferOriginalsByStyle.forEach { (rawKey, enabled) ->
            val sid = normalizeStyleId(rawKey)
            if (enabled && OriginalsCatalogStore.originalsPoolKeyForStyle(sid) != null) {
                preferOrigObj.put(sid, true)
            }
        }
        val regionOvObj = JSONObject()
        regionOverrides.forEach { (pkg, enabled) ->
            if (pkg.isNotBlank()) regionOvObj.put(pkg, enabled)
        }

        val mergedAppByStyle = LinkedHashMap<String, String>()
        appearanceCodeByStyle.forEach { (k, v) ->
            val clean = v.trim()
            if (clean.isNotEmpty()) mergedAppByStyle[normalizeStyleId(k)] = clean
        }
        if (!mergedAppByStyle.containsKey(normPrimary) && appearanceCode.isNotBlank()) {
            mergedAppByStyle[normPrimary] = appearanceCode.trim()
        }
        val appByStyleObj = JSONObject()
        mergedAppByStyle.forEach { (sid, code) -> appByStyleObj.put(sid, code) }

        val mergedMaskByStyle = LinkedHashMap<String, Boolean>()
        unadaptedMaskByStyle.forEach { (k, v) ->
            if (v) mergedMaskByStyle[normalizeStyleId(k)] = true
        }
        if (!mergedMaskByStyle.containsKey(normPrimary) && unadaptedMask) {
            mergedMaskByStyle[normPrimary] = true
        }
        val maskByStyleObj = JSONObject()
        mergedMaskByStyle.forEach { (sid, on) -> if (on) maskByStyleObj.put(sid, true) }

        val activeAppCode = appearanceCodeFor(normPrimary)
        val activeMask = unadaptedMaskFor(normPrimary)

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
            .put("plateAssetId", backdrop.plateAssetId)
            .put("overlay", backdrop.overlay.id)
            .put("overlayStrength", backdrop.overlayStrength)
        return JSONObject()
            .put("schemaVersion", 2)
            .put("id", id)
            .put("name", name)
            .put("primaryStyleId", primaryStyleId)
            .put("overrides", activeOvObj)
            .put("enabledSeries", activeSeriesArr)
            .put("overridesByStyle", ovByStyleObj)
            .put("enabledSeriesByStyle", seriesByStyleObj)
            .put("preferOriginalsByStyle", preferOrigObj)
            .put("enableRegionBadge", enableRegionBadge)
            .put("regionOverrides", regionOvObj)
            .put("appearanceCode", activeAppCode)
            .put("appearanceCodeByStyle", appByStyleObj)
            .put("tone", toneObj)
            .put("backdrop", bgObj)
            .put("unadaptedMask", activeMask)
            .put("unadaptedMaskByStyle", maskByStyleObj)
            .put("exportAppLabel", exportAppLabel.trim())
            .put("exportPackageName", exportPackageName.trim())
            .put("updatedAtMs", updatedAtMs)
            .toString(2)
    }

    fun fingerprint(): String {
        val ov = overridesFor(primaryStyleId)
        val sr = enabledSeriesFor(primaryStyleId)
        val po = preferOriginalsFor(primaryStyleId)
        val ro = regionOverrides.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" }
        val ac = appearanceCodeFor(primaryStyleId)
        val um = unadaptedMaskFor(primaryStyleId)
        val raw = "${primaryStyleId}|${ov.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" }}|" +
            "${sr.sorted().joinToString(",")}|$po|$enableRegionBadge|$ro|$ac|$tone|$backdrop|$um|" +
            "${exportAppLabel.trim()}|${exportPackageName.trim()}"
        return SecurityIo.sha256Hex(raw).take(16)
    }

    companion object {
        fun fromJsonString(jsonText: String, fallbackId: String = "default"): MixRecipe {
            val obj = JSONObject(jsonText)
            val rawPrimary = obj.optString("primaryStyleId").trim().ifEmpty { "toast" }
            val primary = if (SAFE_STUDIO_ID_RE.matches(normalizeStyleId(rawPrimary))) rawPrimary else "toast"
            val normPrimary = normalizeStyleId(primary)

            val legacyOv = LinkedHashMap<String, IconOverride>()
            val ovObj = obj.optJSONObject("overrides")
            if (ovObj != null) {
                val keys = ovObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val vObj = ovObj.optJSONObject(k) ?: continue
                    val parsed = IconOverride.fromJson(vObj) ?: continue
                    legacyOv[k] = parsed
                }
            }
            val legacySeries = LinkedHashSet<String>()
            val seriesArr = obj.optJSONArray("enabledSeries")
            if (seriesArr != null) {
                for (i in 0 until seriesArr.length()) {
                    val s = seriesArr.optString(i).trim()
                    if (SAFE_STUDIO_ID_RE.matches(s)) legacySeries.add(s)
                }
            }

            // Merge duplicate normalized style keys (e.g. "ios6" + "crystal"); canonical key wins on collision.
            val ovByStyle = LinkedHashMap<String, LinkedHashMap<String, IconOverride>>()
            val ovByStyleObj = obj.optJSONObject("overridesByStyle")
            if (ovByStyleObj != null) {
                val sKeys = ArrayList<String>().apply {
                    val it = ovByStyleObj.keys()
                    while (it.hasNext()) add(it.next())
                }.sortedBy { raw -> if (normalizeStyleId(raw) == raw.lowercase()) 1 else 0 }
                for (rawKey in sKeys) {
                    val sid = normalizeStyleId(rawKey.trim())
                    if (!SAFE_STUDIO_ID_RE.matches(sid)) continue
                    val innerObj = ovByStyleObj.optJSONObject(rawKey) ?: continue
                    val target = ovByStyle.getOrPut(sid) { LinkedHashMap() }
                    val iKeys = innerObj.keys()
                    while (iKeys.hasNext()) {
                        val comp = iKeys.next()
                        val vObj = innerObj.optJSONObject(comp) ?: continue
                        val parsed = IconOverride.fromJson(vObj) ?: continue
                        target[comp] = parsed
                    }
                }
            }
            if (!ovByStyle.containsKey(normPrimary) && legacyOv.isNotEmpty()) {
                ovByStyle[normPrimary] = legacyOv
            }

            val seriesByStyle = LinkedHashMap<String, LinkedHashSet<String>>()
            val seriesByStyleObj = obj.optJSONObject("enabledSeriesByStyle")
            if (seriesByStyleObj != null) {
                val sKeys = seriesByStyleObj.keys()
                while (sKeys.hasNext()) {
                    val rawKey = sKeys.next()
                    val sid = normalizeStyleId(rawKey.trim())
                    if (!SAFE_STUDIO_ID_RE.matches(sid)) continue
                    val arr = seriesByStyleObj.optJSONArray(rawKey) ?: continue
                    val target = seriesByStyle.getOrPut(sid) { LinkedHashSet() }
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i).trim()
                        if (SAFE_STUDIO_ID_RE.matches(s)) target.add(s)
                    }
                }
            }
            if (!seriesByStyle.containsKey(normPrimary) && legacySeries.isNotEmpty()) {
                seriesByStyle[normPrimary] = legacySeries
            }

            val preferOrigByStyle = LinkedHashMap<String, Boolean>()
            val preferOrigObj = obj.optJSONObject("preferOriginalsByStyle")
            if (preferOrigObj != null) {
                val pKeys = preferOrigObj.keys()
                while (pKeys.hasNext()) {
                    val rawKey = pKeys.next()
                    val sid = normalizeStyleId(rawKey.trim())
                    if (!SAFE_STUDIO_ID_RE.matches(sid)) continue
                    if (preferOrigObj.optBoolean(rawKey, false) &&
                        OriginalsCatalogStore.originalsPoolKeyForStyle(sid) != null
                    ) {
                        preferOrigByStyle[sid] = true
                    }
                }
            }

            val parsedRegionOv = LinkedHashMap<String, Boolean>()
            val regionOvObj = obj.optJSONObject("regionOverrides")
            if (regionOvObj != null) {
                val rKeys = regionOvObj.keys()
                while (rKeys.hasNext()) {
                    val pkg = rKeys.next().trim()
                    if (pkg.isNotEmpty()) parsedRegionOv[pkg] = regionOvObj.optBoolean(pkg, false)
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
                val rawPlate = bgObj.optString("plateAssetId", "").trim()
                val safePlate = if (rawPlate.isEmpty() || SAFE_PLATE_ASSET_RE.matches(rawPlate)) rawPlate else ""
                StudioBackdropConfig(
                    preset = StudioBackdropPreset.fromId(bgObj.optString("preset")),
                    foregroundScalePercent = bgObj.optInt("foregroundScalePercent", 82).coerceIn(55, 100),
                    shape = StudioPlateShape.fromId(bgObj.optString("shape")),
                    cornerPercent = bgObj.optInt("cornerPercent", 26).coerceIn(8, 50),
                    customColorArgb = bgObj.optInt("customColorArgb", 0xFF3B6DF6.toInt()),
                    plateAssetId = safePlate,
                    overlay = StudioPlateOverlay.fromId(bgObj.optString("overlay")),
                    overlayStrength = bgObj.optInt("overlayStrength", 72).coerceIn(0, 100),
                )
            } else {
                StudioBackdropConfig()
            }
            val legacyAppCode = obj.optString("appearanceCode", "").trim()
            val appByStyle = LinkedHashMap<String, String>()
            val appByStyleObj = obj.optJSONObject("appearanceCodeByStyle")
            if (appByStyleObj != null) {
                val aKeys = ArrayList<String>().apply {
                    val it = appByStyleObj.keys()
                    while (it.hasNext()) add(it.next())
                }.sortedBy { raw -> if (normalizeStyleId(raw) == raw.lowercase()) 1 else 0 }
                for (rawKey in aKeys) {
                    val sid = normalizeStyleId(rawKey.trim())
                    if (!SAFE_STUDIO_ID_RE.matches(sid)) continue
                    val code = appByStyleObj.optString(rawKey, "").trim()
                    if (code.isNotEmpty()) appByStyle[sid] = code
                }
            }
            if (!appByStyle.containsKey(normPrimary) && legacyAppCode.isNotEmpty()) {
                appByStyle[normPrimary] = legacyAppCode
            }

            val legacyMask = obj.optBoolean("unadaptedMask", false)
            val maskByStyle = LinkedHashMap<String, Boolean>()
            val maskByStyleObj = obj.optJSONObject("unadaptedMaskByStyle")
            if (maskByStyleObj != null) {
                val mKeys = maskByStyleObj.keys()
                while (mKeys.hasNext()) {
                    val rawKey = mKeys.next()
                    val sid = normalizeStyleId(rawKey.trim())
                    if (!SAFE_STUDIO_ID_RE.matches(sid)) continue
                    if (maskByStyleObj.optBoolean(rawKey, false)) {
                        maskByStyle[sid] = true
                    }
                }
            }
            if (!maskByStyle.containsKey(normPrimary) && legacyMask) {
                maskByStyle[normPrimary] = true
            }

            val id = obj.optString("id").trim().ifEmpty { fallbackId }
                .replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val name = SecurityIo.sanitizeDisplayText(obj.optString("name"), MAX_RECIPE_NAME_LEN)
                .ifEmpty { "默认方案" }
            val exportAppLabel = SecurityIo.sanitizeDisplayText(obj.optString("exportAppLabel"), MAX_RECIPE_NAME_LEN)
            val rawExportPkg = obj.optString("exportPackageName").trim()
            val exportPackageName = if (rawExportPkg.length <= 127 && SAFE_EXPORT_PKG_RE.matches(rawExportPkg)) {
                rawExportPkg
            } else {
                ""
            }
            return MixRecipe(
                id = id,
                name = name,
                primaryStyleId = primary,
                overridesByStyle = ovByStyle,
                enabledSeriesByStyle = seriesByStyle,
                preferOriginalsByStyle = preferOrigByStyle,
                enableRegionBadge = obj.optBoolean("enableRegionBadge", false),
                regionOverrides = parsedRegionOv,
                appearanceCode = appByStyle[normPrimary].orEmpty(),
                appearanceCodeByStyle = appByStyle,
                tone = tone,
                backdrop = bg,
                unadaptedMask = maskByStyle[normPrimary] == true,
                unadaptedMaskByStyle = maskByStyle,
                exportAppLabel = exportAppLabel,
                exportPackageName = exportPackageName,
                updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis()),
            )
        }
    }
}
