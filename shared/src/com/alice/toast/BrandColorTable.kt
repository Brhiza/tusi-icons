package com.alice.toast

import java.io.IOException
import java.io.InputStream
import java.util.Collections

/**
 * Parser and lookup table for assets/brand-colors.tsv.
 * Supplies curated dominant brand colors for monochromatic icon packs such as `line`.
 */
class BrandColorTable(byIconId: Map<String, Int>) {
    private val byIconId = Collections.unmodifiableMap(LinkedHashMap(byIconId))

    @get:JvmName("isEmptyValue")
    @get:JvmSynthetic
    val isEmpty: Boolean
        get() = isEmpty()

    fun isEmpty(): Boolean = byIconId.isEmpty()

    fun size(): Int = byIconId.size

    fun colorForKey(key: String?): Int {
        if (key.isNullOrEmpty() || byIconId.isEmpty()) return 0
        val iconId = when {
            key.startsWith("t/") -> key.substring(2)
            key.startsWith("r/") -> {
                val rest = key.substring(2)
                val sep = rest.indexOf("__")
                val trimmed = if (sep > 0) rest.substring(0, sep) else rest
                trimmed.removePrefix("region_").removePrefix("series_")
            }
            '/' !in key -> key
            else -> return 0
        }
        return byIconId[iconId] ?: 0
    }

    companion object {
        const val ASSET_NAME = "brand-colors.tsv"

        @JvmField
        val EMPTY = BrandColorTable(emptyMap())

        @JvmStatic
        @Throws(IOException::class)
        fun parse(input: InputStream?): BrandColorTable {
            if (input == null) return EMPTY
            val map = LinkedHashMap<String, Int>()
            input.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    val trimmed = line.trim { it <= ' ' }
                    if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                    val tab = line.indexOf('\t')
                    if (tab <= 0) continue
                    val iconId = line.substring(0, tab).trim { it <= ' ' }
                    if (iconId.isEmpty()) continue
                    val rawHex = line.substring(tab + 1).trim { it <= ' ' }.substringBefore('\t').trim { it <= ' ' }
                    val color = parseHexColor(rawHex)
                    if (color != 0) map.putIfAbsent(iconId, color)
                }
            }
            return if (map.isEmpty()) EMPTY else BrandColorTable(map)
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
    }
}
