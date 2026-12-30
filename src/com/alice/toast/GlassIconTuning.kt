package com.alice.toast

import java.io.IOException
import java.io.InputStream
import java.util.Collections

/**
 * Parser and lookup table for assets/glass-icon-tuning.tsv.
 * Provides internal curated per-icon visual tuning (brand tint, scale, material tint,
 * emboss, and wireframe glow deltas) so tricky icons look crisp on every preset out of the box.
 */
class GlassIconTuning(byIconId: Map<String, Entry>) {
    class Entry @JvmOverloads constructor(
        @JvmField val iconId: String?,
        @JvmField val brandTint: Int, // 0 when unset, else 0xFFRRGGBB
        scaleDelta: Int,
        fgTintDelta: Int,
        embossDelta: Int,
        wireGlowDelta: Int,
        preShadowsDelta: Int, // optional TSV col 8
        contrastDelta: Int = 0, // optional TSV col 9
        note: String?,
    ) {
        @JvmField val scaleDelta = clamp(scaleDelta, -20, 20)
        @JvmField val fgTintDelta = clamp(fgTintDelta, -40, 40)
        @JvmField val embossDelta = clamp(embossDelta, -40, 40)
        @JvmField val wireGlowDelta = clamp(wireGlowDelta, -40, 50)
        @JvmField val preShadowsDelta = clamp(preShadowsDelta, -50, 50)
        @JvmField val contrastDelta = clamp(contrastDelta, -30, 30)
        @JvmField val note = note.orEmpty()

        constructor(
            iconId: String?, brandTint: Int, scaleDelta: Int, fgTintDelta: Int,
            embossDelta: Int, wireGlowDelta: Int, note: String?,
        ) : this(iconId, brandTint, scaleDelta, fgTintDelta, embossDelta, wireGlowDelta, 0, 0, note)
    }

    private val byIconId = Collections.unmodifiableMap(LinkedHashMap(byIconId))

    val isEmpty: Boolean
        get() = byIconId.isEmpty()

    fun size(): Int = byIconId.size

    fun entryForKey(key: String?): Entry? {
        if (key.isNullOrEmpty() || byIconId.isEmpty()) return null
        val iconId = when {
            key.startsWith("t/") -> key.substring(2)
            key.startsWith("r/") -> {
                val rest = key.substring(2)
                val sep = rest.indexOf("__")
                val trimmed = if (sep > 0) rest.substring(0, sep) else rest
                trimmed.removePrefix("region_").removePrefix("series_")
            }
            '/' !in key -> key
            else -> return null
        }
        return byIconId[iconId]
    }

    fun applyBackdrop(key: String?, base: IconBackdrop?): IconBackdrop? {
        if (base == null || !base.hasPlate()) return base
        val entry = entryForKey(key)
        if (entry == null || entry.brandTint == 0) return base
        return base.withTintOverride(entry.brandTint)
    }

    // Existing Kotlin callers use a non-null result when their backdrop is non-null.
    @JvmName("applyBackdropNonNull")
    @JvmSynthetic
    fun applyBackdrop(key: String?, base: IconBackdrop): IconBackdrop =
        applyBackdrop(key, base as IconBackdrop?) ?: base

