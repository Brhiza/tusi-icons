package com.alice.toast

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient

/**
 * Renders the 11 Glass Studio 2.0 stylized procedural plate architectures
 * using fast Android Canvas primitives and cached normalized geometry.
 */
object StylizedPlateRenderer {
    private val POP_SWATCHES: IntArray = intArrayOf(
        0xFFD9FA48.toInt(), // acid lime
        0xFFFFE047.toInt(), // comic yellow
        0xFF76E8FF.toInt(), // electric cyan
        0xFFFFB2D6.toInt(), // bubble pink
        0xFF947AFF.toInt(), // pop violet
        0xFFFF926C.toInt(), // coral orange
        0xFF78F4B8.toInt(), // mint punch
    )

    @Volatile
    private var sUnitStampPath: Path? = null

    @JvmStatic
    fun foregroundRect(card: RectF, b: IconBackdrop): RectF {
        val w = card.width()
        val h = card.height()
        val d = (b.plateDepth - 50) / 50f // -1..+1
        when (b.style) {
            IconBackdrop.STYLE_KEYCAP -> {
                val sx = 0.115f + 0.018f * d
                val top = 0.078f + 0.012f * d
                val bot = 0.158f + 0.024f * d
                return RectF(card.left + w * sx, card.top + h * top, card.right - w * sx, card.bottom - h * bot)
            }
            IconBackdrop.STYLE_BEZEL -> {
                val inset = 0.082f + 0.026f * d
                return RectF(card.left + w * inset, card.top + h * inset, card.right - w * inset, card.bottom - h * inset)
            }
            IconBackdrop.STYLE_POP -> {
                val pop = popCardRect(card, b)
                val border = pop.width() * (0.044f + 0.016f * d)
                return RectF(pop.left + border, pop.top + border, pop.right - border, pop.bottom - border)
            }
            IconBackdrop.STYLE_FRAME -> {
                val pad = ((if (b.plateVariant == 1) 0.125f else 0.090f)) + 0.022f * d
                val bot = ((if (b.plateVariant == 1) 0.215f else 0.172f)) + 0.022f * d
                return RectF(card.left + w * pad, card.top + h * pad, card.right - w * pad, card.bottom - h * bot)
            }
            IconBackdrop.STYLE_ACRYLIC -> {
                val rim = 0.060f + 0.022f * d
                val botLift: Float = if (b.plateVariant == 0) 0.02f else 0f
                return RectF(card.left + w * rim, card.top + h * rim,
                        card.right - w * rim, card.bottom - h * (rim + botLift))
            }
            IconBackdrop.STYLE_CARTRIDGE -> {
                val sx = 0.108f + 0.015f * d
                return RectF(card.left + w * sx, card.top + h * 0.285f,
                        card.right - w * sx, card.bottom - h * 0.130f)
            }
            IconBackdrop.STYLE_SCULPT -> {
                val inset = 0.132f + 0.024f * d
                return RectF(card.left + w * inset, card.top + h * inset,
                        card.right - w * inset, card.bottom - h * inset)
            }
            IconBackdrop.STYLE_COIN -> {
                val inset = 0.185f + 0.024f * d
                return RectF(card.left + w * inset, card.top + h * inset,
                        card.right - w * inset, card.bottom - h * inset)
            }
            IconBackdrop.STYLE_CRT -> {
                val sx = 0.114f + 0.018f * d
                val top = 0.105f + 0.012f * d
                val bot = 0.150f + 0.018f * d
                return RectF(card.left + w * sx, card.top + h * top, card.right - w * sx, card.bottom - h * bot)
            }
            IconBackdrop.STYLE_STAMP -> {
                val inset = 0.146f + 0.022f * d
                return RectF(card.left + w * inset, card.top + h * inset,
                        card.right - w * inset, card.bottom - h * inset)
            }
            IconBackdrop.STYLE_PRISM -> {
                val inset = 0.122f + 0.026f * d
                return RectF(card.left + w * inset, card.top + h * inset,
                        card.right - w * inset, card.bottom - h * inset)
            }
            else -> return card
        }
    }

    @JvmStatic
    fun foregroundClipPath(card: RectF, b: IconBackdrop): Path {
        val inner = foregroundRect(card, b)
        when (b.style) {
            IconBackdrop.STYLE_COIN -> {
                val p = Path()
                val cx = card.centerX()
                val cy = card.centerY()
                val r = Math.min(card.width(), card.height()) * (0.406f - 0.02f * ((b.plateDepth - 50) / 50f))
                p.addCircle(cx, cy, r, Path.Direction.CW)
                return p
            }
            IconBackdrop.STYLE_KEYCAP, IconBackdrop.STYLE_BEZEL, IconBackdrop.STYLE_ACRYLIC, IconBackdrop.STYLE_PRISM -> return BackdropRenderer.buildPlatePath(inner, 22, true)
            IconBackdrop.STYLE_POP -> return BackdropRenderer.buildPlatePath(inner, b.corner, b.squircle)
            IconBackdrop.STYLE_FRAME, IconBackdrop.STYLE_STAMP -> return BackdropRenderer.buildPlatePath(inner, 8, false)
            IconBackdrop.STYLE_CARTRIDGE -> {
                val w = card.width()
                val h = card.height()
                val d = (b.plateDepth - 50) / 50f
                val sx = 0.108f + 0.015f * d
                val win = RectF(card.left + w * sx, card.top + h * 0.220f,
                        card.right - w * sx, card.bottom - h * 0.130f)
                return BackdropRenderer.buildPlatePath(win, 10, false)
            }
            IconBackdrop.STYLE_CRT -> return BackdropRenderer.buildPlatePath(inner, 26, true)
            IconBackdrop.STYLE_SCULPT -> return BackdropRenderer.buildPlatePath(inner, 30, true)
            else -> return BackdropRenderer.buildPlatePath(card, b.corner, b.squircle)
        }
    }

    @JvmStatic
    fun drawPlateBackground(
        canvas: Canvas,
        bounds: RectF,
        card: RectF,
        outerPlate: Path?,
        paint: Paint?,
        b: IconBackdrop,
        t: IconTone?,
        analysis: IconForegroundPipeline.SourceAnalysis,
    ) {
        when (b.style) {
            IconBackdrop.STYLE_KEYCAP -> drawKeycap(canvas, bounds, card, outerPlate!!, paint!!, b, analysis)
            IconBackdrop.STYLE_BEZEL -> drawBezel(canvas, bounds, card, outerPlate!!, paint!!, b)
            IconBackdrop.STYLE_POP -> drawPopComic(canvas, card, paint!!, b, analysis)
            IconBackdrop.STYLE_FRAME -> drawPolaroidFrame(canvas, bounds, card, outerPlate!!, paint!!, b, analysis)
            IconBackdrop.STYLE_ACRYLIC -> drawAcrylicNeon(canvas, bounds, card, outerPlate!!, paint!!, b, analysis)
            IconBackdrop.STYLE_CARTRIDGE -> drawCartridge(canvas, bounds, card, outerPlate!!, paint!!, b, analysis)
            IconBackdrop.STYLE_SCULPT -> drawSoftSculpt(canvas, bounds, card, outerPlate!!, paint!!, b, analysis)
            IconBackdrop.STYLE_COIN -> drawCoinMedallion(canvas, bounds, card, paint!!, b, analysis)
            IconBackdrop.STYLE_CRT -> drawCrtDisplay(canvas, bounds, card, outerPlate!!, paint!!, b, analysis)
            IconBackdrop.STYLE_STAMP -> drawPostageStamp(canvas, bounds, card, paint!!, b, analysis)
            IconBackdrop.STYLE_PRISM -> drawIcePrism(canvas, bounds, card, outerPlate!!, paint!!, b, analysis)
        }
    }

    @JvmStatic
    fun drawPlateForegroundOverlay(
        canvas: Canvas,
        card: RectF,
        paint: Paint,
        b: IconBackdrop,
        analysis: IconForegroundPipeline.SourceAnalysis?,
    ) {
        if (b.style != IconBackdrop.STYLE_ACRYLIC && b.style != IconBackdrop.STYLE_CRT
                && b.style != IconBackdrop.STYLE_PRISM && b.style != IconBackdrop.STYLE_BEZEL
                && b.style != IconBackdrop.STYLE_COIN) {
            return
        }
        val sweep: Float = if (b.style == IconBackdrop.STYLE_BEZEL || b.style == IconBackdrop.STYLE_COIN) 0.24f else (b.specularSweep / 100f)
        if (sweep <= 0.02f) return
        val clip = foregroundClipPath(card, b)
        val inner = foregroundRect(card, b)
        val cp = canvas.save()
        try {
            canvas.clipPath(clip)
            paint.setStyle(Paint.Style.FILL)
            BackdropRenderer.setOpaqueShader(paint, LinearGradient(
                    inner.left, inner.top, inner.centerX() + inner.width() * 0.2f, inner.centerY() + inner.height() * 0.1f,
                    intArrayOf(BackdropRenderer.scaledAlpha(0xF0F8FF, 68, sweep), 0x00FFFFFF),
                    floatArrayOf(0f, 1f), Shader.TileMode.CLAMP))
            canvas.drawRect(inner, paint)
        } finally {
            paint.setShader(null)
            canvas.restoreToCount(cp)
        }
    }

    // -----------------------------------------------------------------------
    // 01/02 Keycap (dark PBT / cream ceramic / ice translucent / twotone)
    // -----------------------------------------------------------------------
    @JvmStatic
    private fun drawKeycap(
        canvas: Canvas,
        bounds: RectF,
        card: RectF,
        outer: Path,
        paint: Paint,
        b: IconBackdrop,
        analysis: IconForegroundPipeline.SourceAnalysis,
    ) {
        val variant = b.plateVariant
        val brand = boostBrand(BackdropRenderer.resolveTintColor(b, analysis))
        BackdropRenderer.drawPlateShadow(canvas, bounds, card, outer, paint, b.shadow / 100f)
        val dish = foregroundRect(card, b)
        val dishPath = BackdropRenderer.buildPlatePath(dish, 22, true)

        var topWallA: Int
        var topWallB: Int
        var leftWall: Int
        var rightWall: Int
        var botWallA: Int
        var botWallB: Int
        var dishTop: Int
        var dishBot: Int
        var rimColor: Int
        if (variant == 1) { // cream ceramic
            topWallA = 0xFFFFFFFF.toInt()
            topWallB = 0xFFEAE4D8.toInt()
            leftWall = 0xFFDDD7CB.toInt()
            rightWall = 0xFFCBC4B7.toInt()
            botWallA = 0xFFC8C0B2.toInt()
            botWallB = 0xFF9C9485.toInt()
            dishTop = 0xFFFDFCF9.toInt()
            dishBot = 0xFFE8E2D6.toInt()
            rimColor = 0xFFFFFFFF.toInt()
        } else if (variant == 2) { // ice translucent acrylic
            topWallA = 0xFFE8F7FF.toInt()
            topWallB = 0xFF6FB6E8.toInt()
            leftWall = 0xFF83C0EE.toInt()
            rightWall = 0xFF4982BF.toInt()
            botWallA = 0xFF5D9BD2.toInt()
            botWallB = IconForegroundPipeline.mixRgb(0xFF2E5C94.toInt(), brand, 0.25f, 255)
            dishTop = 0xFFCBEBFF.toInt()
            dishBot = IconForegroundPipeline.mixRgb(0xFF6EA8DB.toInt(), brand, 0.16f, 255)
            rimColor = 0xFFFFFFFF.toInt()
        } else if (variant == 3) { // twotone dark skirt + brand dish
            val enamel = tuneEnamelColor(brand)
            topWallA = 0xFF4B5260.toInt()
            topWallB = 0xFF262B34.toInt()
            leftWall = 0xFF2E343F.toInt()
            rightWall = 0xFF1F242E.toInt()
            botWallA = 0xFF1E222B.toInt()
            botWallB = 0xFF0A0C12.toInt()
            dishTop = IconForegroundPipeline.mixRgb(enamel, Color.WHITE, 0.16f, 255)
            dishBot = IconForegroundPipeline.mixRgb(enamel, Color.BLACK, 0.26f, 255)
            rimColor = 0xFF8D96A8.toInt()
        } else { // dark matte PBT
            topWallA = 0xFF4E5564.toInt()
            topWallB = 0xFF262B34.toInt()
            leftWall = 0xFF2C323D.toInt()
            rightWall = 0xFF1E222B.toInt()
            botWallA = 0xFF1E222C.toInt()
            botWallB = 0xFF090B10.toInt()
            dishTop = 0xFF313743.toInt()
            dishBot = 0xFF1D212A.toInt()
            rimColor = 0xFF7B879E.toInt()
        }

        drawMiteredFourWalls(canvas, card, dish, outer, paint, topWallA, topWallB, leftWall, rightWall, botWallA, botWallB)

        // Concave top dish fill + radial finger scoop
        paint.setStyle(Paint.Style.FILL)
        BackdropRenderer.setOpaqueShader(paint, LinearGradient(dish.centerX(), dish.top, dish.centerX(), dish.bottom,
                dishTop, dishBot, Shader.TileMode.CLAMP))
        canvas.drawPath(dishPath, paint)
        BackdropRenderer.setOpaqueShader(paint, RadialGradient(dish.centerX(), dish.centerY() - dish.height() * 0.08f,
                dish.width() * 0.62f, (if (variant == 1) 0x208C8272 else 0x2605080F), 0x00000000, Shader.TileMode.CLAMP))
        canvas.drawPath(dishPath, paint)

        // Crisp chamfer rim around top dish
        paint.setStyle(Paint.Style.STROKE)
        paint.setStrokeWidth(Math.max(1.2f, card.width() * 0.011f))
        BackdropRenderer.setOpaqueShader(paint, BackdropRenderer.directional(dish, b.lightAngle,
                intArrayOf(BackdropRenderer.scaledAlpha(rimColor, (if (variant == 1) 235 else 185), b.rim / 100f),
                        0x00FFFFFF,
                        BackdropRenderer.scaledAlpha(0x0B0E14, (if (variant == 1) 65 else 120), b.rim / 100f)),
                floatArrayOf(0f, 0.45f, 1f)))
        canvas.drawPath(dishPath, paint)

        // Outer base lip anchor (keeps cream keycap sharp on white wallpaper)
        paint.setStrokeWidth(Math.max(1.0f, card.width() * 0.010f))
        paint.setShader(null)
        paint.setColor((if (variant == 1) 0x8F7C7465.toInt() else ((if (variant == 2) 0x6E356191 else 0x6606080C))))
        canvas.drawPath(outer, paint)
        paint.setStyle(Paint.Style.FILL)
        paint.setShader(null)
        if (variant == 0 && b.ambientGlow > 0) {
            BackdropRenderer.setOpaqueShader(paint, RadialGradient(dish.centerX(), dish.bottom - dish.height() * 0.1f,
                    dish.width() * 0.6f, BackdropRenderer.scaledAlpha(brand, 26, b.ambientGlow / 100f),
                    0x00000000, Shader.TileMode.CLAMP))
            canvas.drawPath(dishPath, paint)
            paint.setShader(null)
        }
    }

