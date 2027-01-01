package com.alice.toast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min

class LiquidGlassQuickModelTest {
    @Test
    fun rgbHsvRoundTripsPrimaryAndCustomHues() {
        val hues = listOf(0f, 45f, 120f, 200f, 275f, 330f)
        for (h in hues) {
            val argb = LiquidGlassQuickModel.hsvToRgb(h, 0.72f, 0.90f)
            assertEquals(0xFF, (argb ushr 24) and 0xFF)
            val back = LiquidGlassQuickModel.rgbToHsv(argb)
            val diff = min(abs(back[0] - h), 360f - abs(back[0] - h))
            assertTrue("Expected hue near $h, got ${back[0]}", diff <= 2.5f)
            assertTrue("Expected sat near 0.72, got ${back[1]}", abs(back[1] - 0.72f) <= 0.03f)
            assertTrue("Expected val near 0.90, got ${back[2]}", abs(back[2] - 0.90f) <= 0.03f)
        }
    }

    @Test
    fun deriveTintedColorsProducesDistinctOpaquePalettesWithAiryContrast() {
        val samples = listOf(0f, 120f, 210f, 330f)
        val primaries = mutableSetOf<Int>()
        for (h in samples) {
            val deep = LiquidGlassQuickModel.deriveTintedColors(h, 80, airy = false)
            val airy = LiquidGlassQuickModel.deriveTintedColors(h, 80, airy = true)
            assertEquals(4, deep.size)
            assertEquals(4, airy.size)
            deep.forEach { assertEquals(0xFF, (it ushr 24) and 0xFF) }
            airy.forEach { assertEquals(0xFF, (it ushr 24) and 0xFF) }
            primaries.add(deep[0])

            val deepLum = 0.299f * ((deep[2] ushr 16) and 0xFF) + 0.587f * ((deep[2] ushr 8) and 0xFF) + 0.114f * (deep[2] and 0xFF)
            val airyLum = 0.299f * ((airy[2] ushr 16) and 0xFF) + 0.587f * ((airy[2] ushr 8) and 0xFF) + 0.114f * (airy[2] and 0xFF)
            assertTrue("Airy tinted plate must be brighter than deep plate for hue=$h", airyLum > deepLum + 40f)

            val hsv = LiquidGlassQuickModel.rgbToHsv(deep[0])
            val diff = min(abs(hsv[0] - h), 360f - abs(hsv[0] - h))
            assertTrue("Hue round-trip drifted for $h: ${hsv[0]}", diff <= 2.5f)
        }
        assertEquals(samples.size, primaries.size)
    }

    @Test
    fun subVariantLabelsMatchBackdropCapability() {
        assertEquals(listOf("品牌琉璃", "原彩通透"), LiquidGlassQuickModel.subVariantLabels(LiquidGlassMode.DEFAULT, true))
        assertEquals(listOf("深色原彩", "暗夜清玻"), LiquidGlassQuickModel.subVariantLabels(LiquidGlassMode.DARK, true))
        assertEquals(listOf("浅色", "深色"), LiquidGlassQuickModel.subVariantLabels(LiquidGlassMode.CLEAR, true))
        assertEquals(listOf("深邃", "通透"), LiquidGlassQuickModel.subVariantLabels(LiquidGlassMode.TINTED, true))
        assertEquals(listOf("原彩液玻", "原图"), LiquidGlassQuickModel.subVariantLabels(LiquidGlassMode.DEFAULT, false))
        assertTrue(LiquidGlassQuickModel.subVariantLabels(LiquidGlassMode.DARK, false).isEmpty())
        assertTrue(LiquidGlassQuickModel.subVariantLabels(LiquidGlassMode.TINTED, false).isEmpty())
    }
}
