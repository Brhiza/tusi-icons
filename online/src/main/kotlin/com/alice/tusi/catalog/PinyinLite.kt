package com.alice.tusi.catalog

import java.nio.charset.Charset
import java.text.Normalizer
import java.util.Locale

/**
 * Lightweight zero-dependency text normalizer and Chinese pinyin initial extractor.
 * Covers all GB2312 level-1 Hanzi via GBK byte-range boundaries plus common app-name extras.
 */
object PinyinLite {
    private val GBK: Charset? = runCatching { Charset.forName("GBK") }.getOrNull()
    private val WHITESPACE_RE = Regex("\\s+")
    private val PUNCT_RE = Regex("[\\s·\\-_.\\/'\",:;!?()（）【】\\[\\]{}<>+&@#*^~`|\\\\]+")

    private val BOUNDARIES = intArrayOf(
        0xB0A1, 0xB0C5, 0xB2C1, 0xB4EE, 0xB6EA, 0xB7A2, 0xB8C1, 0xB9FE,
        0xBBF7, 0xBFA6, 0xC0AC, 0xC2E8, 0xC4C3, 0xC5B6, 0xC5BE, 0xC6DA,
        0xC8BB, 0xC8F6, 0xCBFA, 0xCDDA, 0xCEF4, 0xD1B9, 0xD4D1,
    )
    private val INITIALS = charArrayOf(
        'a', 'b', 'c', 'd', 'e', 'f', 'g', 'h',
        'j', 'k', 'l', 'm', 'n', 'o', 'p', 'q',
        'r', 's', 't', 'w', 'x', 'y', 'z',
    )

    // Common app/brand characters outside GB2312 level-1 or frequently mistyped.
    private val EXTRA_INITIALS: Map<Char, Char> = mapOf(
        '哔' to 'b', '哩' to 'l', '呗' to 'b', '咚' to 'd', '喵' to 'm', '蜻' to 'q',
        '蜓' to 't', '酷' to 'k', '鹅' to 'e', '魅' to 'm', '柚' to 'y', '柠' to 'n',
        '檬' to 'm', '橙' to 'c', '橘' to 'j', '樱' to 'y', '莓' to 'm', '岚' to 'l',
        '蔚' to 'w', '氪' to 'k', '哒' to 'd', '咪' to 'm', '咕' to 'g', '嗨' to 'h',
        '嘀' to 'd', '嗒' to 't', '淘' to 't', '闲' to 'x', '携' to 'x', '钉' to 'd',
        '讯' to 'x', '夸' to 'k', '猿' to 'y', '荔' to 'l', '蝉' to 'c', '樊' to 'f',
        '晋' to 'j', '番' to 'f', '茄' to 'q', '芒' to 'm', '蕉' to 'j', '榴' to 'l',
        '椰' to 'y', '茗' to 'm', '驿' to 'y', '鑫' to 'x', '盈' to 'y', '腾' to 't',
        '翼' to 'y', '鹏' to 'p', '鸿' to 'h', '鲸' to 'j', '麒' to 'q', '麟' to 'l',
        '鲲' to 'k', '抖' to 'd', '啰' to 'l', '咔' to 'k', '嚓' to 'c', '嗖' to 's',
        '咻' to 'x', '喔' to 'w', '嘿' to 'h', '嘻' to 'x', '噜' to 'l', '叮' to 'd',
        '嘟' to 'd', '甬' to 'y', '浙' to 'z', '闽' to 'm', '粤' to 'y', '皖' to 'w',
        '赣' to 'g', '鄂' to 'e', '湘' to 'x', '渝' to 'y', '黔' to 'q', '滇' to 'd',
        '陇' to 'l', '琼' to 'q', '沪' to 'h', '津' to 'j', '琉' to 'l', '璃' to 'l',
        '珀' to 'p', '琥' to 'h', '瑾' to 'j', '睿' to 'r', '皓' to 'h', '淼' to 'm',
        '霏' to 'f', '萱' to 'x', '晟' to 's', '昊' to 'h', '曦' to 'x', '烨' to 'y',
        '煜' to 'y', '炫' to 'x', '焕' to 'h', '瀚' to 'h', '汐' to 'x', '沐' to 'm',
        '澜' to 'l', '澄' to 'c', '澈' to 'c', '曜' to 'y', '翎' to 'l', '翡' to 'f',
        '翠' to 'c', '玛' to 'm', '瑙' to 'n', '琢' to 'z', '珉' to 'm', '瑜' to 'y',
        '璨' to 'c', '甄' to 'z', '咖' to 'k', '趣' to 'q', '朴' to 'p',
        '蒙' to 'm', '耀' to 'y', '穹' to 'q', '蝶' to 'd', '萤' to 'y', '鹤' to 'h',
        '鸥' to 'o', '鸽' to 'g', '鹰' to 'y', '鳄' to 'e', '狐' to 'h', '豹' to 'b',
    )

    fun normalizeText(raw: String): String {
        if (raw.isBlank()) return ""
        val nfkc = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        return nfkc.lowercase(Locale.ROOT).trim().replace(WHITESPACE_RE, " ")
    }

    fun compactText(raw: String): String {
        val norm = normalizeText(raw)
        if (norm.isEmpty()) return ""
        return norm.replace(PUNCT_RE, "")
    }

    fun isAsciiAlnum(raw: String): Boolean {
        if (raw.isEmpty()) return false
        for (ch in raw) {
            if (ch !in 'a'..'z' && ch !in '0'..'9') return false
        }
        return true
    }

    fun charInitial(ch: Char): Char? {
        if (ch in 'a'..'z' || ch in '0'..'9') return ch
        if (ch in 'A'..'Z') return (ch.code + 32).toChar()
        EXTRA_INITIALS[ch]?.let { return it }
        val cs = GBK ?: return null
        if (ch.code < 0x4E00 || ch.code > 0x9FFF) return null
        val bytes = ch.toString().toByteArray(cs)
        if (bytes.size != 2) return null
        val code = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
        if (code < 0xB0A1 || code > 0xD7F9) return null
        var lo = 0
        var hi = BOUNDARIES.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (BOUNDARIES[mid] <= code) {
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return if (hi in INITIALS.indices) INITIALS[hi] else null
    }

    fun pinyinInitials(raw: String): String {
        val norm = normalizeText(raw)
        if (norm.isEmpty()) return ""
        val sb = StringBuilder(norm.length)
        for (ch in norm) {
            charInitial(ch)?.let { sb.append(it) }
        }
        return sb.toString()
    }
}