    // -----------------------------------------------------------------------
    // 03 Bezel (champagne gold / cool titanium / rose gold / brushed steel)
    // -----------------------------------------------------------------------
    @JvmStatic
    private fun drawBezel(
        canvas: Canvas,
        bounds: RectF,
        card: RectF,
        outer: Path,
        paint: Paint,
        b: IconBackdrop,
    ) {
        BackdropRenderer.drawPlateShadow(canvas, bounds, card, outer, paint, b.shadow / 100f)
        val dial = foregroundRect(card, b)
        val dialPath = BackdropRenderer.buildPlatePath(dial, 22, true)

        var bezelColors: IntArray
        var dialTop: Int
        var dialBot: Int
        if (b.plateVariant == 1) { // cool titanium
            bezelColors = intArrayOf(0xFFF4F8FC.toInt(), 0xFF9AA6B8.toInt(), 0xFFDCE4EE.toInt(), 0xFF647084.toInt(), 0xFFE8EFF6.toInt())
            dialTop = 0xFF1F2633.toInt()
            dialBot = 0xFF0B0E15.toInt()
        } else if (b.plateVariant == 2) { // rose gold
            bezelColors = intArrayOf(0xFFFFEBE4.toInt(), 0xFFDF9F8E.toInt(), 0xFF9E5E52.toInt(), 0xFFEBC0B4.toInt(), 0xFFFFF0EA.toInt())
            dialTop = 0xFF1E1A22.toInt()
            dialBot = 0xFF08070B.toInt()
        } else if (b.plateVariant == 3) { // brushed steel
            bezelColors = intArrayOf(0xFFFFFFFF.toInt(), 0xFFBAC4D2.toInt(), 0xFF6E7786.toInt(), 0xFFE3E9F2.toInt(), 0xFFF8FAFD.toInt())
            dialTop = 0xFF1D222D.toInt()
            dialBot = 0xFF07090D.toInt()
        } else { // champagne gold
            bezelColors = intArrayOf(0xFFFFF4CE.toInt(), 0xFFDFB968.toInt(), 0xFF8B6428.toInt(), 0xFFEED082.toInt(), 0xFF6D4D1C.toInt(), 0xFFFFF1C2.toInt())
            dialTop = 0xFF1E222E.toInt()
            dialBot = 0xFF07090E.toInt()
        }

        paint.setStyle(Paint.Style.FILL)
        BackdropRenderer.setOpaqueShader(paint, BackdropRenderer.directional(card, b.lightAngle, bezelColors, null))
        canvas.drawPath(outer, paint)

        // Dark outer lip for separation on white wallpaper
        paint.setStyle(Paint.Style.STROKE)
        paint.setStrokeWidth(Math.max(1.0f, card.width() * 0.008f))
        paint.setShader(null)
        paint.setColor(0x6B0E0A04)
        canvas.drawPath(outer, paint)

        // Obsidian lacquer recessed dial
        paint.setStyle(Paint.Style.FILL)
        BackdropRenderer.setOpaqueShader(paint, LinearGradient(dial.centerX(), dial.top, dial.centerX(), dial.bottom,
                dialTop, dialBot, Shader.TileMode.CLAMP))
        canvas.drawPath(dialPath, paint)

        // Subtle warm center radial glow inside lacquer dial
        BackdropRenderer.setOpaqueShader(paint, RadialGradient(dial.centerX(), dial.centerY() - dial.height() * 0.14f,
                dial.width() * 0.62f, (if (b.plateVariant == 0) 0x24D4A853 else 0x1AFFFFFF), 0x00000000, Shader.TileMode.CLAMP))
        canvas.drawPath(dialPath, paint)

        // Stepped inner dark bevel groove + inner metal reflection hairline
        paint.setStyle(Paint.Style.STROKE)
        paint.setStrokeWidth(Math.max(1.6f, card.width() * 0.020f))
        paint.setShader(null)
        paint.setColor(0xCC120D06.toInt())
        canvas.drawPath(dialPath, paint)

        paint.setStrokeWidth(Math.max(0.8f, card.width() * 0.006f))
        paint.setColor(BackdropRenderer.scaledAlpha(bezelColors[0], 115, b.rim / 100f))
        canvas.drawPath(dialPath, paint)
        paint.setStyle(Paint.Style.FILL)
        paint.setShader(null)
    }

    // -----------------------------------------------------------------------
    // 04 Pop Comic (Neo-Brutalist offset shadow, Ben-Day halftone, thick ink)
    // -----------------------------------------------------------------------
    @JvmStatic
    private fun popCardRect(card: RectF, b: IconBackdrop): RectF {
        val off = card.width() * (0.044f + 0.016f * ((b.plateDepth - 50) / 50f))
        return RectF(card.left, card.top, card.right - off, card.bottom - off)
    }

    @JvmStatic
    private fun drawPopComic(
        canvas: Canvas,
        card: RectF,
        paint: Paint,
        b: IconBackdrop,
        analysis: IconForegroundPipeline.SourceAnalysis,
    ) {
        val off = card.width() * (0.044f + 0.016f * ((b.plateDepth - 50) / 50f))
        val pop = popCardRect(card, b)
        val shRect = RectF(pop)
        shRect.offset(off, off)
        val shPath = BackdropRenderer.buildPlatePath(shRect, b.corner, b.squircle)
        val popPath = BackdropRenderer.buildPlatePath(pop, b.corner, b.squircle)

        // Zero-blur solid hard black offset shadow
        paint.setStyle(Paint.Style.FILL)
        paint.setShader(null)
        paint.setColor(0xFF111318.toInt())
        canvas.drawPath(shPath, paint)

        var bg: Int
        if (b.plateVariant == 1) { // vintage cream newspaper
            bg = 0xFFF2E9D6.toInt()
        } else if (b.plateVariant == 2) { // custom user color
            bg = b.customColor
        } else {
            val brand = boostBrand(BackdropRenderer.resolveTintColor(b, analysis))
            bg = pickPopSwatch(brand, analysis.p50)
        }
        val hi = IconForegroundPipeline.mixRgb(bg, Color.WHITE, 0.22f, 255)
        val lo = IconForegroundPipeline.mixRgb(bg, Color.BLACK, 0.14f, 255)
        BackdropRenderer.setOpaqueShader(paint, BackdropRenderer.directional(pop, b.lightAngle, intArrayOf(hi, lo), floatArrayOf(0f, 1f)))
        canvas.drawPath(popPath, paint)
        paint.setShader(null)

        // Crisp white comic specular arc in top-left corner
        if (b.specularSweep > 0) {
            val border = pop.width() * (0.044f + 0.016f * ((b.plateDepth - 50) / 50f))
            val specRect = RectF(pop)
            specRect.inset(border * 1.9f, border * 1.9f)
            paint.setStyle(Paint.Style.STROKE)
            paint.setStrokeWidth(Math.max(1.8f, pop.width() * 0.022f))
            paint.setStrokeCap(Paint.Cap.ROUND)
            paint.setColor(BackdropRenderer.scaledAlpha(Color.WHITE, 210, b.specularSweep / 100f))
            canvas.drawArc(specRect, 192f, 52f, false, paint)
            paint.setStrokeCap(Paint.Cap.BUTT)
        }

        // Thick pure black ink border
        val border = pop.width() * (0.044f + 0.016f * ((b.plateDepth - 50) / 50f))
        val rimRect = RectF(pop)
        rimRect.inset(border * 0.5f, border * 0.5f)
        val rimPath = BackdropRenderer.buildPlatePath(rimRect, b.corner, b.squircle)
        paint.setStyle(Paint.Style.STROKE)
        paint.setStrokeWidth(border)
        paint.setColor(0xFF111318.toInt())
        canvas.drawPath(rimPath, paint)
        paint.setStyle(Paint.Style.FILL)
    }

    // -----------------------------------------------------------------------
    // 05 Polaroid Frame (matte art-paper, recessed window, bottom color pill)
    // -----------------------------------------------------------------------
    @JvmStatic
    private fun drawPolaroidFrame(
        canvas: Canvas,
        bounds: RectF,
        card: RectF,
        outer: Path,
        paint: Paint,
        b: IconBackdrop,
        analysis: IconForegroundPipeline.SourceAnalysis,
    ) {
        BackdropRenderer.drawPlateShadow(canvas, bounds, card, outer, paint, b.shadow / 100f)
        val brand = boostBrand(BackdropRenderer.resolveTintColor(b, analysis))
        val darkMat = b.plateVariant == 2
        val topPaper: Int = if (darkMat) 0xFF2B2F38.toInt() else 0xFFFCF9F2.toInt()
        val botPaper: Int = if (darkMat) 0xFF1C1F26.toInt() else 0xFFECE5D9.toInt()

        paint.setStyle(Paint.Style.FILL)
        BackdropRenderer.setOpaqueShader(paint, LinearGradient(card.centerX(), card.top, card.centerX(), card.bottom,
                topPaper, botPaper, Shader.TileMode.CLAMP))
        canvas.drawPath(outer, paint)
        paint.setShader(null)

        paint.setStyle(Paint.Style.STROKE)
        paint.setStrokeWidth(Math.max(1.0f, card.width() * 0.008f))
        paint.setColor((if (darkMat) 0x66FFFFFF else 0x8FCEC5B6.toInt()))
        canvas.drawPath(outer, paint)

        val win = foregroundRect(card, b)
        val winPath = BackdropRenderer.buildPlatePath(win, 8, false)
        val desat = IconForegroundPipeline.mixRgb(brand, 0xFF8C8C8C.toInt(), 0.28f, 255)
        val winBase: Int = if (darkMat) IconForegroundPipeline.mixRgb(0xFF151921.toInt(), desat, 0.20f, 255) else IconForegroundPipeline.mixRgb(0xFFE1DBD0.toInt(), desat, 0.28f, 255)

        paint.setStyle(Paint.Style.FILL)
        BackdropRenderer.setOpaqueShader(paint, RadialGradient(win.centerX(), win.centerY(), win.width() * 0.78f,
                IconForegroundPipeline.mixRgb(winBase, Color.WHITE, (if (darkMat) 0.06f else 0.14f), 255),
                IconForegroundPipeline.mixRgb(winBase, Color.BLACK, 0.10f, 255), Shader.TileMode.CLAMP))
        canvas.drawPath(winPath, paint)
        paint.setShader(null)

        // Recessed cutout border shadow
        paint.setStyle(Paint.Style.STROKE)
        paint.setStrokeWidth(Math.max(1.2f, card.width() * 0.011f))
        BackdropRenderer.setOpaqueShader(paint, BackdropRenderer.directional(win, b.lightAngle,
                intArrayOf((if (darkMat) 0x99000000.toInt() else 0x48524A3E), 0x00000000, (if (darkMat) 0x26FFFFFF else 0x55FFFFFF)),
                floatArrayOf(0f, 0.5f, 1f)))
        canvas.drawPath(winPath, paint)
        paint.setShader(null)

        // Minimalist brand-color pill indicator centered on bottom chin (zero text)
        val pillW = card.width() * 0.22f
        val pillH = Math.max(2.2f, card.height() * 0.026f)
        val pillCy = (win.bottom + card.bottom) * 0.5f
        val pill = RectF(card.centerX() - pillW * 0.5f, pillCy - pillH * 0.5f,
                card.centerX() + pillW * 0.5f, pillCy + pillH * 0.5f)
        paint.setStyle(Paint.Style.FILL)
        paint.setColor(IconForegroundPipeline.mixRgb(brand, 0xFF736C62.toInt(), 0.18f, 232))
        canvas.drawRoundRect(pill, pillH * 0.5f, pillH * 0.5f, paint)
    }

    // -----------------------------------------------------------------------
    // 06 Acrylic Neon (thick smoked acrylic + bottom LED or 360° neon rim)
    // -----------------------------------------------------------------------
    @JvmStatic
    private fun drawAcrylicNeon(
        canvas: Canvas,
        bounds: RectF,
        card: RectF,
        outer: Path,
        paint: Paint,
        b: IconBackdrop,
        analysis: IconForegroundPipeline.SourceAnalysis,
    ) {
        val rawBrand: Int = if (b.plateVariant == 2) b.customColor else BackdropRenderer.resolveTintColor(b, analysis)
        val brand = boostBrand(rawBrand)
        val brightBrand = IconForegroundPipeline.mixRgb(brand, Color.WHITE, 0.45f, 255)
        val fullRim = b.plateVariant == 1

        BackdropRenderer.drawPlateShadow(canvas, bounds, card, outer, paint, b.shadow / 100f)
        if (b.ambientGlow > 0) {
            val glow = b.ambientGlow / 100f
            val pad = Math.min(card.left - bounds.left, card.top - bounds.top)
            if (pad > 1f) {
                val cp = canvas.save()
                canvas.clipRect(bounds)
                canvas.clipOutPath(outer)
                paint.setStyle(Paint.Style.FILL)
                paint.setColor(Color.BLACK)
                paint.setShadowLayer(Math.min(card.width() * 0.09f, pad * 0.55f), 0f,
                        (if (fullRim) card.height() * 0.015f else card.height() * 0.032f),
                        BackdropRenderer.scaledAlpha(brand, (if (fullRim) 110 else 78), glow))
                canvas.drawPath(outer, paint)
                paint.clearShadowLayer()
                canvas.restoreToCount(cp)
            }
        }

        // Smoked outer acrylic wall
        val rimW = Math.max(2f, card.width() * (0.056f + 0.022f * ((b.plateDepth - 50) / 50f)))
        val inner = RectF(card)
        inner.inset(rimW, rimW)
        val cavPath = BackdropRenderer.buildPlatePath(inner, 22, true)

        paint.setStyle(Paint.Style.FILL)
        if (fullRim) {
            BackdropRenderer.setOpaqueShader(paint, LinearGradient(card.left, card.top, card.right, card.bottom,
                    brightBrand, brand, Shader.TileMode.CLAMP))
        } else {
            BackdropRenderer.setOpaqueShader(paint, LinearGradient(card.centerX(), card.top, card.centerX(), card.bottom,
                    intArrayOf(0xFF202A3F.toInt(), IconForegroundPipeline.mixRgb(0xFF1A2233.toInt(), brand, 0.35f, 255),
                            IconForegroundPipeline.mixRgb(brand, Color.WHITE, 0.32f, 255)),
                    floatArrayOf(0f, 0.56f, 1f), Shader.TileMode.CLAMP))
        }
        canvas.drawPath(outer, paint)

        // Smoked dark interior cavity
        BackdropRenderer.setOpaqueShader(paint, LinearGradient(inner.centerX(), inner.top, inner.centerX(), inner.bottom,
                0xFF1C2333.toInt(), 0xFF0A0E17.toInt(), Shader.TileMode.CLAMP))
        canvas.drawPath(cavPath, paint)

        // Internal bottom LED bar wash (or full 360° neon glow wash)
        if (b.caustics > 0 || b.ambientGlow > 0) {
            val strength = Math.max(b.caustics, b.ambientGlow) / 100f
            if (fullRim) {
                paint.setStyle(Paint.Style.STROKE)
                paint.setStrokeWidth(Math.max(2f, card.width() * 0.045f))
                paint.setShader(null)
                paint.setColor(BackdropRenderer.scaledAlpha(brand, 96, strength))
                val cp = canvas.save()
                canvas.clipPath(cavPath)
                canvas.drawPath(cavPath, paint)
                canvas.restoreToCount(cp)
                paint.setStyle(Paint.Style.FILL)
            } else {
                BackdropRenderer.setOpaqueShader(paint, RadialGradient(inner.centerX(), inner.bottom + inner.height() * 0.04f,
                        inner.width() * 0.68f, BackdropRenderer.scaledAlpha(brand, 138, strength),
                        0x00000000, Shader.TileMode.CLAMP))
                canvas.drawPath(cavPath, paint)
                paint.setShader(null)
            }
        }

        // Crisp cool-white top-left bevel catchlight on thick acrylic edge
        paint.setStyle(Paint.Style.STROKE)
        paint.setStrokeWidth(Math.max(1.2f, card.width() * 0.014f))
        BackdropRenderer.setOpaqueShader(paint, BackdropRenderer.directional(card, b.lightAngle,
                intArrayOf(0xDCFFFFFF.toInt(), 0x00FFFFFF, BackdropRenderer.scaledAlpha(brightBrand, 195, b.rim / 100f)),
                floatArrayOf(0f, 0.48f, 1f)))
        canvas.drawPath(outer, paint)
        paint.setStyle(Paint.Style.FILL)
        paint.setShader(null)
    }

