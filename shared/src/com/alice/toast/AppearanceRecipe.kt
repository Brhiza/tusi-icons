package com.alice.toast

import android.content.SharedPreferences
import java.util.Base64
import java.util.Collections
import java.util.regex.Pattern

/** Compact CRC-8 verified combined appearance recipe codec (TR1-...) and local saved-preset store. */
class AppearanceRecipe private constructor() {
    class Entry(backdrop: IconBackdrop?, tone: IconTone?) {
        @JvmField val backdrop: IconBackdrop = backdrop ?: IconBackdrop.NONE
        @JvmField val tone: IconTone = tone ?: IconTone.DEFAULT
    }

    class SavedPreset(
        @JvmField val id: String,
        @JvmField val name: String,
        @JvmField val code: String,
        @JvmField val backdrop: IconBackdrop,
        @JvmField val tone: IconTone,
    ) {
        fun matches(curBackdrop: IconBackdrop?, curTone: IconTone?): Boolean {
            val curBd = curBackdrop ?: IconBackdrop.NONE
            val bdMatch = if (Product.BACKDROP) {
                backdrop.matchesPreset(curBd)
            } else {
                val overlayMatch = backdrop.plateOverlay == curBd.plateOverlay &&
                    (backdrop.plateOverlay == IconBackdrop.OVERLAY_NONE ||
                        backdrop.plateOverlayStrength == curBd.plateOverlayStrength)
                val clipMatch = backdrop.clipShape == curBd.clipShape &&
                    (!backdrop.clipShape || (backdrop.corner == curBd.corner && backdrop.squircle == curBd.squircle))
                overlayMatch && clipMatch
            }
            return bdMatch && tone.matchesPreset(curTone)
        }

        fun summary(): String {
            val tn = tone.summary()
            if (!Product.BACKDROP) {
                val parts = ArrayList<String>(3)
                if (tn != "默认") parts.add(tn)
                if (backdrop.hasCornerClip()) parts.add(backdrop.cornerLabel())
                if (backdrop.hasOverlay()) parts.add(backdrop.overlayName())
                return if (parts.isEmpty()) tn else parts.joinToString(" · ")
            }
            if (!backdrop.hasPlate()) {
                val ov = if (backdrop.hasOverlay()) " · ${backdrop.overlayName()}" else ""
                return "无底板$ov · $tn"
            }
            val ov = if (backdrop.hasOverlay()) "·${backdrop.overlayName()}" else ""
            val bd = "${backdrop.styleName()}底板$ov"
            return if (tn == "默认") bd else "$bd · $tn"
        }
    }

