package com.alice.tusi.studio

import iconkit.ThemeArchive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class IconCanvasNormalizerTest {
    @Test
    fun opaqueBoundsIgnoresLowAlphaNoiseAndEmptyCanvas() {
        val w = 16
        val h = 16
        val px = IntArray(w * h)
        assertNull(IconCanvasNormalizer.computeOpaqueBounds(px, w, h))

        // Noise pixel below ALPHA_CUTOFF (12) must be ignored.
        px[0] = (10 shl 24) or 0xFFFFFF
        assertNull(IconCanvasNormalizer.computeOpaqueBounds(px, w, h))

        px[3 * w + 2] = (255 shl 24) or 0xFF0000
        px[10 * w + 12] = (200 shl 24) or 0x00FF00
        val bounds = IconCanvasNormalizer.computeOpaqueBounds(px, w, h)
        assertNotNull(bounds)
        assertEquals(2, bounds!![0])
        assertEquals(3, bounds[1])
        assertEquals(13, bounds[2])
        assertEquals(11, bounds[3])
    }

    @Test
    fun legacy236AndTrimmed280ProduceIdenticalGeometryAcrossTargets() {
        val legacy236 = intArrayOf(26, 26, 262, 262) // 236x236 inside 288
        val trimmed280 = intArrayOf(4, 4, 284, 284) // 280x280 inside 288

        val targets = listOf(
            IconCanvasNormalizer.STANDARD_CANVAS to IconCanvasNormalizer.TARGET_CONTENT_PX.toFloat(),
            ThemeArchive.Format.MTZ.canvas() to IconCanvasNormalizer.themeTargetContentPx(ThemeArchive.Format.MTZ),
            ThemeArchive.Format.ITZ.canvas() to IconCanvasNormalizer.themeTargetContentPx(ThemeArchive.Format.ITZ),
            ThemeArchive.Format.ITZ_COMPAT.canvas() to IconCanvasNormalizer.themeTargetContentPx(ThemeArchive.Format.ITZ_COMPAT),
            ThemeArchive.Format.HWT.canvas() to IconCanvasNormalizer.themeTargetContentPx(ThemeArchive.Format.HWT),
            ThemeArchive.Format.HNT.canvas() to IconCanvasNormalizer.themeTargetContentPx(ThemeArchive.Format.HNT),
            ThemeArchive.Format.COLOR.canvas() to IconCanvasNormalizer.themeTargetContentPx(ThemeArchive.Format.COLOR),
        )
        for ((canvas, contentPx) in targets) {
            val gLegacy = IconCanvasNormalizer.computeNormalizedGeometry(288, 288, legacy236, canvas, contentPx)!!
            val gTrimmed = IconCanvasNormalizer.computeNormalizedGeometry(288, 288, trimmed280, canvas, contentPx)!!
            assertTrue(abs(gLegacy.dstLeft - gTrimmed.dstLeft) <= 1f)
            assertTrue(abs(gLegacy.dstTop - gTrimmed.dstTop) <= 1f)
            assertTrue(abs((gLegacy.dstRight - gLegacy.dstLeft) - (gTrimmed.dstRight - gTrimmed.dstLeft)) <= 1f)
            assertTrue(abs((gLegacy.dstBottom - gLegacy.dstTop) - (gTrimmed.dstBottom - gTrimmed.dstTop)) <= 1f)
        }
    }

    @Test
    fun rectangularIconsPreserveAspectRatioAndMatchLongestSide() {
        val gLegacy = IconCanvasNormalizer.computeNormalizedGeometry(288, 288, intArrayOf(54, 26, 234, 262), 288, 280f)!! // 180x236
        val gTrimmed = IconCanvasNormalizer.computeNormalizedGeometry(288, 288, intArrayOf(37, 4, 251, 284), 288, 280f)!! // 214x280
        val legacyW = gLegacy.dstRight - gLegacy.dstLeft
        val legacyH = gLegacy.dstBottom - gLegacy.dstTop
        val trimmedW = gTrimmed.dstRight - gTrimmed.dstLeft
        val trimmedH = gTrimmed.dstBottom - gTrimmed.dstTop

        assertEquals(280f, legacyH, 0.5f)
        assertEquals(280f, trimmedH, 0.5f)
        assertTrue(abs(legacyW - trimmedW) <= 1.0f)
        assertTrue(abs((legacyW / legacyH) - (180f / 236f)) <= 0.01f)
    }

    @Test
    fun alreadyNormalized280In288SkipsReencode() {
        val gTrimmed = IconCanvasNormalizer.computeNormalizedGeometry(288, 288, intArrayOf(4, 4, 284, 284), 288, 280f)!!
        val gNear = IconCanvasNormalizer.computeNormalizedGeometry(288, 288, intArrayOf(6, 4, 282, 284), 288, 280f)!!
        val gLegacy = IconCanvasNormalizer.computeNormalizedGeometry(288, 288, intArrayOf(26, 26, 262, 262), 288, 280f)!!
        val gOffCenter = IconCanvasNormalizer.computeNormalizedGeometry(288, 288, intArrayOf(0, 4, 280, 284), 288, 280f)!!

        assertTrue(gTrimmed.alreadyNormalized)
        assertTrue(gNear.alreadyNormalized)
        assertFalse(gLegacy.alreadyNormalized)
        assertFalse(gOffCenter.alreadyNormalized)
    }

    @Test
    fun themeTargetContentMatchesVendorPackRules() {
        assertEquals(212f, IconCanvasNormalizer.themeTargetContentPx(ThemeArchive.Format.ITZ), 0.01f)
        assertEquals(212f, IconCanvasNormalizer.themeTargetContentPx(ThemeArchive.Format.MTZ), 0.01f)
        assertEquals(182f, IconCanvasNormalizer.themeTargetContentPx(ThemeArchive.Format.ITZ_COMPAT), 0.01f)
        assertEquals(182f, IconCanvasNormalizer.themeTargetContentPx(ThemeArchive.Format.HWT), 0.01f)
        assertEquals(182f, IconCanvasNormalizer.themeTargetContentPx(ThemeArchive.Format.COLOR), 0.01f)
        assertEquals(174f, IconCanvasNormalizer.themeTargetContentPx(ThemeArchive.Format.HNT), 0.01f)
    }

    @Test
    fun preStyledDrawSidePreservesUserScalingWithoutClipping() {
        val tight = intArrayOf(4, 4, 284, 284)
        val sideMtz = IconCanvasNormalizer.computePreStyledDrawSide(288, 288, tight, ThemeArchive.Format.MTZ, "liuli")
        assertEquals(218f, sideMtz, 1f)

        val fullEdge = intArrayOf(0, 0, 288, 288)
        val sideClamped = IconCanvasNormalizer.computePreStyledDrawSide(288, 288, fullEdge, ThemeArchive.Format.ITZ, "liuli")
        assertEquals(212f, sideClamped, 0.5f)
    }

    @Test
    fun plateDestRectMatchesVendorPlateInset() {
        val itz = IconCanvasNormalizer.computePlateDestRect(ThemeArchive.Format.ITZ)
        assertEquals(8f, itz[0], 0.01f)
        assertEquals(8f, itz[1], 0.01f)
        assertEquals(232f, itz[2], 0.01f)
        assertEquals(232f, itz[3], 0.01f)

        val mtz = IconCanvasNormalizer.computePlateDestRect(ThemeArchive.Format.MTZ)
        assertEquals(0f, mtz[0], 0.01f)
        assertEquals(224f, mtz[2], 0.01f)

        val hnt = IconCanvasNormalizer.computePlateDestRect(ThemeArchive.Format.HNT)
        assertEquals(10f, hnt[0], 0.01f)
        assertEquals(182f, hnt[2], 0.01f)
    }

    @Test
    fun opaqueBoundsRejectsOversizedDimensionsWithoutOverflow() {
        assertNull(IconCanvasNormalizer.computeOpaqueBounds(IntArray(4), 65536, 65536))
    }
}