    // -----------------------------------------------------------------------
    // 07 Retro Cartridge (3 grip grooves, dark matte sticker + brand stripe)
    // -----------------------------------------------------------------------
    @JvmStatic
    private fun drawCartridge(
        canvas: Canvas,
        bounds: RectF,
        card: RectF,
        outer: Path,
        paint: Paint,
        b: IconBackdrop,
        analysis: IconForegroundPipeline.SourceAnalysis,
    ) {
        BackdropRenderer.drawPlateShadow(canvas, bounds, card, outer, paint, b.shadow / 100f)
        val brand = boostBrand(BackdropRenderer.resolveTintColor(b, analysis))
        var shellTop: Int
        var shellBot: Int
        if (b.plateVariant == 1) { // dark charcoal cartridge
            shellTop = 0xFF3E434E.toInt()
            shellBot = 0xFF232730.toInt()
        } else if (b.plateVariant == 2) { // muted brand cartridge
            val muted = IconForegroundPipeline.mixRgb(brand, 0xFF8E8A82.toInt(), 0.42f, 255)
            shellTop = IconForegroundPipeline.mixRgb(muted, Color.WHITE, 0.18f, 255)
            shellBot = IconForegroundPipeline.mixRgb(muted, Color.BLACK, 0.16f, 255)
        } else { // classic DMG gray
            shellTop = 0xFFE3DFD6.toInt()
            shellBot = 0xFFC0BAB0.toInt()
        }

        paint.setStyle(Paint.Style.FILL)
        BackdropRenderer.setOpaqueShader(paint, LinearGradient(card.centerX(), card.top, card.centerX(), card.bottom,
                shellTop, shellBot, Shader.TileMode.CLAMP))
        canvas.drawPath(outer, paint)
        paint.setShader(null)

        paint.setStyle(Paint.Style.STROKE)
        paint.setStrokeWidth(Math.max(1.0f, card.width() * 0.009f))
        paint.setColor((if (b.plateVariant == 1) 0x66080A0E else 0x997C766A.toInt()))
        canvas.drawPath(outer, paint)

        // 3 crisp parallel molded grip grooves near top edge
        val gw = card.width() * 0.66f
        val gh = Math.max(1.8f, card.height() * 0.028f)
        val gRatios = floatArrayOf(0.068f, 0.114f, 0.160f)
        paint.setStyle(Paint.Style.FILL)
        for (ry in gRatios) {
            val gy = card.top + card.height() * ry
            val groove = RectF(card.centerX() - gw * 0.5f, gy - gh * 0.5f,
                    card.centerX() + gw * 0.5f, gy + gh * 0.5f)
            BackdropRenderer.setOpaqueShader(paint, LinearGradient(groove.centerX(), groove.top, groove.centerX(), groove.bottom,
                    (if (b.plateVariant == 1) 0xFF15181F.toInt() else 0xFF827C71.toInt()),
                    (if (b.plateVariant == 1) 0xFF4C5361.toInt() else 0xFFF0EDE6.toInt()), Shader.TileMode.CLAMP))
            canvas.drawRoundRect(groove, gh * 0.5f, gh * 0.5f, paint)
        }
        paint.setShader(null)

        // Recessed dark matte sticker window with vivid brand top accent bar
        val winPath = foregroundClipPath(card, b)
        val d = (b.plateDepth - 50) / 50f
        val sx = 0.108f + 0.015f * d
        val win = RectF(card.left + card.width() * sx, card.top + card.height() * 0.220f,
                card.right - card.width() * sx, card.bottom - card.height() * 0.130f)

        BackdropRenderer.setOpaqueShader(paint, LinearGradient(win.centerX(), win.top, win.centerX(), win.bottom,
                IconForegroundPipeline.mixRgb(0xFF282D38.toInt(), brand, 0.06f, 255),
                IconForegroundPipeline.mixRgb(0xFF161921.toInt(), brand, 0.04f, 255), Shader.TileMode.CLAMP))
        canvas.drawPath(winPath, paint)
        paint.setShader(null)

        val cp = canvas.save()
        canvas.clipPath(winPath)
        val stripeH = win.height() * 0.095f
        paint.setColor(brand)
        canvas.drawRect(win.left, win.top, win.right, win.top + stripeH, paint)
        paint.setColor(0x6B000000)
        canvas.drawRect(win.left, win.top + stripeH, win.right, win.top + stripeH + Math.max(1f, win.height() * 0.012f), paint)
        canvas.restoreToCount(cp)

        paint.setStyle(Paint.Style.STROKE)
        paint.setStrokeWidth(Math.max(1.2f, card.width() * 0.010f))
        paint.setColor(0x700A0C12)
        canvas.drawPath(winPath, paint)

        // Tiny classic downward insertion triangle notch in bottom chin
        val triCy = (win.bottom + card.bottom) * 0.5f + 0.5f
        val triHw = card.width() * 0.035f
        val triH = card.height() * 0.030f
        val tri = Path()
        tri.moveTo(card.centerX() - triHw, triCy - triH * 0.45f)
        tri.lineTo(card.centerX() + triHw, triCy - triH * 0.45f)
        tri.lineTo(card.centerX(), triCy + triH * 0.55f)
        tri.close()
        paint.setStyle(Paint.Style.FILL)
        paint.setColor((if (b.plateVariant == 1) 0xFF4F5664.toInt() else 0xFF948E82.toInt()))
        canvas.drawPath(tri, paint)
    }

    // -----------------------------------------------------------------------
    // 08 Soft Sculpt (seamless ceramic pillow + smooth concave bowl)
    // -----------------------------------------------------------------------
    @JvmStatic
    private fun drawSoftSculpt(
        canvas: Canvas,
        bounds: RectF,
        card: RectF,
        outer: Path,
        paint: Paint,
        b: IconBackdrop,
        analysis: IconForegroundPipeline.SourceAnalysis,
    ) {
        BackdropRenderer.drawPlateShadow(canvas, bounds, card, outer, paint, b.shadow / 100f)
        val brand = boostBrand(BackdropRenderer.resolveTintColor(b, analysis))
        val dark = b.plateVariant == 1
        var baseTop: Int
        var baseBot: Int
        var bowlTint: Int
        if (dark) {
            baseTop = 0xFF2B303A.toInt()
            baseBot = 0xFF1A1D24.toInt()
            bowlTint = IconForegroundPipeline.mixRgb(0xFF151820.toInt(), brand, 0.14f, 255)
        } else if (b.plateVariant == 2) {
            baseTop = IconForegroundPipeline.mixRgb(b.customColor, Color.WHITE, 0.62f, 255)
            baseBot = IconForegroundPipeline.mixRgb(b.customColor, 0xFF4C4844.toInt(), 0.18f, 255)
            bowlTint = IconForegroundPipeline.mixRgb(b.customColor, Color.WHITE, 0.46f, 255)
        } else {
            baseTop = 0xFFF7F5F0.toInt()
            baseBot = 0xFFDDD7CB.toInt()
            bowlTint = IconForegroundPipeline.mixRgb(0xFFE8E4DC.toInt(), brand, 0.14f, 255)
        }

        paint.setStyle(Paint.Style.FILL)
        BackdropRenderer.setOpaqueShader(paint, BackdropRenderer.directional(card, b.lightAngle, intArrayOf(baseTop, baseBot), floatArrayOf(0f, 1f)))
        canvas.drawPath(outer, paint)

        // Smooth recessed inner bowl via wide soft bevel ring + inverted inner gradient
        val bowl = foregroundRect(card, b)
        val bowlPath = BackdropRenderer.buildPlatePath(bowl, 30, true)
        BackdropRenderer.setOpaqueShader(paint, BackdropRenderer.directional(bowl, b.lightAngle,
                intArrayOf(IconForegroundPipeline.mixRgb(bowlTint, Color.BLACK, (if (dark) 0.34f else 0.10f), 255),
                        IconForegroundPipeline.mixRgb(bowlTint, Color.WHITE, (if (dark) 0.08f else 0.24f), 255)),
                floatArrayOf(0f, 1f)))
        canvas.drawPath(bowlPath, paint)
        paint.setShader(null)

        paint.setStyle(Paint.Style.STROKE)
        paint.setStrokeWidth(Math.max(2.5f, card.width() * 0.048f))
        BackdropRenderer.setOpaqueShader(paint, BackdropRenderer.directional(bowl, b.lightAngle,
                intArrayOf((if (dark) 0x6606080C else 0x56A89E8E), 0x00FFFFFF, (if (dark) 0x26FFFFFF else 0x99FFFFFF.toInt())),
                floatArrayOf(0f, 0.48f, 1f)))
        canvas.drawPath(bowlPath, paint)

        // Crisp subtle outer anchor edge so light ceramic never washes out on white wallpaper
        paint.setStrokeWidth(Math.max(1.0f, card.width() * 0.009f))
        paint.setShader(null)
        paint.setColor((if (dark) 0x48FFFFFF else 0x8F9E9686.toInt()))
        canvas.drawPath(outer, paint)
        paint.setStyle(Paint.Style.FILL)
    }

    // -----------------------------------------------------------------------
    // 09 Coin Medallion (circular 72-tooth knurled rim + cloisonné enamel)
    // -----------------------------------------------------------------------
    @JvmStatic
    private fun drawCoinMedallion(
        canvas: Canvas,
        bounds: RectF,
        card: RectF,
        paint: Paint,
        b: IconBackdrop,
        analysis: IconForegroundPipeline.SourceAnalysis,
    ) {
        val cx = card.centerX()
        val cy = card.centerY()
        val rOuter = Math.min(card.width(), card.height()) * 0.50f
        val coinOuter = Path()
        coinOuter.addCircle(cx, cy, rOuter, Path.Direction.CW)
        BackdropRenderer.drawPlateShadow(canvas, bounds, card, coinOuter, paint, b.shadow / 100f)

        var rimColors: IntArray
        if (b.plateVariant == 1) { // gold coin
            rimColors = intArrayOf(0xFFFFF4CE.toInt(), 0xFFDFB968.toInt(), 0xFF8B6428.toInt(), 0xFFEED082.toInt(), 0xFF6D4D1C.toInt(), 0xFFFFF1C2.toInt())
        } else if (b.plateVariant == 2) { // gunmetal coin
            rimColors = intArrayOf(0xFF9AA5B8.toInt(), 0xFF566072.toInt(), 0xFF2E3542.toInt(), 0xFF7B8699.toInt(), 0xFF222732.toInt())
        } else { // sterling silver
            rimColors = intArrayOf(0xFFFFFFFF.toInt(), 0xFFD5DCE6.toInt(), 0xFF828DA0.toInt(), 0xFFEFF4FA.toInt(), 0xFF707B8E.toInt(), 0xFFF7FAFD.toInt())
        }

        paint.setStyle(Paint.Style.FILL)
        BackdropRenderer.setOpaqueShader(paint, BackdropRenderer.directional(card, b.lightAngle, rimColors, null))
        canvas.drawCircle(cx, cy, rOuter, paint)
        paint.setShader(null)

        // 72 crisp radial knurled coin teeth around outer edge
        val toothIn = rOuter * 0.905f
        val toothOut = rOuter * 0.992f
        paint.setStyle(Paint.Style.STROKE)
        paint.setStrokeWidth(Math.max(0.8f, rOuter * 0.022f))
        for (i in 0 until 72) {
            val ang = i * (Math.PI * 2.0 / 72.0)
            val cos = Math.cos(ang).toFloat()
            val sin = Math.sin(ang).toFloat()
            paint.setColor((if ((i and 1) == 0) 0x52FFFFFF else 0x52000000))
            canvas.drawLine(cx + cos * toothIn, cy + sin * toothIn,
                    cx + cos * toothOut, cy + sin * toothOut, paint)
        }

        // Knurl separation groove + outer anchor rim
        paint.setColor(0x8A1A202C.toInt())
        paint.setStrokeWidth(Math.max(1.0f, rOuter * 0.016f))
        canvas.drawCircle(cx, cy, rOuter * 0.905f, paint)
        paint.setColor(0x6E1A202C)
        paint.setStrokeWidth(Math.max(0.9f, rOuter * 0.012f))
        canvas.drawCircle(cx, cy, rOuter, paint)

        // Recessed cloisonné brand enamel center disc
        val enamelR = rOuter * (0.812f - 0.04f * ((b.plateDepth - 50) / 50f))
        val brand = boostBrand(BackdropRenderer.resolveTintColor(b, analysis))
        val enamel: Int = if (b.plateVariant == 2) IconForegroundPipeline.mixRgb(0xFF141820.toInt(), brand, 0.24f, 255) else tuneEnamelColor(brand)
        paint.setStyle(Paint.Style.FILL)
        BackdropRenderer.setOpaqueShader(paint, LinearGradient(cx, cy - enamelR, cx, cy + enamelR,
                IconForegroundPipeline.mixRgb(enamel, Color.WHITE, 0.16f, 255),
                IconForegroundPipeline.mixRgb(enamel, Color.BLACK, 0.42f, 255), Shader.TileMode.CLAMP))
        canvas.drawCircle(cx, cy, enamelR, paint)

        // Glossy dome center highlight
        BackdropRenderer.setOpaqueShader(paint, RadialGradient(cx - enamelR * 0.22f, cy - enamelR * 0.25f, enamelR * 0.85f,
                0x2AFFFFFF, 0x00000000, Shader.TileMode.CLAMP))
        canvas.drawCircle(cx, cy, enamelR, paint)
        paint.setShader(null)

        paint.setStyle(Paint.Style.STROKE)
        paint.setStrokeWidth(Math.max(1.4f, rOuter * 0.022f))
        paint.setColor(0xAA0A0E16.toInt())
        canvas.drawCircle(cx, cy, enamelR, paint)
        paint.setStyle(Paint.Style.FILL)
    }

