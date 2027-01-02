package com.alice.toast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CornerClipRecipeTest {
    private inline fun withProduct(style: String, backdrop: Boolean, block: () -> Unit) {
        val oldStyle = Product.STYLE
        val oldBackdrop = Product.BACKDROP
        val oldSmartisan = Product.SMARTISAN
        try {
            Product.configureOffline(style, backdrop, oldSmartisan)
            block()
        } finally {
            Product.configureOffline(oldStyle, oldBackdrop, oldSmartisan)
        }
    }

    @Test
    fun withCornerClipTogglesStateCleanlyWithoutPlate() {
        val base = IconBackdrop.NONE
        assertFalse(base.hasPlate())
        assertFalse(base.hasCornerClip())
        assertFalse(base.isEnabled())

        val clipped = base.withCornerClip(18, squircle = true, enabled = true)
        assertFalse(clipped.hasPlate())
        assertTrue(clipped.hasCornerClip())
        assertTrue(clipped.isEnabled())
        assertEquals(18, clipped.corner)
        assertTrue(clipped.squircle)
        assertTrue(clipped.shortTag().contains("超椭圆 18%"))

        val reverted = clipped.withCornerClip(18, squircle = true, enabled = false)
        assertFalse(reverted.hasCornerClip())
        assertFalse(reverted.isEnabled())
        assertEquals(IconBackdrop.DEFAULT_CORNER, reverted.corner)
        assertFalse(reverted.squircle)
    }

    @Test
    fun appearanceRecipePreservesCornerClipFlagsInSolidAndBackdropModes() {
        // Pure bit-packing contract: bit 0 = squircle, bit 1 = clipShape (legacy recipes leave bit 1 = 0).
        assertEquals(0, AppearanceRecipe.packShapeFlags(squircle = false, clipShape = false).toInt() and 0xFF)
        assertEquals(1, AppearanceRecipe.packShapeFlags(squircle = true, clipShape = false).toInt() and 0xFF)
        assertEquals(2, AppearanceRecipe.packShapeFlags(squircle = false, clipShape = true).toInt() and 0xFF)
        assertEquals(3, AppearanceRecipe.packShapeFlags(squircle = true, clipShape = true).toInt() and 0xFF)
        assertTrue(AppearanceRecipe.unpackSquircle(3))
        assertTrue(AppearanceRecipe.unpackClipShape(3))
        assertTrue(AppearanceRecipe.unpackSquircle(1))
        assertFalse(AppearanceRecipe.unpackClipShape(1)) // legacy code

        // Solid / built-in plate pack (Product.BACKDROP = false)
        withProduct("fangwu", backdrop = false) {
            val clipped = IconBackdrop.NONE
                .withOverlay(IconBackdrop.OVERLAY_GLOSS_ARC, 60)
                .withCornerClip(34, squircle = true, enabled = true)
            val sanitized = AppearanceRecipe.sanitizeBackdropForEncode(clipped)
            assertTrue(sanitized.hasCornerClip())
            assertEquals(34, sanitized.corner)
            assertTrue(sanitized.squircle)
            assertEquals(IconBackdrop.OVERLAY_GLOSS_ARC, sanitized.plateOverlay)
            assertEquals(60, sanitized.plateOverlayStrength)

            val flags = AppearanceRecipe.packShapeFlags(sanitized.squircle, sanitized.clipShape).toInt() and 0xFF
            assertEquals(3, flags)
            val decoded = AppearanceRecipe.decodeSolidBackdrop(
                corner = sanitized.corner,
                squircle = AppearanceRecipe.unpackSquircle(flags),
                clipShape = AppearanceRecipe.unpackClipShape(flags),
                plateOverlay = sanitized.plateOverlay,
                plateOverlayStrength = sanitized.plateOverlayStrength,
            )
            assertTrue(decoded.hasCornerClip())
            assertEquals(34, decoded.corner)
            assertTrue(decoded.squircle)
            assertEquals(IconBackdrop.OVERLAY_GLOSS_ARC, decoded.plateOverlay)
            assertEquals(60, decoded.plateOverlayStrength)

            val legacyFlags = flags and 1
            val legacyDecoded = AppearanceRecipe.decodeSolidBackdrop(
                corner = 34,
                squircle = AppearanceRecipe.unpackSquircle(legacyFlags),
                clipShape = AppearanceRecipe.unpackClipShape(legacyFlags),
                plateOverlay = IconBackdrop.OVERLAY_NONE,
                plateOverlayStrength = 0,
            )
            assertFalse(legacyDecoded.clipShape)
            assertFalse(legacyDecoded.hasCornerClip())
        }

        // Backdrop-capable pack with image plate (Product.BACKDROP = true)
        withProduct("glass", backdrop = true) {
            val imagePlate = IconBackdrop.defaultPresetFor(IconBackdrop.STYLE_IMAGE_PLATE)
                .withCornerClip(16, squircle = false, enabled = true)
            val sanitized = AppearanceRecipe.sanitizeBackdropForEncode(imagePlate)
            assertTrue(sanitized.isImagePlate())
            assertTrue(sanitized.clipShape)
            assertEquals(16, sanitized.corner)
            assertFalse(sanitized.squircle)
            val flags = AppearanceRecipe.packShapeFlags(sanitized.squircle, sanitized.clipShape).toInt() and 0xFF
            assertEquals(2, flags)
            assertFalse(AppearanceRecipe.unpackSquircle(flags))
            assertTrue(AppearanceRecipe.unpackClipShape(flags))
        }
    }

    @Test
    fun computeNormalizedOpaqueBoundsAlignsTightlyAndSquaresForCircle() {
        // 288x288 canvas with 280x280 opaque square centered at [4..284)
        val w = 288
        val h = 288
        val squarePixels = IntArray(w * h)
        for (y in 4 until 284) {
            for (x in 4 until 284) {
                squarePixels[y * w + x] = 0xFFCC8844.toInt()
            }
        }
        val sqBounds = BackdropRenderer.computeNormalizedOpaqueBounds(squarePixels, w, h, 24)
        assertEquals(4f / 288f, sqBounds[0], 0.0001f)
        assertEquals(4f / 288f, sqBounds[1], 0.0001f)
        assertEquals(284f / 288f, sqBounds[2], 0.0001f)
        assertEquals(284f / 288f, sqBounds[3], 0.0001f)

        // Wide non-square icon [10..90) x [20..80) on 100x100
        val widePixels = IntArray(100 * 100)
        for (y in 20 until 80) {
            for (x in 10 until 90) {
                widePixels[y * 100 + x] = 0xFF336699.toInt()
            }
        }
        val roundedBounds = BackdropRenderer.computeNormalizedOpaqueBounds(widePixels, 100, 100, 20)
        assertEquals(0.10f, roundedBounds[0], 0.0001f)
        assertEquals(0.20f, roundedBounds[1], 0.0001f)
        assertEquals(0.90f, roundedBounds[2], 0.0001f)
        assertEquals(0.80f, roundedBounds[3], 0.0001f)

        val circleBounds = BackdropRenderer.computeNormalizedOpaqueBounds(widePixels, 100, 100, 50)
        assertEquals(0.20f, circleBounds[0], 0.0001f)
        assertEquals(0.20f, circleBounds[1], 0.0001f)
        assertEquals(0.80f, circleBounds[2], 0.0001f)
        assertEquals(0.80f, circleBounds[3], 0.0001f)
    }
}