    companion object {
        const val PREFIX = "TR1-"
        const val MAX_SAVED = 12
        const val MAX_NAME_LEN = 12
        const val PREF_SAVED_KEY = "appearance_saved_presets"
        private const val FORMAT_VERSION_V1 = 1
        private const val FORMAT_VERSION_V2 = 2
        private const val FORMAT_VERSION_V3 = 3
        private const val FORMAT_VERSION_V4 = 4
        private const val FORMAT_VERSION_V5 = 5
        private val CODE_PATTERN = Pattern.compile("${PREFIX}[A-Za-z0-9_-]{46,108}")

        private fun payloadLength(version: Int): Int? = when (version) {
            FORMAT_VERSION_V1 -> 40
            FORMAT_VERSION_V2 -> 51
            FORMAT_VERSION_V3 -> 53
            FORMAT_VERSION_V4 -> 55
            FORMAT_VERSION_V5 -> 57
            else -> null
        }

        internal fun packShapeFlags(squircle: Boolean, clipShape: Boolean): Byte =
            ((if (squircle) 1 else 0) or (if (clipShape) 2 else 0)).toByte()

        internal fun unpackSquircle(flagByte: Int): Boolean = (flagByte and 1) != 0

        internal fun unpackClipShape(flagByte: Int): Boolean = (flagByte and 2) != 0

        internal fun sanitizeBackdropForEncode(b: IconBackdrop?): IconBackdrop = when {
            b == null -> IconBackdrop.NONE
            Product.BACKDROP -> b
            else -> {
                var base = IconBackdrop.NONE.withOverlay(b.plateOverlay, b.plateOverlayStrength)
                if (b.clipShape) {
                    base = base.withCornerClip(b.corner, b.squircle, true)
                }
                base
            }
        }

        internal fun decodeSolidBackdrop(
            corner: Int,
            squircle: Boolean,
            clipShape: Boolean,
            plateOverlay: Int,
            plateOverlayStrength: Int,
        ): IconBackdrop {
            var base = if (plateOverlay != IconBackdrop.OVERLAY_NONE && plateOverlayStrength > 0) {
                IconBackdrop.NONE.withOverlay(plateOverlay, plateOverlayStrength)
            } else {
                IconBackdrop.NONE
            }
            if (clipShape) {
                base = base.withCornerClip(corner, squircle, true)
            }
            return base
        }

        @JvmStatic
        fun encode(b: IconBackdrop?, t: IconTone?): String {
            val bd = sanitizeBackdropForEncode(b)
            val tn = t ?: IconTone.DEFAULT
            val needsV5 = tn.preShadows != IconTone.DEFAULT_PRE_SHADOWS ||
                tn.effectMix != IconTone.DEFAULT_EFFECT_MIX ||
                tn.fgStyle > IconTone.FG_VOXEL_Y2K
            val needsV4 = needsV5 || bd.plateOverlay != IconBackdrop.OVERLAY_NONE || bd.plateOverlayStrength != 0
            val needsV3 = needsV4 ||
                bd.style >= IconBackdrop.STYLE_KEYCAP ||
                bd.plateVariant != IconBackdrop.DEFAULT_PLATE_VARIANT ||
                bd.plateDepth != IconBackdrop.DEFAULT_PLATE_DEPTH ||
                bd.plateTexture > IconBackdrop.TEXTURE_MICRO_GRID ||
                tn.fgStyle > IconTone.FG_DUOTONE
            val needsV2 = needsV3 ||
                bd.plateTexture != IconBackdrop.TEXTURE_NONE ||
                bd.plateTextureStrength != 0 ||
                bd.dualColorPlate ||
                tn.fgStyle >= IconTone.FG_OUTLINE_BRAND ||
                tn.colorHarmony != IconTone.HARMONY_NONE ||
                tn.colorHarmonyStrength != 0
            val version = when {
                needsV5 -> FORMAT_VERSION_V5
                needsV4 -> FORMAT_VERSION_V4
                needsV3 -> FORMAT_VERSION_V3
                needsV2 -> FORMAT_VERSION_V2
                else -> FORMAT_VERSION_V1
            }
            val payloadLen = checkNotNull(payloadLength(version))
            val buf = ByteArray(payloadLen + 1)
            buf[0] = version.toByte()
            // Backdrop (23 bytes: [1..23])
            buf[1] = bd.style.toByte()
            buf[2] = bd.corner.toByte()
            buf[3] = bd.iconScale.toByte()
            buf[4] = bd.outerInset.toByte()
            buf[5] = bd.rim.toByte()
            buf[6] = packShapeFlags(bd.squircle, bd.clipShape)
            buf[7] = bd.glassTint.toByte()
            buf[8] = bd.fillOpacity.toByte()
            buf[9] = bd.chromatic.toByte()
            buf[10] = bd.brandMode.toByte()
            buf[11] = (bd.customColor ushr 16).toByte()
            buf[12] = (bd.customColor ushr 8).toByte()
            buf[13] = bd.customColor.toByte()
            buf[14] = bd.plateLightness.toByte()
            buf[15] = bd.plateGradient.toByte()
            buf[16] = bd.innerGlow.toByte()
            buf[17] = bd.shadow.toByte()
            buf[18] = (bd.lightAngle ushr 8).toByte()
            buf[19] = bd.lightAngle.toByte()
            buf[20] = bd.rimWidth.toByte()
            buf[21] = bd.ambientGlow.toByte()
            buf[22] = bd.caustics.toByte()
            buf[23] = bd.specularSweep.toByte()
            // Tone & foreground (16 bytes: [24..39])
            buf[24] = (tn.brightness + 30).toByte()
            buf[25] = (tn.warmth + 40).toByte()
            buf[26] = tn.saturation.toByte()
            buf[27] = (tn.contrast + 30).toByte()
            buf[28] = tn.scale.toByte()
            buf[29] = tn.fgStyle.toByte()
            buf[30] = (tn.fgCustomColor ushr 16).toByte()
            buf[31] = (tn.fgCustomColor ushr 8).toByte()
            buf[32] = tn.fgCustomColor.toByte()
            buf[33] = tn.fgOpacity.toByte()
            buf[34] = tn.fgTint.toByte()
            buf[35] = tn.fgEmboss.toByte()
            buf[36] = tn.fgGlow.toByte()
            buf[37] = (tn.fgShadow + 1).toByte()
            buf[38] = (tn.fgLightAngle ushr 8).toByte()
            buf[39] = tn.fgLightAngle.toByte()
            if (needsV2) {
                // V2 extension (11 bytes: [40..50])
                buf[40] = bd.plateTexture.toByte()
                buf[41] = bd.plateTextureStrength.toByte()
                buf[42] = if (bd.dualColorPlate) 1 else 0
                buf[43] = (bd.secondaryColor ushr 16).toByte()
                buf[44] = (bd.secondaryColor ushr 8).toByte()
                buf[45] = bd.secondaryColor.toByte()
                buf[46] = (tn.fgSecondaryColor ushr 16).toByte()
                buf[47] = (tn.fgSecondaryColor ushr 8).toByte()
                buf[48] = tn.fgSecondaryColor.toByte()
                buf[49] = tn.colorHarmony.toByte()
                buf[50] = tn.colorHarmonyStrength.toByte()
            }
            if (needsV3) {
                // V3 extension (2 bytes: [51..52])
                buf[51] = bd.plateVariant.toByte()
                buf[52] = bd.plateDepth.toByte()
            }
            if (needsV4) {
                // V4 extension (2 bytes: [53..54])
                buf[53] = bd.plateOverlay.toByte()
                buf[54] = bd.plateOverlayStrength.toByte()
            }
            if (needsV5) {
                // V5 extension (2 bytes: [55..56])
                buf[55] = (tn.preShadows + 50).toByte()
                buf[56] = tn.effectMix.toByte()
            }
            buf[payloadLen] = crc8(buf, payloadLen)
            return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(buf)
        }

        @JvmStatic
        fun decode(raw: String?, bOff: Boolean, bLoc: Boolean, tOff: Boolean, tLoc: Boolean): Entry? {
            if (raw.isNullOrEmpty()) return null
            val matcher = CODE_PATTERN.matcher(raw)
            while (matcher.find()) {
                val buf = try {
                    Base64.getUrlDecoder().decode(matcher.group().substring(PREFIX.length))
                } catch (_: IllegalArgumentException) {
                    continue
                }
                if (buf.isEmpty()) continue
                val ver = u8(buf[0])
                val payloadLen = payloadLength(ver) ?: continue
                if (buf.size != payloadLen + 1 || crc8(buf, payloadLen) != buf[payloadLen]) continue

                var plateTexture = IconBackdrop.TEXTURE_NONE
                var plateTextureStrength = 0
                var dualColorPlate = false
                var secondaryColor = IconBackdrop.DEFAULT_SECONDARY_COLOR
                var fgSecondaryColor = IconTone.DEFAULT_FG_SECONDARY_COLOR
                var colorHarmony = IconTone.HARMONY_NONE
                var colorHarmonyStrength = 0
                var plateVariant = IconBackdrop.DEFAULT_PLATE_VARIANT
                var plateDepth = IconBackdrop.DEFAULT_PLATE_DEPTH
                var plateOverlay = IconBackdrop.OVERLAY_NONE
                var plateOverlayStrength = 0
                var preShadows = IconTone.DEFAULT_PRE_SHADOWS
                var effectMix = IconTone.DEFAULT_EFFECT_MIX
                if (ver >= FORMAT_VERSION_V2) {
                    plateTexture = u8(buf[40])
                    plateTextureStrength = u8(buf[41])
                    dualColorPlate = (u8(buf[42]) and 1) != 0
                    secondaryColor = readRgb(buf, 43)
                    fgSecondaryColor = readRgb(buf, 46)
                    colorHarmony = u8(buf[49])
                    colorHarmonyStrength = u8(buf[50])
                }
                if (ver >= FORMAT_VERSION_V3) {
                    plateVariant = u8(buf[51])
                    plateDepth = u8(buf[52])
                }
                if (ver >= FORMAT_VERSION_V4) {
                    plateOverlay = u8(buf[53])
                    plateOverlayStrength = u8(buf[54])
                }
                if (ver == FORMAT_VERSION_V5) {
                    preShadows = u8(buf[55]) - 50
                    effectMix = u8(buf[56])
                }

                val squircle = unpackSquircle(u8(buf[6]))
                val clipShape = unpackClipShape(u8(buf[6]))
                val backdrop = when {
                    Product.BACKDROP -> {
                        val customColor = readRgb(buf, 11)
                        val lightAngle = (u8(buf[18]) shl 8) or u8(buf[19])
                        IconBackdrop(
                            u8(buf[1]), u8(buf[2]), u8(buf[3]), u8(buf[4]), bOff, bLoc,
                            u8(buf[5]), squircle,
                            u8(buf[7]), u8(buf[8]), u8(buf[9]), u8(buf[10]), customColor,
                            u8(buf[14]), u8(buf[15]), u8(buf[16]), u8(buf[17]),
                            lightAngle, u8(buf[20]), u8(buf[21]), u8(buf[22]), u8(buf[23]),
                            plateTexture, plateTextureStrength, secondaryColor, dualColorPlate,
                            0, plateVariant, plateDepth, "", plateOverlay, plateOverlayStrength,
                            clipShape,
                        )
                    }
                    else -> decodeSolidBackdrop(u8(buf[2]), squircle, clipShape, plateOverlay, plateOverlayStrength)
                }
                val fgCustomColor = readRgb(buf, 30)
                val fgLightAngle = (u8(buf[38]) shl 8) or u8(buf[39])
                val tone = IconTone(
                    u8(buf[24]) - 30, u8(buf[25]) - 40, u8(buf[26]), u8(buf[27]) - 30, u8(buf[28]),
                    tOff, tLoc,
                    u8(buf[29]), fgCustomColor, u8(buf[33]), u8(buf[34]),
                    u8(buf[35]), u8(buf[36]), u8(buf[37]) - 1, fgLightAngle,
                    fgSecondaryColor, colorHarmony, colorHarmonyStrength,
                    preShadows, effectMix, 0,
                )
                return Entry(backdrop, tone)
            }
            return null
        }

        private fun u8(b: Byte): Int = b.toInt() and 0xFF

        private fun readRgb(buf: ByteArray, offset: Int): Int =
            0xFF000000.toInt() or (u8(buf[offset]) shl 16) or (u8(buf[offset + 1]) shl 8) or u8(buf[offset + 2])

        private fun crc8(data: ByteArray, len: Int): Byte {
            var crc = 0
            for (i in 0 until len) {
                crc = crc xor u8(data[i])
                repeat(8) {
                    crc = if ((crc and 0x80) != 0) ((crc shl 1) xor 0x07) and 0xFF else (crc shl 1) and 0xFF
                }
            }
            return crc.toByte()
        }

        @JvmStatic
        fun loadSaved(prefs: SharedPreferences?): List<SavedPreset> {
            val raw = prefs?.getString(PREF_SAVED_KEY, "")
            if (raw.isNullOrEmpty()) return Collections.emptyList()
            val out = ArrayList<SavedPreset>()
            for (line in raw.split('\n')) {
                if (line.isEmpty() || out.size >= MAX_SAVED) continue
                val cols = line.split('\t', limit = 3)
                if (cols.size != 3) continue
                val entry = decode(cols[2], false, false, false, false) ?: continue
                out.add(SavedPreset(cols[0], cols[1], cols[2], entry.backdrop, entry.tone))
            }
            return Collections.unmodifiableList(out)
        }

        @JvmStatic
        fun savePreset(
            prefs: SharedPreferences?, rawName: String?, backdrop: IconBackdrop?, tone: IconTone?,
        ): SavedPreset? {
            if (prefs == null) return null
            val current = ArrayList(loadSaved(prefs))
            if (current.size >= MAX_SAVED) return null
            val cleanName = sanitizeName(rawName, current.size + 1)
            val id = "r${System.currentTimeMillis()}_${current.size}"
            val code = encode(backdrop, tone)
            val decoded = decode(code, false, false, false, false) ?: return null
            val created = SavedPreset(id, cleanName, code, decoded.backdrop, decoded.tone)
            current.add(created)
            persist(prefs, current)
            return created
        }

        @JvmStatic
        fun deletePreset(prefs: SharedPreferences?, id: String?): Boolean {
            if (prefs == null || id.isNullOrEmpty()) return false
            val current = ArrayList(loadSaved(prefs))
            val removed = current.removeIf { id == it.id }
            if (removed) persist(prefs, current)
            return removed
        }

        private fun sanitizeName(rawName: String?, fallbackIndex: Int): String {
            val cleaned = rawName.orEmpty().replace('\t', ' ').replace('\r', ' ').replace('\n', ' ').trim { it <= ' ' }
            return if (cleaned.isEmpty()) "我的预设 $fallbackIndex" else cleaned.take(MAX_NAME_LEN)
        }

        private fun persist(prefs: SharedPreferences, items: List<SavedPreset>) {
            val sb = StringBuilder()
            for (item in items) {
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(item.id).append('\t').append(item.name).append('\t').append(item.code)
            }
            prefs.edit().putString(PREF_SAVED_KEY, sb.toString()).apply()
        }
    }
}