    // -----------------------------------------------------------------------
    // 10 CRT Display (gunmetal bezel, curved phosphor tube, glowing power LED)
    // -----------------------------------------------------------------------
    @JvmStatic
    private fun drawCrtDisplay(
        canvas: Canvas,
        bounds: RectF,
        card: RectF,
        outer: Path,
        paint: Paint,
        b: IconBackdrop,
        analysis: IconForegroundPipeline.SourceAnalysis,
    ) {
        BackdropRenderer.drawPlateShadow(canvas, bounds, card, outer, paint, b.shadow / 100f)
        val brand = boostBrand(BackdropRenderer.resolveTintColor(b, analysis))
        val ledColor: Int = if (b.plateVariant == 1) 0xFF52FF9A.toInt() else ((if (b.plateVariant == 2) 0xFFFFB74D.toInt() else IconForegroundPipeline.mixRgb(brand, 0xFF6EFFAF.toInt(), 0.55f, 255)))
        val crtTint: Int = if (b.plateVariant == 1) 0xFF1A4226.toInt() else ((if (b.plateVariant == 2) 0xFF42280E.toInt() else IconForegroundPipeline.mixRgb(0xFF0E1718.toInt(), brand, 0.22f, 255)))

        paint.setStyle(Paint.Style.FILL)
        BackdropRenderer.setOpaqueShader(paint, LinearGradient(card.centerX(), card.top, card.centerX(), card.bottom,
                0xFF3E4450.toInt(), 0xFF1A1E25.toInt(), Shader.TileMode.CLAMP))
        canvas.drawPath(outer, paint)
        paint.setShader(null)

        paint.setStyle(Paint.Style.STROKE)
        paint.setStrokeWidth(Math.max(1.0f, card.width() * 0.009f))
        paint.setColor(0x558EA0BA)
        canvas.drawPath(outer, paint)

        val scr = foregroundRect(card, b)
        val scrPath = BackdropRenderer.buildPlatePath(scr, 26, true)
        // Sloped dark inner monitor bezel ring
        paint.setStrokeWidth(Math.max(2.0f, card.width() * 0.030f))
        paint.setColor(0xFF13171E.toInt())
        canvas.drawPath(scrPath, paint)

        paint.setStyle(Paint.Style.FILL)
        BackdropRenderer.setOpaqueShader(paint, RadialGradient(scr.centerX(), scr.centerY(), scr.width() * 0.72f,
                crtTint, 0xFF05080A.toInt(), Shader.TileMode.CLAMP))
        canvas.drawPath(scrPath, paint)
        paint.setShader(null)

        // Glowing tiny power LED dot in bottom-right bezel chin
        val ledX = scr.right - card.width() * 0.025f
        val ledY = (scr.bottom + card.bottom) * 0.5f
        val ledR = Math.max(1.4f, card.width() * 0.011f)
        BackdropRenderer.setOpaqueShader(paint, RadialGradient(ledX, ledY, ledR * 2.8f,
                IconForegroundPipeline.withAlpha(ledColor, 155), 0x00000000, Shader.TileMode.CLAMP))
        canvas.drawCircle(ledX, ledY, ledR * 2.8f, paint)
        paint.setShader(null)
        paint.setColor(IconForegroundPipeline.mixRgb(ledColor, Color.WHITE, 0.55f, 255))
        canvas.drawCircle(ledX, ledY, ledR, paint)
    }

    // -----------------------------------------------------------------------
    // 11 Postage Stamp (cached 7-per-side perforated cotton paper + frame)
    // -----------------------------------------------------------------------
    @JvmStatic
    private fun drawPostageStamp(
        canvas: Canvas,
        bounds: RectF,
        card: RectF,
        paint: Paint,
        b: IconBackdrop,
        analysis: IconForegroundPipeline.SourceAnalysis,
    ) {
        val stamp = buildStampPath(card)
        BackdropRenderer.drawPlateShadow(canvas, bounds, card, stamp, paint, b.shadow / 100f)
        val brand = boostBrand(BackdropRenderer.resolveTintColor(b, analysis))
        var topPaper: Int
        var botPaper: Int
        var edgeColor: Int
        val dark = b.plateVariant == 2
        if (b.plateVariant == 1) { // crisp white stamp
            topPaper = 0xFFFFFFFF.toInt()
            botPaper = 0xFFF2F4F8.toInt()
            edgeColor = 0x8FABB2C0.toInt()
        } else if (dark) {
            topPaper = 0xFF2E323B.toInt()
            botPaper = 0xFF1F2229.toInt()
            edgeColor = 0x66FFFFFF
        } else { // warm cotton paper
            topPaper = 0xFFFBF7EE.toInt()
            botPaper = 0xFFEAE1D0.toInt()
            edgeColor = 0x99B3A892.toInt()
        }

        paint.setStyle(Paint.Style.FILL)
        BackdropRenderer.setOpaqueShader(paint, LinearGradient(card.centerX(), card.top, card.centerX(), card.bottom,
                topPaper, botPaper, Shader.TileMode.CLAMP))
        canvas.drawPath(stamp, paint)
        paint.setShader(null)

        paint.setStyle(Paint.Style.STROKE)
        paint.setStrokeWidth(Math.max(0.9f, card.width() * 0.008f))
        paint.setColor(edgeColor)
        canvas.drawPath(stamp, paint)

        val frame = foregroundRect(card, b)
        val framePath = BackdropRenderer.buildPlatePath(frame, 8, false)
        val desat = IconForegroundPipeline.mixRgb(brand, 0xFF8C8C8C.toInt(), 0.28f, 255)
        val printCol: Int = if (dark) IconForegroundPipeline.mixRgb(0xFF161A22.toInt(), desat, 0.26f, 255) else IconForegroundPipeline.mixRgb(0xFFE5DFD2.toInt(), desat, 0.36f, 255)
        paint.setStyle(Paint.Style.FILL)
        paint.setColor(printCol)
        canvas.drawPath(framePath, paint)

        val hairline = RectF(frame)
        val hlInset = Math.max(1.8f, frame.width() * 0.032f)
        hairline.inset(hlInset, hlInset)
        paint.setStyle(Paint.Style.STROKE)
        paint.setStrokeWidth(Math.max(0.8f, card.width() * 0.006f))
        paint.setColor((if (dark) 0x55FFFFFF else 0x99FAF6EC.toInt()))
        canvas.drawRoundRect(hairline, 4f, 4f, paint)
        paint.setStyle(Paint.Style.FILL)
    }

    // -----------------------------------------------------------------------
    // 12 Ice Prism (4 mitered optical bevel facets + chromatic dispersion)
    // -----------------------------------------------------------------------
    @JvmStatic
    private fun drawIcePrism(
        canvas: Canvas,
        bounds: RectF,
        card: RectF,
        outer: Path,
        paint: Paint,
        b: IconBackdrop,
        analysis: IconForegroundPipeline.SourceAnalysis,
    ) {
        val brand = boostBrand(BackdropRenderer.resolveTintColor(b, analysis))
        BackdropRenderer.drawPlateShadow(canvas, bounds, card, outer, paint, b.shadow / 100f)
        val table = foregroundRect(card, b)
        val tablePath = BackdropRenderer.buildPlatePath(table, 22, true)

        var topA: Int
        var topB: Int
        var leftCol: Int
        var rightCol: Int
        var botA: Int
        var botB: Int
        var tblTop: Int
        var tblBot: Int
        var dispCyan: Int
        var dispPink: Int
        if (b.plateVariant == 1) { // rose quartz prism
            topA = 0xFFFFF0F7.toInt()
            topB = 0xFFF5A9CE.toInt()
            leftCol = 0xFFD987C4.toInt()
            rightCol = 0xFF7D3B78.toInt()
            botA = 0xFF5D2A62.toInt()
            botB = IconForegroundPipeline.mixRgb(0xFF471E4B.toInt(), brand, 0.42f, 255)
            tblTop = 0xFF441F48.toInt()
            tblBot = 0xFF200F26.toInt()
            dispCyan = 0xFFFFD6EC.toInt()
            dispPink = 0xFF8EF0FF.toInt()
        } else if (b.plateVariant == 2) { // emerald prism
            topA = 0xFFEAFFF6.toInt()
            topB = 0xFF7EE5B8.toInt()
            leftCol = 0xFF42B892.toInt()
            rightCol = 0xFF1D6E5E.toInt()
            botA = 0xFF144E44.toInt()
            botB = IconForegroundPipeline.mixRgb(0xFF0E3832.toInt(), brand, 0.40f, 255)
            tblTop = 0xFF113F39.toInt()
            tblBot = 0xFF082220.toInt()
            dispCyan = 0xFF9EFFF0.toInt()
            dispPink = 0xFFFCE28A.toInt()
        } else { // ice blue crystal
            topA = 0xFFEAF8FF.toInt()
            topB = 0xFF6EC4FA.toInt()
            leftCol = 0xFF5A99EA.toInt()
            rightCol = 0xFF26529A.toInt()
            botA = 0xFF1B3A6E.toInt()
            botB = IconForegroundPipeline.mixRgb(0xFF142C52.toInt(), brand, 0.46f, 255)
            tblTop = 0xFF1E4270.toInt()
            tblBot = 0xFF0D1E38.toInt()
            dispCyan = 0xFF74F5FF.toInt()
            dispPink = 0xFFF7A0F0.toInt()
        }

        drawMiteredFourWalls(canvas, card, table, outer, paint, topA, topB, leftCol, rightCol, botA, botB)

        // Optical crystal inner chamber + off-center brand caustic focus
        paint.setStyle(Paint.Style.FILL)
        BackdropRenderer.setOpaqueShader(paint, BackdropRenderer.directional(table, b.lightAngle, intArrayOf(tblTop, tblBot), floatArrayOf(0f, 1f)))
        canvas.drawPath(tablePath, paint)
        if (b.caustics > 0) {
            BackdropRenderer.setOpaqueShader(paint, RadialGradient(table.centerX() + table.width() * 0.16f,
                    table.centerY() + table.height() * 0.24f, table.width() * 0.65f,
                    BackdropRenderer.scaledAlpha(brand, 140, b.caustics / 100f), 0x00000000, Shader.TileMode.CLAMP))
            canvas.drawPath(tablePath, paint)
        }

        // Chromatic prism dispersion rim (cyan top-left -> magenta bottom-right)
        paint.setStyle(Paint.Style.STROKE)
        paint.setStrokeWidth(Math.max(1.4f, card.width() * 0.018f))
        BackdropRenderer.setOpaqueShader(paint, BackdropRenderer.directional(card, b.lightAngle,
                intArrayOf(BackdropRenderer.scaledAlpha(dispCyan, 200, b.chromatic / 100f),
                        0x00FFFFFF,
                        BackdropRenderer.scaledAlpha(dispPink, 210, b.chromatic / 100f)),
                floatArrayOf(0f, 0.5f, 1f)))
        canvas.drawPath(outer, paint)

        // Crisp white-ice inner table rim
        paint.setStrokeWidth(Math.max(1.1f, card.width() * 0.011f))
        BackdropRenderer.setOpaqueShader(paint, BackdropRenderer.directional(table, b.lightAngle,
                intArrayOf(0xE8FFFFFF.toInt(), 0x22FFFFFF, BackdropRenderer.scaledAlpha(dispCyan, 128, b.rim / 100f)),
                floatArrayOf(0f, 0.55f, 1f)))
        canvas.drawPath(tablePath, paint)
        paint.setStyle(Paint.Style.FILL)
        paint.setShader(null)
    }

    // -----------------------------------------------------------------------
    // Geometry & Color Helpers
    // -----------------------------------------------------------------------
    @JvmStatic
    private fun drawMiteredFourWalls(
        canvas: Canvas,
        outer: RectF,
        inner: RectF,
        outerClip: Path,
        paint: Paint,
        topA: Int,
        topB: Int,
        leftCol: Int,
        rightCol: Int,
        botA: Int,
        botB: Int,
    ) {
        val cp = canvas.save()
        try {
            canvas.clipPath(outerClip)
            paint.setStyle(Paint.Style.FILL)
            // Solid opaque base fill eliminates corner holes behind the rounded inner dish/table
            // and prevents anti-aliasing seam cracks between adjacent miter wedges.
            BackdropRenderer.setOpaqueShader(paint, LinearGradient(outer.centerX(), outer.top, outer.centerX(), outer.bottom,
                    topB, botA, Shader.TileMode.CLAMP))
            canvas.drawPath(outerClip, paint)

            val cx = inner.centerX()
            val cy = inner.centerY()
            val p = Path()

            // Top facet
            p.moveTo(outer.left, outer.top)
            p.lineTo(outer.right, outer.top)
            p.lineTo(cx, cy)
            p.close()
            BackdropRenderer.setOpaqueShader(paint, LinearGradient(outer.centerX(), outer.top, outer.centerX(), inner.top,
                    topA, topB, Shader.TileMode.CLAMP))
            canvas.drawPath(p, paint)

            // Bottom facet
            p.reset()
            p.moveTo(outer.right, outer.bottom)
            p.lineTo(outer.left, outer.bottom)
            p.lineTo(cx, cy)
            p.close()
            BackdropRenderer.setOpaqueShader(paint, LinearGradient(outer.centerX(), inner.bottom, outer.centerX(), outer.bottom,
                    botA, botB, Shader.TileMode.CLAMP))
            canvas.drawPath(p, paint)

            // Left facet
            p.reset()
            p.moveTo(outer.left, outer.bottom)
            p.lineTo(outer.left, outer.top)
            p.lineTo(cx, cy)
            p.close()
            BackdropRenderer.setOpaqueShader(paint, LinearGradient(outer.left, outer.centerY(), inner.left, outer.centerY(),
                    IconForegroundPipeline.mixRgb(leftCol, Color.BLACK, 0.22f, 255), leftCol, Shader.TileMode.CLAMP))
            canvas.drawPath(p, paint)

            // Right facet
            p.reset()
            p.moveTo(outer.right, outer.top)
            p.lineTo(outer.right, outer.bottom)
            p.lineTo(cx, cy)
            p.close()
            BackdropRenderer.setOpaqueShader(paint, LinearGradient(inner.right, outer.centerY(), outer.right, outer.centerY(),
                    rightCol, IconForegroundPipeline.mixRgb(rightCol, Color.BLACK, 0.26f, 255), Shader.TileMode.CLAMP))
            canvas.drawPath(p, paint)

            // Crisp subtle diagonal corner miter crease highlights confined to the beveled skirt.
            paint.setShader(null)
            paint.setStyle(Paint.Style.STROKE)
            paint.setStrokeWidth(Math.max(0.9f, outer.width() * 0.008f))
            paint.setColor(0x45FFFFFF)
            canvas.drawLine(outer.left, outer.top, inner.left, inner.top, paint)
            canvas.drawLine(outer.right, outer.top, inner.right, inner.top, paint)
            paint.setColor(0x28FFFFFF)
            canvas.drawLine(outer.left, outer.bottom, inner.left, inner.bottom, paint)
            canvas.drawLine(outer.right, outer.bottom, inner.right, inner.bottom, paint)
            paint.setStyle(Paint.Style.FILL)
        } finally {
            paint.setShader(null)
            paint.setColor(Color.WHITE)
            paint.setStyle(Paint.Style.FILL)
            canvas.restoreToCount(cp)
        }
    }

    @JvmStatic
    private fun buildStampPath(card: RectF): Path {
        var unit: Path? = sUnitStampPath
        if (unit == null) {
            synchronized (StylizedPlateRenderer::class.java) {
                if (sUnitStampPath == null) {
                    sUnitStampPath = createUnitStampPath()
                }
                unit = sUnitStampPath
            }
        }
        val out = Path()
        val m = Matrix()
        m.setScale(card.width() * 0.5f, card.height() * 0.5f)
        m.postTranslate(card.centerX(), card.centerY())
        unit!!.transform(m, out)
        return out
    }