    fun applyTone(key: String?, base: IconTone?, resolvedBackdrop: IconBackdrop?): IconTone? {
        val entry = entryForKey(key) ?: return base
        val hasPlate = resolvedBackdrop != null && resolvedBackdrop.hasPlate()
        if (base == null && !hasPlate) return null
        if (base == null && hasPlate && entry.scaleDelta == 0
            && entry.fgTintDelta == 0 && entry.embossDelta == 0 && entry.wireGlowDelta == 0
            && entry.preShadowsDelta == 0 && entry.contrastDelta == 0
        ) {
            return null
        }
        val src = base ?: IconTone.DEFAULT
        val nextScale = clamp(src.scale + entry.scaleDelta, IconTone.MIN_SCALE, IconTone.MAX_SCALE)
        val nextPreShadows = clamp(src.preShadows + entry.preShadowsDelta, -50, 50)
        val nextContrast = clamp(src.contrast + entry.contrastDelta, -30, 30)
        var effFg = src.resolvedFgStyle(resolvedBackdrop)
        if (effFg == IconTone.FG_AUTO && resolvedBackdrop != null && resolvedBackdrop.isGlass) {
            effFg = IconTone.FG_FROSTED_WHITE
        }
        var nextFgTint = src.fgTint
        if (entry.fgTintDelta != 0 && effFg >= IconTone.FG_FROSTED_WHITE) {
            nextFgTint = clamp(src.fgTint + entry.fgTintDelta, 0, 100)
        }
        var nextEmboss = src.fgEmboss
        if (entry.embossDelta != 0 && (src.fgEmboss > 0
                    || effFg == IconTone.FG_FROSTED_WHITE
                    || effFg == IconTone.FG_DUOTONE
                    || effFg == IconTone.FG_MONO_CUSTOM
                    || effFg == IconTone.FG_METAL_RELIEF)
        ) {
            nextEmboss = clamp(src.fgEmboss + entry.embossDelta, 0, 100)
        }
        var nextGlow = src.fgGlow
        if (entry.wireGlowDelta != 0 && (src.isOutlineStyle || resolvedBackdrop?.isOutline == true)) {
            nextGlow = clamp(src.fgGlow + entry.wireGlowDelta, 0, 100)
        }
        if (nextScale == src.scale && nextFgTint == src.fgTint
            && nextEmboss == src.fgEmboss && nextGlow == src.fgGlow
            && nextPreShadows == src.preShadows && nextContrast == src.contrast
        ) {
            return base
        }
        return IconTone(
            src.brightness, src.warmth, src.saturation, nextContrast, nextScale,
            src.official, src.local,
            src.fgStyle, src.fgCustomColor, src.fgOpacity, nextFgTint,
            nextEmboss, nextGlow, src.fgShadow, src.fgLightAngle,
            src.fgSecondaryColor, src.colorHarmony, src.colorHarmonyStrength,
            nextPreShadows, src.effectMix, src.brandHint,
        )
    }

    companion object {
        const val ASSET_NAME = "glass-icon-tuning.tsv"

        @JvmField
        val EMPTY = GlassIconTuning(emptyMap())

        @JvmStatic
        @Throws(IOException::class)
        fun parse(input: InputStream?): GlassIconTuning {
            if (input == null) return EMPTY
            val map = LinkedHashMap<String, Entry>()
            input.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    val trimmed = line.trim { it <= ' ' }
                    if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                    val cols = line.split('\t', limit = 9)
                    if (cols.size < 6) continue
                    val iconId = cols[0].trim { it <= ' ' }
                    if (iconId.isEmpty()) continue
                    val tint = parseHexColor(cols[1].trim { it <= ' ' })
                    val scaleDelta = parseIntSafe(cols[2].trim { it <= ' ' }, 0)
                    val fgTintDelta = parseIntSafe(cols[3].trim { it <= ' ' }, 0)
                    val embossDelta = parseIntSafe(cols[4].trim { it <= ' ' }, 0)
                    val wireGlowDelta = parseIntSafe(cols[5].trim { it <= ' ' }, 0)
                    val note = cols.getOrNull(6)?.trim { it <= ' ' }.orEmpty()
                    val preShadowsDelta = parseIntSafe(cols.getOrNull(7)?.trim { it <= ' ' }, 0)
                    val contrastDelta = parseIntSafe(cols.getOrNull(8)?.trim { it <= ' ' }, 0)
                    map.putIfAbsent(iconId, Entry(
                        iconId, tint, scaleDelta, fgTintDelta, embossDelta, wireGlowDelta, preShadowsDelta, contrastDelta, note,
                    ))
                }
            }
            return if (map.isEmpty()) EMPTY else GlassIconTuning(map)
        }

        private fun parseHexColor(raw: String): Int {
            val hex = raw.removePrefix("#")
            if (hex.length != 6) return 0
            return try {
                0xFF000000.toInt() or Integer.parseInt(hex, 16)
            } catch (_: NumberFormatException) {
                0
            }
        }

        private fun parseIntSafe(raw: String?, fallback: Int): Int {
            if (raw.isNullOrEmpty()) return fallback
            return try {
                Integer.parseInt(raw)
            } catch (_: NumberFormatException) {
                fallback
            }
        }

        private fun clamp(value: Int, lo: Int, hi: Int): Int = maxOf(lo, minOf(hi, value))
    }
}