    @JvmStatic
    private fun createUnitStampPath(): Path {
        val p = Path()
        val n = 7
        val notchR = 0.072f
        val span = 1.60f
        p.moveTo(-1f, -1f)
        // Top edge (left -> right), sweeping inward (+y)
        for (i in 0 until n) {
            val cx = -span * 0.5f + span * i / (n - 1)
            p.lineTo(cx - notchR, -1f)
            p.arcTo(RectF(cx - notchR, -1f - notchR, cx + notchR, -1f + notchR), 180f, -180f, false)
        }
        p.lineTo(1f, -1f)
        // Right edge (top -> bottom), sweeping inward (-x)
        for (i in 0 until n) {
            val cy = -span * 0.5f + span * i / (n - 1)
            p.lineTo(1f, cy - notchR)
            p.arcTo(RectF(1f - notchR, cy - notchR, 1f + notchR, cy + notchR), 270f, -180f, false)
        }
        p.lineTo(1f, 1f)
        // Bottom edge (right -> left), sweeping inward (-y)
        for (i in n - 1 downTo 0) {
            val cx = -span * 0.5f + span * i / (n - 1)
            p.lineTo(cx + notchR, 1f)
            p.arcTo(RectF(cx - notchR, 1f - notchR, cx + notchR, 1f + notchR), 0f, -180f, false)
        }
        p.lineTo(-1f, 1f)
        // Left edge (bottom -> top), sweeping inward (+x)
        for (i in n - 1 downTo 0) {
            val cy = -span * 0.5f + span * i / (n - 1)
            p.lineTo(-1f, cy + notchR)
            p.arcTo(RectF(-1f - notchR, cy - notchR, -1f + notchR, cy + notchR), 90f, -180f, false)
        }
        p.close()
        return p
    }

    @JvmStatic
    private fun boostBrand(raw: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV((raw or 0xFF000000.toInt()), hsv)
        hsv[1] = Math.min(1f, Math.max(0.62f, hsv[1] * 1.15f))
        hsv[2] = Math.min(1f, Math.max(0.86f, hsv[2] * 1.12f))
        return Color.HSVToColor(hsv)
    }

    @JvmStatic
    private fun tuneEnamelColor(brand: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV((brand or 0xFF000000.toInt()), hsv)
        val deg = hsv[0]
        if (deg >= 38f && deg <= 68f) {
            hsv[0] = deg - 8f
            hsv[1] = Math.min(0.92f, Math.max(0.76f, hsv[1]))
            hsv[2] = 0.64f
        } else if (deg >= 110f && deg <= 170f) {
            hsv[1] = Math.min(0.86f, Math.max(0.68f, hsv[1]))
            hsv[2] = 0.56f
        } else {
            hsv[1] = Math.min(0.88f, Math.max(0.64f, hsv[1]))
            hsv[2] = Math.min(0.62f, Math.max(0.46f, hsv[2] * 0.72f))
        }
        return Color.HSVToColor(hsv)
    }

    @JvmStatic
    private fun pickPopSwatch(brand: Int, p50Lum: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV((brand or 0xFF000000.toInt()), hsv)
        val deg = hsv[0]
        val sat = hsv[1]
        if (sat < 0.22f) return POP_SWATCHES[5]
        if (deg < 22f || deg >= 340f) return if (p50Lum < 82f) POP_SWATCHES[6] else POP_SWATCHES[2]
        if (deg < 65f) return POP_SWATCHES[4]
        if (deg < 165f) return if (p50Lum > 150f) POP_SWATCHES[0] else POP_SWATCHES[3]
        if (deg < 208f) return POP_SWATCHES[5]
        if (deg < 252f) return if (p50Lum < 148f) POP_SWATCHES[1] else POP_SWATCHES[5]
        if (deg < 305f) return POP_SWATCHES[1]
        return POP_SWATCHES[2]
    }

    @JvmStatic
    fun imagePlateForegroundRect(card: RectF, b: IconBackdrop?): RectF {
        if (b != null && b.isImagePlate() && b.plateImageKey.isEmpty()) {
            var shiftXFrac = 0f
            var shiftYFrac = 0f
            if (b.plateVariant == 31) shiftYFrac = 0.05f       // cat-ear jelly: sit centered below ears
            else if (b.plateVariant == 40) shiftYFrac = 0.18f  // 3.5" floppy: centered in lower cream label
            else if (b.plateVariant == 43) shiftYFrac = 0.07f  // classic window: centered below pinstripe title bar
            else if (b.plateVariant == 45) shiftYFrac = 0.095f // win95 window: centered below navy title bar
            else if (b.plateVariant == 46) shiftXFrac = 0.054f // cd jewel case: clear of left ridged spine
            else if (b.plateVariant == 48) shiftYFrac = 0.043f // embroidery hoop: clear of 12 o'clock brass clasp
            if (shiftXFrac != 0f || shiftYFrac != 0f) {
                val sx = card.width() * shiftXFrac
                val sy = card.height() * shiftYFrac
                return RectF(card.left + sx, card.top + sy, card.right + sx, card.bottom + sy)
            }
        }
        return card
    }

    @JvmStatic
    fun shouldClipImagePlate(b: IconBackdrop?): Boolean {
        if (b == null || !b.isImagePlate()) return false
        return b.clipShape || b.squircle || !BackdropImageStore.hasNativeAlpha(b)
    }

    @JvmStatic
    fun drawImagePlateBackground(
        canvas: Canvas,
        bounds: RectF,
        card: RectF,
        plate: Path?,
        paint: Paint?,
        b: IconBackdrop,
        analysis: IconForegroundPipeline.SourceAnalysis?,
    ) {
        val entry: BackdropImageStore.PlateEntry? = BackdropImageStore.resolve(b)
        val dark: Boolean = if (entry != null) entry.isDark else BackdropImageStore.isDark(b)
        val clipToShape = b.clipShape || b.squircle || (entry != null && !entry.hasNativeAlpha)
        val shStrength = b.shadow / 100f

        if (entry == null || entry.bitmap == null || entry.bitmap.isRecycled()) {
            // Graceful fallback when running headless or if a custom file was removed.
            if (shStrength > 0f) {
                BackdropRenderer.drawPlateShadow(canvas, bounds, card, plate!!, paint!!, shStrength)
            }
            val platePaint = paint!!
            platePaint.setShader(null)
            platePaint.setStyle(Paint.Style.FILL)
            platePaint.setColor((if (dark) 0xFF232833.toInt() else 0xFFEBE7DF.toInt()))
            canvas.drawPath(plate!!, platePaint)
            return
        }

        var plateBmp = entry.bitmap
        var tinted: Bitmap? = null
        val shouldTint = (b.glassTint == IconBackdrop.GLASS_TINT_BRAND || b.glassTint == IconBackdrop.GLASS_TINT_CUSTOM)
                && b.fillOpacity > 0
        if (shouldTint) {
            val rawDye: Int = if (b.glassTint == IconBackdrop.GLASS_TINT_CUSTOM) b.customColor else BackdropRenderer.resolveTintColor(b, analysis)
            tinted = tintPlateBitmap(plateBmp, rawDye, b.fillOpacity / 100f)
            if (tinted != null) plateBmp = tinted
        } else if (b.plateImageKey.isEmpty() && b.plateVariant == 28 && b.plateLightness < 80) {
            // Caramel-toasted butter biscuit darkening (16%) so ivory icing stays crisp at 48px.
            tinted = darkenPlateBitmap(plateBmp, 0.84f)
            if (tinted != null) plateBmp = tinted
        }

        try {
            val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            if (clipToShape) {
                if (shStrength > 0f) {
                    BackdropRenderer.drawPlateShadow(canvas, bounds, card, plate!!, paint!!, shStrength)
                }
                val cp = canvas.saveLayer(bounds, null)
                try {
                    canvas.drawBitmap(plateBmp, null, card, imgPaint)
                    val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                    maskPaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                    maskPaint.color = Color.WHITE
                    maskPaint.style = Paint.Style.FILL
                    canvas.drawPath(plate!!, maskPaint)
                } finally {
                    canvas.restoreToCount(cp)
                }
                if (b.rim > 0) {
                    val rimStrength = b.rim / 100f
                    val platePaint = paint!!
                    platePaint.setShader(null)
                    platePaint.setStyle(Paint.Style.STROKE)
                    platePaint.setStrokeWidth(Math.max(1f, card.width() * 0.008f))
                    platePaint.setColor(IconForegroundPipeline.withAlpha((if (dark) 0xFFFFFF else 0x1E293B),
                            Math.round(((if (dark) 48 else 30)) * rimStrength)))
                    canvas.drawPath(plate, platePaint)
                    platePaint.setStyle(Paint.Style.FILL)
                }
            } else {
                // Built-in 288x288 plates already have ~6% transparent margin matching DEFAULT_INSET=6.
                val insetDelta = (b.outerInset - IconBackdrop.DEFAULT_INSET) / 100f * Math.min(bounds.width(), bounds.height())
                val drawRect = RectF(
                        bounds.left + insetDelta,
                        bounds.top + insetDelta,
                        bounds.right - insetDelta,
                        bounds.bottom - insetDelta)
                if (shStrength > 0f) {
                    drawAlphaPlateShadow(canvas, plateBmp, drawRect, shStrength, dark)
                }
                canvas.drawBitmap(plateBmp, null, drawRect, imgPaint)
            }

            // Signature center record-label ring for built-in vinyl record plate (variant == 6).
            if (b.plateImageKey.isEmpty() && b.plateVariant == 6 && b.plateDepth > 0) {
                val ringStrength = IconForegroundPipeline.limit(b.plateDepth, 0, 100) / 100f
                val rawTint = BackdropRenderer.resolveTintColor(b, analysis)
                val hsv = FloatArray(3)
                Color.colorToHSV(rawTint or 0xFF000000.toInt(), hsv)
                hsv[1] = Math.min(0.78f, Math.max(0.45f, hsv[1]))
                hsv[2] = Math.min(0.86f, Math.max(0.55f, hsv[2]))
                val labelColor = Color.HSVToColor(hsv)
                val cx = bounds.centerX()
                val cy = bounds.centerY()
                val r = Math.min(card.width(), card.height()) * 0.282f
                val platePaint = paint!!
                platePaint.setShader(null)
                platePaint.setStyle(Paint.Style.FILL)
                platePaint.setColor(IconForegroundPipeline.withAlpha(labelColor, Math.round(58 * ringStrength)))
                canvas.drawCircle(cx, cy, r, platePaint)
                platePaint.setStyle(Paint.Style.STROKE)
                platePaint.setStrokeWidth(Math.max(1.4f, r * 0.065f))
                platePaint.setColor(IconForegroundPipeline.withAlpha(labelColor, Math.round(172 * ringStrength)))
                canvas.drawCircle(cx, cy, r, platePaint)
                platePaint.setStrokeWidth(Math.max(0.8f, r * 0.024f))
                platePaint.setColor(IconForegroundPipeline.withAlpha(0xFFFFFF, Math.round(44 * ringStrength)))
                canvas.drawCircle(cx, cy, r * 0.90f, platePaint)
                platePaint.setStyle(Paint.Style.FILL)
            }
        } finally {
            if (tinted != null && tinted !== entry.bitmap && !tinted.isRecycled()) {
                tinted.recycle()
            }
        }
    }

    @JvmStatic
    fun drawImagePlateForegroundOverlay(
        canvas: Canvas,
        bounds: RectF,
        card: RectF,
        plate: Path?,
        paint: Paint,
        b: IconBackdrop,
    ) {
        if (b.specularSweep <= 0) return
        val s = IconForegroundPipeline.limit(b.specularSweep, 0, 100) / 100f
        val entry: BackdropImageStore.PlateEntry? = BackdropImageStore.resolve(b)
        val clipToShape = b.clipShape || b.squircle || (entry != null && !entry.hasNativeAlpha)
        val isResin = b.plateImageKey.isEmpty() && b.plateVariant == 2
        val isJade = b.plateImageKey.isEmpty() && b.plateVariant == 1
        val isCeramic = b.plateImageKey.isEmpty() && (b.plateVariant == 3 || b.plateVariant == 13)
        val isLacquer = b.plateImageKey.isEmpty() && (b.plateVariant == 8 || b.plateVariant == 12)
        val isAgate = b.plateImageKey.isEmpty() && b.plateVariant == 10
        val isEmerald = b.plateImageKey.isEmpty() && b.plateVariant == 14
        val isIce = b.plateImageKey.isEmpty() && b.plateVariant == 17
        val isRoseQuartz = b.plateImageKey.isEmpty() && b.plateVariant == 19
        val isLens = b.plateImageKey.isEmpty() && b.plateVariant == 25
        val isJelly = b.plateImageKey.isEmpty() && b.plateVariant == 31

        val layerWidth = Math.max(1, Math.round(bounds.width()))
        val layerHeight = Math.max(1, Math.round(bounds.height()))
        if (!clipToShape && entry != null && entry.bitmap != null && !entry.bitmap.isRecycled()) {
            // Mask the glaze overlay strictly by the plate's alpha silhouette.
            val cp = canvas.saveLayer(bounds, null)
            try {
                drawGlazeShading(canvas, card, paint, s, isResin, isJade, isCeramic, isLacquer, isAgate, isEmerald, isIce, isRoseQuartz, isLens, isJelly)
                val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                maskPaint.setXfermode(PorterDuffXfermode(PorterDuff.Mode.DST_IN))
                val insetDelta = (b.outerInset - IconBackdrop.DEFAULT_INSET) / 100f * Math.min(layerWidth, layerHeight)
                val drawRect = RectF(
                        bounds.left + insetDelta,
                        bounds.top + insetDelta,
                        bounds.right - insetDelta,
                        bounds.bottom - insetDelta)
                canvas.drawBitmap(entry.bitmap, null, drawRect, maskPaint)
            } finally {
                paint.setShader(null)
                canvas.restoreToCount(cp)
            }
        } else {
            val cp = canvas.save()
            canvas.clipPath(plate!!)
            try {
                drawGlazeShading(canvas, card, paint, s, isResin, isJade, isCeramic, isLacquer, isAgate, isEmerald, isIce, isRoseQuartz, isLens, isJelly)
            } finally {
                paint.setShader(null)
                canvas.restoreToCount(cp)
            }
        }
    }

    @JvmStatic
    private fun drawGlazeShading(
        canvas: Canvas,
        card: RectF,
        paint: Paint,
        s: Float,
        isResin: Boolean,
        isJade: Boolean,
        isCeramic: Boolean,
        isLacquer: Boolean,
        isAgate: Boolean,
        isEmerald: Boolean,
        isIce: Boolean,
        isRoseQuartz: Boolean,
        isLens: Boolean,
        isJelly: Boolean,
    ) {
        val cx = card.centerX()
        val cy = card.centerY()
        val r = Math.min(card.width(), card.height()) * 0.5f
        paint.setStyle(Paint.Style.FILL)
        if (isResin) {
            // Glossy curved epoxy dome: diagonal veil + crisp top-left crescent + bottom bounce.
            BackdropRenderer.setOpaqueShader(paint, LinearGradient(
                    card.left, card.top, card.right, card.bottom,
                    intArrayOf(
                        IconForegroundPipeline.withAlpha(0xFFFDF8, Math.round(92 * s)),
                        IconForegroundPipeline.withAlpha(0xFFFDF8, Math.round(28 * s)),
                        IconForegroundPipeline.withAlpha(0xFFFFFF, 0),
                        IconForegroundPipeline.withAlpha(0xFFFBF5, Math.round(42 * s)),
                    ),
                    floatArrayOf(0f, 0.36f, 0.68f, 1f),
                    Shader.TileMode.CLAMP))
            canvas.drawRect(card, paint)
            paint.setShader(null)
            paint.setStyle(Paint.Style.STROKE)
            paint.setStrokeCap(Paint.Cap.ROUND)
            paint.setStrokeWidth(Math.max(1.5f, r * 0.085f))
            paint.setColor(IconForegroundPipeline.withAlpha(0xFFFFFF, Math.round(135 * s)))
            val arcRect = RectF(cx - r * 0.78f, cy - r * 0.78f, cx + r * 0.78f, cy + r * 0.78f)
            canvas.drawArc(arcRect, 195f, 68f, false, paint)
            paint.setStrokeWidth(Math.max(1f, r * 0.055f))
            paint.setColor(IconForegroundPipeline.withAlpha(0xFFFFFF, Math.round(62 * s)))
            canvas.drawArc(arcRect, 22f, 52f, false, paint)
            paint.setStyle(Paint.Style.FILL)
        } else if (isJade) {
            // Milky-translucent jade glaze so the icon sits organically beneath the stone.
            BackdropRenderer.setOpaqueShader(paint, RadialGradient(
                    cx - r * 0.25f, cy - r * 0.35f, r * 1.15f,
                    intArrayOf(
                        IconForegroundPipeline.withAlpha(0xF2FAF6, Math.round(94 * s)),
                        IconForegroundPipeline.withAlpha(0xE6F4EE, Math.round(38 * s)),
                        IconForegroundPipeline.withAlpha(0xE6F4EE, 0),
                    ),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP))
            canvas.drawRect(card, paint)
        } else if (isAgate) {
            // Warm luminous Southern Red Agate dome glow so gold gleams from within the stone.
            BackdropRenderer.setOpaqueShader(paint, RadialGradient(
                    cx - r * 0.24f, cy - r * 0.34f, r * 1.15f,
                    intArrayOf(
                        IconForegroundPipeline.withAlpha(0xFFF4E8, Math.round(86 * s)),
                        IconForegroundPipeline.withAlpha(0xFFDAD0, Math.round(34 * s)),
                        IconForegroundPipeline.withAlpha(0xFFDAD0, 0),
                    ),
                    floatArrayOf(0f, 0.56f, 1f),
                    Shader.TileMode.CLAMP))
            canvas.drawRect(card, paint)
            paint.setShader(null)
            paint.setStyle(Paint.Style.STROKE)
            paint.setStrokeCap(Paint.Cap.ROUND)
            paint.setStrokeWidth(Math.max(1.2f, r * 0.068f))
            paint.setColor(IconForegroundPipeline.withAlpha(0xFFF0E4, Math.round(78 * s)))
            val arcRect = RectF(cx - r * 0.80f, cy - r * 0.80f, cx + r * 0.80f, cy + r * 0.80f)
            canvas.drawArc(arcRect, 198f, 62f, false, paint)
            paint.setStyle(Paint.Style.FILL)
        } else if (isEmerald) {
            // Cool translucent emerald-jade dome glow.
            BackdropRenderer.setOpaqueShader(paint, RadialGradient(
                    cx - r * 0.24f, cy - r * 0.34f, r * 1.15f,
                    intArrayOf(
                        IconForegroundPipeline.withAlpha(0xE8FBF2, Math.round(84 * s)),
                        IconForegroundPipeline.withAlpha(0xB8EBD6, Math.round(32 * s)),
                        IconForegroundPipeline.withAlpha(0xB8EBD6, 0),
                    ),
                    floatArrayOf(0f, 0.56f, 1f),
                    Shader.TileMode.CLAMP))
            canvas.drawRect(card, paint)
            paint.setShader(null)
            paint.setStyle(Paint.Style.STROKE)
            paint.setStrokeCap(Paint.Cap.ROUND)
            paint.setStrokeWidth(Math.max(1.2f, r * 0.068f))
            paint.setColor(IconForegroundPipeline.withAlpha(0xE6FBF3, Math.round(74 * s)))
            val arcRect = RectF(cx - r * 0.80f, cy - r * 0.80f, cx + r * 0.80f, cy + r * 0.80f)
            canvas.drawArc(arcRect, 198f, 62f, false, paint)
            paint.setStyle(Paint.Style.FILL)
        } else if (isIce) {
            // Perimeter-only crisp icy crystal crescent highlights (zero center white fog).
            paint.setShader(null)
            paint.setStyle(Paint.Style.STROKE)
            paint.setStrokeCap(Paint.Cap.ROUND)
            paint.setStrokeWidth(Math.max(1.5f, r * 0.080f))
            paint.setColor(IconForegroundPipeline.withAlpha(0xF4FCFF, Math.round(126 * s)))
            val arcRect = RectF(cx - r * 0.80f, cy - r * 0.80f, cx + r * 0.80f, cy + r * 0.80f)
            canvas.drawArc(arcRect, 195f, 68f, false, paint)
            paint.setStrokeWidth(Math.max(1f, r * 0.052f))
            paint.setColor(IconForegroundPipeline.withAlpha(0xCBEBFF, Math.round(68 * s)))
            canvas.drawArc(arcRect, 20f, 54f, false, paint)
            paint.setStyle(Paint.Style.FILL)
        } else if (isRoseQuartz) {
            // Delicate blush-rose dome glow (kept light so foregrounds remain crisp).
            BackdropRenderer.setOpaqueShader(paint, RadialGradient(
                    cx - r * 0.25f, cy - r * 0.35f, r * 1.15f,
                    intArrayOf(
                        IconForegroundPipeline.withAlpha(0xFFF4F8, Math.round(68 * s)),
                        IconForegroundPipeline.withAlpha(0xFBD6E2, Math.round(24 * s)),
                        IconForegroundPipeline.withAlpha(0xFBD6E2, 0),
                    ),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP))
            canvas.drawRect(card, paint)
        } else if (isLacquer) {
            // Sleek diagonal crimson piano-lacquer specular band.
            BackdropRenderer.setOpaqueShader(paint, LinearGradient(
                    card.left, card.top, card.right, card.bottom,
                    intArrayOf(
                        IconForegroundPipeline.withAlpha(0xFFF6EC, Math.round(72 * s)),
                        IconForegroundPipeline.withAlpha(0xFFF6EC, Math.round(14 * s)),
                        IconForegroundPipeline.withAlpha(0xFFF6EC, 0),
                        IconForegroundPipeline.withAlpha(0xFFEEDC, Math.round(28 * s)),
                    ),
                    floatArrayOf(0f, 0.34f, 0.72f, 1f),
                    Shader.TileMode.CLAMP))
            canvas.drawRect(card, paint)
        } else if (isLens) {
            // Subtle circular Leica/Zeiss emerald + magenta anti-reflective glass coating glint.
            paint.setShader(null)
            paint.setStyle(Paint.Style.STROKE)
            paint.setStrokeCap(Paint.Cap.ROUND)
            paint.setStrokeWidth(Math.max(1.6f, r * 0.11f))
            val emRect = RectF(cx - r * 0.62f, cy - r * 0.62f, cx + r * 0.62f, cy + r * 0.62f)
            paint.setColor(IconForegroundPipeline.withAlpha(0x5CE8B2, Math.round(68 * s)))
            canvas.drawArc(emRect, 198f, 64f, false, paint)
            val mgRect = RectF(cx - r * 0.58f, cy - r * 0.58f, cx + r * 0.58f, cy + r * 0.58f)
            paint.setColor(IconForegroundPipeline.withAlpha(0xD870EC, Math.round(56 * s)))
            canvas.drawArc(mgRect, 20f, 60f, false, paint)
            paint.setStyle(Paint.Style.FILL)
            BackdropRenderer.setOpaqueShader(paint, RadialGradient(
                    cx - r * 0.24f, cy - r * 0.28f, r * 0.42f,
                    IconForegroundPipeline.withAlpha(0xF0F8FF, Math.round(38 * s)),
                    IconForegroundPipeline.withAlpha(0xF0F8FF, 0),
                    Shader.TileMode.CLAMP))
            canvas.drawCircle(cx - r * 0.24f, cy - r * 0.28f, r * 0.42f, paint)
        } else if (isJelly) {
            // Soft translucent blush-white jelly dome crescent sheen (rim-focused so center stays vivid).
            BackdropRenderer.setOpaqueShader(paint, RadialGradient(
                    cx, cy - r * 0.36f, r * 0.96f,
                    intArrayOf(
                        IconForegroundPipeline.withAlpha(0xFFF6FC, Math.round(46 * s)),
                        IconForegroundPipeline.withAlpha(0xFFF6FC, 0),
                    ),
                    floatArrayOf(0f, 0.72f),
                    Shader.TileMode.CLAMP))
            canvas.drawRect(card, paint)
            paint.setShader(null)
            paint.setStyle(Paint.Style.STROKE)
            paint.setStrokeCap(Paint.Cap.ROUND)
            paint.setStrokeWidth(Math.max(1.4f, r * 0.085f))
            paint.setColor(IconForegroundPipeline.withAlpha(0xFFF6FC, Math.round(92 * s)))
            val arcRect = RectF(cx - r * 0.76f, cy - r * 0.76f, cx + r * 0.76f, cy + r * 0.76f)
            canvas.drawArc(arcRect, 198f, 62f, false, paint)
            paint.setStyle(Paint.Style.FILL)
        } else if (isCeramic) {
            BackdropRenderer.setOpaqueShader(paint, LinearGradient(
                    card.left, card.top, card.right, card.bottom,
                    intArrayOf(
                        IconForegroundPipeline.withAlpha(0xFFFBF0, Math.round(62 * s)),
                        IconForegroundPipeline.withAlpha(0xFFFBF0, 0),
                    ),
                    floatArrayOf(0f, 0.52f),
                    Shader.TileMode.CLAMP))
            canvas.drawRect(card, paint)
        } else {
            // Subtle satin oil / clearcoat lacquer sheen for dark leather / carbon / vinyl / walnut.
            BackdropRenderer.setOpaqueShader(paint, LinearGradient(
                    card.left, card.top, card.right, card.bottom,
                    intArrayOf(
                        IconForegroundPipeline.withAlpha(0xF4F6FA, Math.round(58 * s)),
                        IconForegroundPipeline.withAlpha(0xF4F6FA, 0),
                    ),
                    floatArrayOf(0f, 0.46f),
                    Shader.TileMode.CLAMP))
            canvas.drawRect(card, paint)
        }
        paint.setShader(null)
    }

    @JvmStatic
    private fun drawAlphaPlateShadow(
        canvas: Canvas,
        plateBmp: Bitmap,
        drawRect: RectF,
        strength: Float,
        isDark: Boolean,
    ) {
        val sw = Math.max(1, Math.min(72, plateBmp.width / 4))
        val sh = Math.max(1, Math.min(72, plateBmp.height / 4))
        val small = Bitmap.createScaledBitmap(plateBmp, sw, sh, true)
        try {
            val blur = Math.max(1.6f, sw * 0.048f)
            val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            blurPaint.setMaskFilter(BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL))
            val offset = IntArray(2)
            val mask: Bitmap? = small.extractAlpha(blurPaint, offset)
            if (mask == null) return
            try {
                val sx = drawRect.width() / Math.max(1f, sw.toFloat())
                val sy = drawRect.height() / Math.max(1f, sh.toFloat())
                val dy = drawRect.height() * 0.022f
                val dst = RectF(
                        drawRect.left + offset[0] * sx,
                        drawRect.top + offset[1] * sy + dy,
                        drawRect.left + (offset[0] + mask.width) * sx,
                        drawRect.top + (offset[1] + mask.height) * sy + dy)
                val shPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                val shColor: Int = if (isDark) 0x05070C else 0x262018
                val peak = Math.round(((if (isDark) 156 else 92)) * strength)
                shPaint.setColor(IconForegroundPipeline.withAlpha(shColor, IconForegroundPipeline.limit(peak, 0, 255)))
                canvas.drawBitmap(mask, null, dst, shPaint)
            } finally {
                mask.recycle()
            }
        } finally {
            if (small !== plateBmp) small.recycle()
        }
    }

    @JvmStatic
    private fun darkenPlateBitmap(src: Bitmap, factor: Float): Bitmap? {
        val w = src.width
        val h = src.height
        if (w <= 0 || h <= 0) return null
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        for (i in 0 until px.size) {
            val c = px[i]
            val a = (c ushr 24) and 0xFF
            if (a == 0) continue
            val r = IconForegroundPipeline.limit(Math.round(((c ushr 16) and 0xFF) * factor), 0, 255)
            val g = IconForegroundPipeline.limit(Math.round(((c ushr 8) and 0xFF) * factor), 0, 255)
            val b = IconForegroundPipeline.limit(Math.round((c and 0xFF) * factor), 0, 255)
            px[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    @JvmStatic
    private fun tintPlateBitmap(src: Bitmap, rawDyeColor: Int, strength: Float): Bitmap? {
        val w = src.width
        val h = src.height
        if (w <= 0 || h <= 0) return null
        val hsv = FloatArray(3)
        Color.colorToHSV((rawDyeColor or 0xFF000000.toInt()), hsv)
        if (hsv[0] >= 30f && hsv[0] <= 82f) {
            // Warm amber-gold cap on bright yellow/lime hues so white foregrounds remain crisp.
            hsv[1] = Math.min(0.86f, Math.max(0.62f, hsv[1] * 1.15f))
            hsv[2] = Math.min(0.74f, hsv[2] * 0.78f)
        } else {
            hsv[1] = Math.min(0.74f, Math.max(0.40f, hsv[1] * 0.82f))
            hsv[2] = Math.min(0.92f, Math.max(0.70f, hsv[2] * 0.92f))
        }
        val dye = Color.HSVToColor(hsv)
        val dr = Color.red(dye) / 255f
        val dg = Color.green(dye) / 255f
        val db = Color.blue(dye) / 255f
        val s = Math.min(1f, Math.max(0f, strength))

        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        for (i in 0 until px.size) {
            val c = px[i]
            val a = (c ushr 24) and 0xFF
            if (a == 0) continue
            val r = ((c ushr 16) and 0xFF) / 255f
            val g = ((c ushr 8) and 0xFF) / 255f
            val b = (c and 0xFF) / 255f
            val lum = (0.2126f * r + 0.7152f * g + 0.0722f * b) * 1.02f
            val tr = lum * (0.26f + 0.78f * dr)
            val tg = lum * (0.26f + 0.78f * dg)
            val tb = lum * (0.26f + 0.78f * db)
            val nr = (tr * 0.88f + r * 0.12f * dr) * s + r * (1f - s)
            val ng = (tg * 0.88f + g * 0.12f * dg) * s + g * (1f - s)
            val nb = (tb * 0.88f + b * 0.12f * db) * s + b * (1f - s)
            val ir = IconForegroundPipeline.limit(Math.round(nr * 255f), 0, 255)
            val ig = IconForegroundPipeline.limit(Math.round(ng * 255f), 0, 255)
            val ib = IconForegroundPipeline.limit(Math.round(nb * 255f), 0, 255)
            px[i] = (a shl 24) or (ir shl 16) or (ig shl 8) or ib
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Independent three-layer sandwich top overlay (Layer 3):
     * - 1..4: native-RGBA photorealistic WebP overlays (raindrops / gold_flakes / frost_rim / vintage_film)
     * - 5..8: 0 KB resolution-independent procedural Canvas overlays (resin_dome / gold_frame / postmark / holo_foil)
     * Strictly masked to native alpha silhouette for shaped plates so zero edge bleed ever escapes.
     */
    @JvmStatic
    fun drawTopOverlayEffect(
        canvas: Canvas,
        bounds: RectF,
        card: RectF,
        plate: Path?,
        paint: Paint,
        b: IconBackdrop?,
    ) {
        drawTopOverlayEffect(canvas, bounds, card, plate, paint, b, null, null)
    }

    @JvmStatic
    fun drawTopOverlayEffect(
        canvas: Canvas,
        bounds: RectF,
        card: RectF,
        plate: Path?,
        paint: Paint,
        b: IconBackdrop?,
        fgMaskBmp: Bitmap?,
        fgMaskDest: RectF?,
    ) {
        if (b == null || !b.hasOverlay()) return
        val s = IconForegroundPipeline.limit(b.plateOverlayStrength, 0, 100) / 100f
        if (!b.hasPlate()) {
            if (fgMaskBmp == null || fgMaskBmp.isRecycled() || fgMaskDest == null || fgMaskDest.isEmpty()) return
            val cp = canvas.saveLayer(bounds, null)
            try {
                drawOverlayContent(canvas, fgMaskDest, fgMaskDest, paint, b.plateOverlay, s, b)
                val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                maskPaint.setXfermode(PorterDuffXfermode(PorterDuff.Mode.DST_IN))
                canvas.drawBitmap(fgMaskBmp, null, fgMaskDest, maskPaint)
            } finally {
                paint.setShader(null)
                canvas.restoreToCount(cp)
            }
            return
        }
        val imagePlate = b.isImagePlate()
        val entry: BackdropImageStore.PlateEntry? = if (imagePlate) BackdropImageStore.resolve(b) else null
        val useAlphaMask = imagePlate && !shouldClipImagePlate(b)
                && entry != null && entry.bitmap != null && !entry.bitmap.isRecycled()

        val insetDelta = (b.outerInset - IconBackdrop.DEFAULT_INSET) / 100f *
                Math.min(Math.max(1f, bounds.width()), Math.max(1f, bounds.height()))
        val maskRect = RectF(
                bounds.left + insetDelta,
                bounds.top + insetDelta,
                bounds.right - insetDelta,
                bounds.bottom - insetDelta)

        if (useAlphaMask) {
            val cp = canvas.saveLayer(bounds, null)
            try {
                drawOverlayContent(canvas, maskRect, card, paint, b.plateOverlay, s, b)
                val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                maskPaint.setXfermode(PorterDuffXfermode(PorterDuff.Mode.DST_IN))
                canvas.drawBitmap(entry.bitmap, null, maskRect, maskPaint)
            } finally {
                paint.setShader(null)
                canvas.restoreToCount(cp)
            }
        } else {
            val clipPath: Path?
            if (b.style == IconBackdrop.STYLE_STAMP) {
                clipPath = buildStampPath(card)
            } else if (b.style == IconBackdrop.STYLE_COIN) {
                clipPath = Path()
                clipPath.addCircle(card.centerX(), card.centerY(), Math.min(card.width(), card.height()) * 0.5f, Path.Direction.CW)
            } else {
                clipPath = plate
            }
            if (b.plateOverlay == IconBackdrop.OVERLAY_CRYSTAL_BUBBLE) {
                drawCrystalBubbleOuterShadow(canvas, bounds, card, clipPath!!, s)
            }
            val cp = canvas.save()
            canvas.clipPath(clipPath!!)
            try {
                drawOverlayContent(canvas, card, card, paint, b.plateOverlay, s, b)
            } finally {
                paint.setShader(null)
                canvas.restoreToCount(cp)
            }
        }
    }

    @JvmStatic
    private fun drawOverlayContent(
        canvas: Canvas,
        imgDest: RectF,
        card: RectF,
        paint: Paint,
        overlayId: Int,
        s: Float,
        b: IconBackdrop,
    ) {
        val ovBmp = BackdropImageStore.loadOverlay(overlayId)
        if (ovBmp != null && !ovBmp.isRecycled()) {
            val ovPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            ovPaint.setAlpha(IconForegroundPipeline.limit(Math.round(255 * s), 0, 255))
            canvas.drawBitmap(ovBmp, null, imgDest, ovPaint)
            return
        }
        val cx = card.centerX()
        val cy = card.centerY()
        val half = Math.min(card.width(), card.height()) * 0.5f
        when (overlayId) {
            IconBackdrop.OVERLAY_RESIN_DOME -> drawGlazeShading(canvas, card, paint, s, true, false, false, false, false, false, false, false, false, false)
            IconBackdrop.OVERLAY_GOLD_FRAME -> {
                val pad1 = half * 0.11f
                val pad2 = half * 0.16f
                val rad1 = half * 0.42f
                val rad2 = half * 0.37f
                paint.setShader(null)
                paint.setStyle(Paint.Style.STROKE)
                paint.setStrokeWidth(Math.max(1.6f, half * 0.022f))
                paint.setColor(IconForegroundPipeline.withAlpha(0xF3D58D, Math.round(230 * s)))
                canvas.drawRoundRect(RectF(card.left + pad1, card.top + pad1, card.right - pad1, card.bottom - pad1),
                        rad1, rad1, paint)
                paint.setStrokeWidth(Math.max(1.0f, half * 0.011f))
                paint.setColor(IconForegroundPipeline.withAlpha(0xB8893A, Math.round(190 * s)))
                canvas.drawRoundRect(RectF(card.left + pad2, card.top + pad2, card.right - pad2, card.bottom - pad2),
                        rad2, rad2, paint)
                paint.setStyle(Paint.Style.FILL)
            }
            IconBackdrop.OVERLAY_POSTMARK -> {
                val px = cx + half * 0.46f
                val py = cy - half * 0.40f
                val rOut = half * 0.28f
                val rIn = half * 0.22f
                paint.setShader(null)
                paint.setStyle(Paint.Style.STROKE)
                paint.setStrokeWidth(Math.max(1.4f, half * 0.018f))
                paint.setColor(IconForegroundPipeline.withAlpha(0x803026, Math.round(148 * s)))
                canvas.drawCircle(px, py, rOut, paint)
                paint.setStrokeWidth(Math.max(0.9f, half * 0.010f))
                canvas.drawCircle(px, py, rIn, paint)
                paint.setColor(IconForegroundPipeline.withAlpha(0x803026, Math.round(112 * s)))
                for (row in -1..1) {
                    val dy = row * half * 0.07f
                    val wave = Path()
                    for (k in 0 until 16) {
                        val tx = px - rOut * 1.45f + k * (rOut * 0.095f)
                        val ty = py + dy + Math.sin(k * 0.9).toFloat() * (half * 0.020f)
                        if (k == 0) wave.moveTo(tx, ty)
                        else wave.lineTo(tx, ty)
                    }
                    canvas.drawPath(wave, paint)
                }
                paint.setStyle(Paint.Style.FILL)
            }
            IconBackdrop.OVERLAY_HOLO_FOIL -> {
                paint.setStyle(Paint.Style.FILL)
                BackdropRenderer.setOpaqueShader(paint, LinearGradient(
                        card.left, card.top, card.right, card.bottom,
                        intArrayOf(
                            IconForegroundPipeline.withAlpha(0x38BDF8, Math.round(92 * s)),
                            IconForegroundPipeline.withAlpha(0xA78BFA, Math.round(78 * s)),
                            IconForegroundPipeline.withAlpha(0xF472B6, Math.round(82 * s)),
                            IconForegroundPipeline.withAlpha(0xFDE047, Math.round(68 * s)),
                            IconForegroundPipeline.withAlpha(0x5EEAD4, Math.round(88 * s)),
                        ),
                        floatArrayOf(0f, 0.30f, 0.58f, 0.82f, 1f),
                        Shader.TileMode.CLAMP))
                canvas.drawRect(card, paint)
                BackdropRenderer.setOpaqueShader(paint, LinearGradient(
                        card.left, card.top, card.right, card.bottom,
                        intArrayOf(
                            IconForegroundPipeline.withAlpha(0xFFFFFF, 0),
                            IconForegroundPipeline.withAlpha(0xFFFFFF, Math.round(64 * s)),
                            IconForegroundPipeline.withAlpha(0xFFFFFF, 0),
                        ),
                        floatArrayOf(0.18f, 0.32f, 0.46f),
                        Shader.TileMode.CLAMP))
                canvas.drawRect(card, paint)
                paint.setShader(null)
            }
            IconBackdrop.OVERLAY_CRT_SCANLINES -> {
                val step = Math.max(2.5f, card.height() / 40f)
                paint.setShader(null)
                paint.setStyle(Paint.Style.FILL)
                paint.setColor(IconForegroundPipeline.withAlpha(0x060A10, Math.round(78 * s)))
                var y = card.top
                while (y < card.bottom) {
                    canvas.drawRect(card.left, y, card.right, Math.min(card.bottom, y + step), paint)
                    y += step * 2f
                }
                BackdropRenderer.setOpaqueShader(paint, LinearGradient(
                        card.left, card.top, card.left, card.bottom,
                        intArrayOf(
                            IconForegroundPipeline.withAlpha(0xDCEBFF, Math.round(28 * s)),
                            0x00FFFFFF,
                            IconForegroundPipeline.withAlpha(0x080D16, Math.round(38 * s)),
                        ),
                        floatArrayOf(0f, 0.45f, 1f),
                        Shader.TileMode.CLAMP))
                canvas.drawRect(card, paint)
                paint.setShader(null)
            }
            IconBackdrop.OVERLAY_PAPER_GRAIN -> {
                val grain = getPaperGrainOverlayTile()
                if (grain != null && !grain.isRecycled()) {
                    val gp = Paint(Paint.ANTI_ALIAS_FLAG)
                    gp.setAlpha(IconForegroundPipeline.limit(Math.round(56 * s), 0, 255))
                    val shader = android.graphics.BitmapShader(
                            grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                    gp.setShader(shader)
                    canvas.drawRect(card, gp)
                }
            }
            IconBackdrop.OVERLAY_GLOSS_ARC -> {
                // Classic 2010–2012 top curved glossy specular arc
                val arc = Path()
                val arcTop = card.top - card.height() * 0.28f
                val arcBot = card.top + card.height() * 0.44f
                arc.addOval(RectF(card.left - card.width() * 0.26f, arcTop, card.right + card.width() * 0.26f, arcBot),
                        Path.Direction.CW)
                val cp = canvas.save()
                canvas.clipPath(arc)
                paint.setStyle(Paint.Style.FILL)
                BackdropRenderer.setOpaqueShader(paint, LinearGradient(
                        card.centerX(), card.top, card.centerX(), arcBot,
                        intArrayOf(
                            IconForegroundPipeline.withAlpha(0xFFFFFF, Math.round(126 * s)),
                            IconForegroundPipeline.withAlpha(0xF8FAFC, Math.round(48 * s)),
                            IconForegroundPipeline.withAlpha(0xFFFFFF, Math.round(14 * s)),
                        ),
                        floatArrayOf(0f, 0.62f, 1f),
                        Shader.TileMode.CLAMP))
                canvas.drawRect(card.left, card.top, card.right, arcBot, paint)
                paint.setShader(null)
                canvas.restoreToCount(cp)
            }
            IconBackdrop.OVERLAY_GLASS_RIM -> {
                val pad = Math.max(2f, half * 0.055f)
                val rad = half * 0.44f
                paint.setStyle(Paint.Style.STROKE)
                paint.setStrokeWidth(Math.max(1.6f, half * 0.036f))
                BackdropRenderer.setOpaqueShader(paint, LinearGradient(
                        card.left, card.top, card.right, card.bottom,
                        intArrayOf(
                            IconForegroundPipeline.withAlpha(0xFFFFFF, Math.round(215 * s)),
                            IconForegroundPipeline.withAlpha(0xE2E8F0, Math.round(78 * s)),
                            IconForegroundPipeline.withAlpha(0xCBD5E1, Math.round(165 * s)),
                        ),
                        floatArrayOf(0f, 0.48f, 1f),
                        Shader.TileMode.CLAMP))
                canvas.drawRoundRect(
                        RectF(card.left + pad, card.top + pad, card.right - pad, card.bottom - pad),
                        rad, rad, paint)
                paint.setShader(null)
                paint.setStyle(Paint.Style.FILL)
            }
            IconBackdrop.OVERLAY_VIGNETTE_GLOW -> {
                paint.setStyle(Paint.Style.FILL)
                BackdropRenderer.setOpaqueShader(paint, RadialGradient(
                        cx, cy, half * 1.18f,
                        intArrayOf(
                            IconForegroundPipeline.withAlpha(0xFFFFFF, Math.round(28 * s)),
                            0x00000000,
                            IconForegroundPipeline.withAlpha(0x0B1018, Math.round(128 * s)),
                        ),
                        floatArrayOf(0f, 0.56f, 1f),
                        Shader.TileMode.CLAMP))
                canvas.drawRect(card, paint)
                paint.setShader(null)
            }
            IconBackdrop.OVERLAY_LIQUID_GLASS -> {
                val angle = if (b.hasPlate()) b.lightAngle else IconBackdrop.DEFAULT_LIGHT_ANGLE
                val lv = IconForegroundPipeline.lightVector(angle)
                val cornerPct = if (b.hasPlate() || b.hasCornerClip()) b.corner else 24
                val squircle = if (b.hasPlate() || b.hasCornerClip()) b.squircle else true
                val platePath = BackdropRenderer.buildPlatePath(card, cornerPct, squircle)
                // 1) Directional crystal surface sheen + opposing corner Fresnel caustic blooms
                val cpTop = canvas.save()
                canvas.clipPath(platePath)
                paint.setStyle(Paint.Style.FILL)
                BackdropRenderer.setOpaqueShader(paint, BackdropRenderer.directional(
                        card, angle,
                        intArrayOf(
                            IconForegroundPipeline.withAlpha(0xFFFFFF, Math.round(46 * s)),
                            IconForegroundPipeline.withAlpha(0xF2FAFF, Math.round(16 * s)),
                            0x00FFFFFF,
                            0x00FFFFFF,
                            IconForegroundPipeline.withAlpha(0xF5F8FF, Math.round(22 * s)),
                        ),
                        floatArrayOf(0f, 0.26f, 0.54f, 0.80f, 1f)))
                canvas.drawRect(card, paint)
                BackdropRenderer.setOpaqueShader(paint, RadialGradient(
                        cx + lv[0] * half * 0.88f, cy + lv[1] * half * 0.88f,
                        Math.max(1f, card.width() * 0.62f),
                        intArrayOf(
                            IconForegroundPipeline.withAlpha(0xFFFFFF, Math.round(64 * s)),
                            IconForegroundPipeline.withAlpha(0xE8F6FF, Math.round(20 * s)),
                            0x00FFFFFF,
                        ),
                        floatArrayOf(0f, 0.42f, 1f),
                        Shader.TileMode.CLAMP))
                canvas.drawRect(card, paint)
                BackdropRenderer.setOpaqueShader(paint, RadialGradient(
                        cx - lv[0] * half * 0.88f, cy - lv[1] * half * 0.88f,
                        Math.max(1f, card.width() * 0.48f),
                        intArrayOf(
                            IconForegroundPipeline.withAlpha(0xF5FAFF, Math.round(42 * s)),
                            IconForegroundPipeline.withAlpha(0xEEF2FF, Math.round(12 * s)),
                            0x00FFFFFF,
                        ),
                        floatArrayOf(0f, 0.45f, 1f),
                        Shader.TileMode.CLAMP))
                canvas.drawRect(card, paint)
                canvas.restoreToCount(cpTop)
                // 2) Inverse-specular outer darkened hairline boundary (#0A111E) driven by squircle outward normals
                val darkStroke = Math.max(0.85f, half * 0.013f)
                val darkRect = RectF(card)
                darkRect.inset(darkStroke * 0.5f, darkStroke * 0.5f)
                paint.setStyle(Paint.Style.STROKE)
                paint.setStrokeWidth(darkStroke)
                BackdropRenderer.setOpaqueShader(paint, buildLiquidGlassSweep(cx, cy, cornerPct, squircle, angle) { d ->
                    val absD = Math.abs(d)
                    val a = Math.round((22f + 56f * (1f - Math.pow(absD.toDouble(), 1.4).toFloat())) * s)
                    IconForegroundPipeline.withAlpha(0x0A111E, a)
                })
                canvas.drawPath(BackdropRenderer.buildPlatePath(darkRect, cornerPct, squircle), paint)
                // 3) Kyant0 Ambient dual-bevel inner meniscus catch wrapped tightly around curved corners
                val rimStroke = Math.max(1.3f, half * 0.021f)
                val innerStroke = Math.max(2.0f, half * 0.032f)
                val cpInner = canvas.save()
                canvas.clipPath(platePath)
                val innerRect = RectF(card)
                innerRect.inset(darkStroke + rimStroke + innerStroke * 0.42f, darkStroke + rimStroke + innerStroke * 0.42f)
                paint.setStrokeWidth(innerStroke)
                BackdropRenderer.setOpaqueShader(paint, buildLiquidGlassSweep(cx, cy, cornerPct, squircle, angle) { d ->
                    if (d >= 0f) {
                        val a = Math.round(74f * Math.pow(d.toDouble(), 1.7).toFloat() * s)
                        IconForegroundPipeline.withAlpha(0xF2F9FF, a)
                    } else {
                        val nd = -d
                        if (nd > 0.48f) {
                            val u = (nd - 0.48f) / 0.52f
                            IconForegroundPipeline.withAlpha(0xF4F7FF, Math.round(54f * Math.pow(u.toDouble(), 1.8).toFloat() * s))
                        } else {
                            IconForegroundPipeline.withAlpha(0x0B1526, Math.round(24f * (1f - nd / 0.48f) * s))
                        }
                    }
                })
                canvas.drawPath(BackdropRenderer.buildPlatePath(innerRect, cornerPct, squircle), paint)
                canvas.restoreToCount(cpInner)
                // 4) Kyant0 SDF-normal razor primary specular lip + corner-wrapped chromatic dispersion
                val rimRect = RectF(card)
                rimRect.inset(darkStroke + rimStroke * 0.5f, darkStroke + rimStroke * 0.5f)
                paint.setStrokeWidth(rimStroke)
                BackdropRenderer.setOpaqueShader(paint, buildLiquidGlassSweep(cx, cy, cornerPct, squircle, angle) { d ->
                    if (d >= 0f) {
                        IconForegroundPipeline.withAlpha(0xFFFFFF, Math.round((12f + 243f * Math.pow(d.toDouble(), 2.3).toFloat()) * s))
                    } else {
                        IconForegroundPipeline.withAlpha(0xF4F8FF, Math.round((12f + 230f * Math.pow((-d).toDouble(), 2.6).toFloat()) * s))
                    }
                })
                canvas.drawPath(BackdropRenderer.buildPlatePath(rimRect, cornerPct, squircle), paint)
                val dispOff = Math.max(0.6f, half * 0.012f)
                val dispW = Math.max(0.8f, half * 0.014f)
                val dispRect = RectF(rimRect)
                dispRect.inset(dispOff * 1.2f, dispOff * 1.2f)
                val dispPath = BackdropRenderer.buildPlatePath(dispRect, cornerPct, squircle)
                paint.setStrokeWidth(dispW)
                dispPath.offset(lv[0] * dispOff, lv[1] * dispOff)
                BackdropRenderer.setOpaqueShader(paint, buildLiquidGlassSweep(cx, cy, cornerPct, squircle, angle) { d ->
                    if (d > 0f) IconForegroundPipeline.withAlpha(0x80D8FF, Math.round(46f * Math.pow(d.toDouble(), 2.4).toFloat() * s))
                    else 0x0080D8FF
                })
                canvas.drawPath(dispPath, paint)
                dispPath.offset(-2f * lv[0] * dispOff, -2f * lv[1] * dispOff)
                BackdropRenderer.setOpaqueShader(paint, buildLiquidGlassSweep(cx, cy, cornerPct, squircle, angle) { d ->
                    if (d < 0f) IconForegroundPipeline.withAlpha(0xE2C6FF, Math.round(38f * Math.pow((-d).toDouble(), 2.6).toFloat() * s))
                    else 0x00E2C6FF
                })
                canvas.drawPath(dispPath, paint)
                paint.setShader(null)
                paint.setStyle(Paint.Style.FILL)
            }
            IconBackdrop.OVERLAY_CRYSTAL_BUBBLE -> drawCrystalBubbleOverlay(canvas, card, b, s)
        }
    }

    @JvmStatic
    private fun drawCrystalBubbleOuterShadow(
        canvas: Canvas,
        bounds: RectF,
        card: RectF,
        clipPath: Path,
        s: Float,
    ) {
        val half = Math.min(card.width(), card.height()) * 0.5f
        if (half < 2f || s <= 0.01f) return
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.setStyle(Paint.Style.FILL)
        val cp = canvas.save()
        try {
            canvas.clipRect(bounds)
            canvas.clipOutPath(clipPath)

            // Directional soft cool-gray contact shadow cast toward down-left
            val dirShadow = Path(clipPath)
            dirShadow.offset(-half * 0.052f, half * 0.058f)
            p.setMaskFilter(BlurMaskFilter(Math.max(0.8f, half * 0.058f), BlurMaskFilter.Blur.NORMAL))
            p.setColor(IconForegroundPipeline.withAlpha(0x1E202B, Math.round(145 * s)))
            canvas.drawPath(dirShadow, p)

            // Ultra-subtle ambient halo so the upper-right edge separates gently from white wallpapers
            val ambient = Path(clipPath)
            ambient.offset(0f, half * 0.015f)
            p.setMaskFilter(BlurMaskFilter(Math.max(0.6f, half * 0.045f), BlurMaskFilter.Blur.NORMAL))
            p.setColor(IconForegroundPipeline.withAlpha(0x1E202B, Math.round(28 * s)))
            canvas.drawPath(ambient, p)
        } finally {
            p.setMaskFilter(null)
            canvas.restoreToCount(cp)
        }
    }

    @JvmStatic
    private fun buildInnerShadowPath(
        platePath: Path,
        card: RectF,
        half: Float,
        dx: Float,
        dy: Float,
    ): Path {
        val pad = half * 0.9f
        val path = Path()
        path.fillType = Path.FillType.EVEN_ODD
        path.addRect(card.left - pad, card.top - pad, card.right + pad, card.bottom + pad, Path.Direction.CW)
        val hole = Path(platePath)
        hole.offset(dx, dy)
        path.addPath(hole)
        return path
    }

    @JvmStatic
    private fun drawCrystalBubbleOverlay(
        canvas: Canvas,
        card: RectF,
        b: IconBackdrop,
        s: Float,
    ) {
        val half = Math.min(card.width(), card.height()) * 0.5f
        if (half < 2f || s <= 0.01f) return
        val cx = card.centerX()
        val cy = card.centerY()
        val cornerPct = if (b.hasPlate() || b.hasCornerClip()) b.corner else 29
        val squircle = if (b.hasPlate() || b.hasCornerClip()) b.squircle else true
        val platePath = BackdropRenderer.buildPlatePath(card, cornerPct, squircle)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cp = canvas.save()
        try {
            canvas.clipPath(platePath)

            // 1) Broad silky top-right dome curvature inner shadow (EVEN_ODD hole shifted down-left)
            p.setStyle(Paint.Style.FILL)
            p.setShader(null)
            p.setMaskFilter(BlurMaskFilter(Math.max(0.8f, half * 0.16f), BlurMaskFilter.Blur.NORMAL))
            p.setColor(IconForegroundPipeline.withAlpha(0x363A46, Math.round(98 * s)))
            canvas.drawPath(buildInnerShadowPath(platePath, card, half, -half * 0.055f, half * 0.115f), p)

            // 2) Tight upper-right bevel depth inner shadow
            p.setMaskFilter(BlurMaskFilter(Math.max(0.6f, half * 0.050f), BlurMaskFilter.Blur.NORMAL))
            p.setColor(IconForegroundPipeline.withAlpha(0x2A2E3A, Math.round(88 * s)))
            canvas.drawPath(buildInnerShadowPath(platePath, card, half, -half * 0.025f, half * 0.046f), p)

            // 3) Luminous bottom-left inner white rim glow (total internal reflection)
            p.setMaskFilter(BlurMaskFilter(Math.max(0.6f, half * 0.052f), BlurMaskFilter.Blur.NORMAL))
            p.setColor(IconForegroundPipeline.withAlpha(0xFFFFFF, Math.round(195 * s)))
            canvas.drawPath(buildInnerShadowPath(platePath, card, half, half * 0.052f, -half * 0.062f), p)

            // 4) Single signature crisp Top-Right glossy white crescent
            val specRect = RectF(card)
            specRect.inset(half * 0.080f, half * 0.080f)
            val specPath = BackdropRenderer.buildPlatePath(specRect, cornerPct, squircle)

            p.setStyle(Paint.Style.STROKE)
            p.setStrokeWidth(Math.max(1.5f, half * 0.062f))
            p.setMaskFilter(BlurMaskFilter(Math.max(0.8f, half * 0.028f), BlurMaskFilter.Blur.NORMAL))
            BackdropRenderer.setOpaqueShader(p, SweepGradient(
                cx, cy,
                intArrayOf(
                    0x00FFFFFF,
                    0x00FFFFFF,
                    IconForegroundPipeline.withAlpha(0xFFFFFF, Math.round(135 * s)),
                    IconForegroundPipeline.withAlpha(0xFFFFFF, Math.round(165 * s)),
                    IconForegroundPipeline.withAlpha(0xFFFFFF, Math.round(135 * s)),
                    0x00FFFFFF,
                    0x00FFFFFF,
                ),
                floatArrayOf(0.00f, 0.78f, 0.840f, 0.875f, 0.915f, 0.960f, 1.00f),
            ))
            canvas.drawPath(specPath, p)

            p.setStrokeWidth(Math.max(1.0f, half * 0.032f))
            p.setMaskFilter(BlurMaskFilter(Math.max(0.5f, half * 0.009f), BlurMaskFilter.Blur.NORMAL))
            BackdropRenderer.setOpaqueShader(p, SweepGradient(
                cx, cy,
                intArrayOf(
                    0x00FFFFFF,
                    0x00FFFFFF,
                    IconForegroundPipeline.withAlpha(0xFFFFFF, Math.round(235 * s)),
                    IconForegroundPipeline.withAlpha(0xFFFFFF, Math.round(255 * s)),
                    IconForegroundPipeline.withAlpha(0xFFFFFF, Math.round(235 * s)),
                    0x00FFFFFF,
                    0x00FFFFFF,
                ),
                floatArrayOf(0.00f, 0.805f, 0.850f, 0.878f, 0.908f, 0.945f, 1.00f),
            ))
            canvas.drawPath(specPath, p)

            // 5) Delicate cool-silver hairline glass contour fading to white at bottom-left
            p.setMaskFilter(null)
            val rimHair = RectF(card)
            val hairInset = Math.max(0.5f, half * 0.008f)
            rimHair.inset(hairInset, hairInset)
            p.setStrokeWidth(Math.max(0.8f, half * 0.013f))
            BackdropRenderer.setOpaqueShader(p, LinearGradient(
                card.right, card.top, card.left, card.bottom,
                intArrayOf(
                    IconForegroundPipeline.withAlpha(0x6E7484, Math.round(58 * s)),
                    IconForegroundPipeline.withAlpha(0xFFFFFF, Math.round(140 * s)),
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            ))
            canvas.drawPath(BackdropRenderer.buildPlatePath(rimHair, cornerPct, squircle), p)
        } finally {
            p.setShader(null)
            p.setMaskFilter(null)
            canvas.restoreToCount(cp)
        }
    }

    @JvmStatic
    private fun buildLiquidGlassSweep(
        cx: Float,
        cy: Float,
        cornerPct: Int,
        squircle: Boolean,
        angleDeg: Int,
        colorForDot: (Float) -> Int,
    ): SweepGradient {
        val lv = IconForegroundPipeline.lightVector(angleDeg)
        val lx = lv[0]
        val ly = lv[1]
        val p = when {
            cornerPct >= 48 -> 2.0
            cornerPct <= 0 -> 12.0
            else -> {
                val t = Math.max(0.0, (cornerPct - 18) / 32.0)
                val baseP = 2.95 - t * 0.92
                if (squircle) baseP else baseP + 0.55
            }
        }
        val steps = 64
        val colors = IntArray(steps + 1)
        val positions = FloatArray(steps + 1)
        for (i in 0 until steps) {
            val pos = i.toFloat() / steps
            val theta = 2.0 * Math.PI * pos
            val c = Math.cos(theta)
            val sn = Math.sin(theta)
            val nx = Math.copySign(Math.pow(Math.abs(c), p - 1.0), c).toFloat()
            val ny = Math.copySign(Math.pow(Math.abs(sn), p - 1.0), sn).toFloat()
            val nLen = Math.hypot(nx.toDouble(), ny.toDouble()).toFloat().coerceAtLeast(1e-5f)
            val d = ((nx / nLen) * lx + (ny / nLen) * ly).coerceIn(-1f, 1f)
            colors[i] = colorForDot(d)
            positions[i] = pos
        }
        colors[steps] = colors[0]
        positions[steps] = 1f
        return SweepGradient(cx, cy, colors, positions)
    }

    @Volatile
    private var sPaperGrainTile: Bitmap? = null

    @JvmStatic
    private fun getPaperGrainOverlayTile(): Bitmap? {
        val cached: Bitmap? = sPaperGrainTile
        if (cached != null && !cached.isRecycled()) return cached
        synchronized (StylizedPlateRenderer::class.java) {
            val current = sPaperGrainTile
            if (current != null && !current.isRecycled()) return current
            val sz = 64
            val px = IntArray(sz * sz)
            var seed = 0x51A7F3
            for (i in 0 until px.size) {
                seed = seed * 1664525 + 1013904223
                val v = (seed ushr 24) and 0xFF
                if (v > 140) {
                    val a = (v - 140) / 2
                    px[i] = (a shl 24) or 0xFFFBF0
                } else if (v < 110) {
                    val a = (110 - v) / 3
                    px[i] = (a shl 24) or 0x4A3F32
                } else {
                    px[i] = 0
                }
            }
            sPaperGrainTile = Bitmap.createBitmap(px, sz, sz, Bitmap.Config.ARGB_8888)
            return sPaperGrainTile
        }
    }
}
