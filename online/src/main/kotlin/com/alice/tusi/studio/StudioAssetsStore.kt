package com.alice.tusi.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.LruCache
import com.alice.tusi.catalog.normalizeStyleId
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap

enum class PlateVisualCategory(val label: String) {
    RECOMMENDED("推荐"),
    RETRO("复古"),
    CRAFT("纸布"),
    MATERIAL("材质"),
    HARDWARE("硬件"),
    SHAPED("异形"),
    JEWEL("玉瓷"),
    FESTIVE("喜庆"),
    ALL("全部"),
}

data class BuiltinPlateSpec(
    val id: String,
    val label: String,
    val category: PlateVisualCategory,
    val defaultDark: Boolean,
)

data class LoadedPlate(
    val bitmap: Bitmap,
    val hasNativeAlpha: Boolean,
)

data class StyleMaskBundle(
    val back: Bitmap,
    val cut: Bitmap?,
    val upon: Bitmap?,
    val scale: Float,
    val innerPad: Float,
)

/**
 * Loads and caches migrated tusi-icons real studio assets:
 * - 53 real-texture WebP backplates (assets/backdrops/)
 * - 10 real optical overlay WebP sheets (assets/overlays/)
 * - 11 per-style 3-layer masks (assets/masks/<style>/)
 * - user-uploaded custom backplates ("custom:<fileName>")
 */
object StudioAssetsStore {
    const val CUSTOM_PREFIX = "custom:"

    val BUILTIN_PLATES: List<BuiltinPlateSpec> = listOf(
        BuiltinPlateSpec("wool_felt", "羊毛毡", PlateVisualCategory.CRAFT, false),
        BuiltinPlateSpec("jade_white", "冰种白玉", PlateVisualCategory.JEWEL, false),
        BuiltinPlateSpec("resin_flower", "干花滴胶", PlateVisualCategory.MATERIAL, false),
        BuiltinPlateSpec("stoneware", "手作软陶", PlateVisualCategory.MATERIAL, false),
        BuiltinPlateSpec("leather_stitch", "缝线真皮", PlateVisualCategory.CRAFT, true),
        BuiltinPlateSpec("forged_carbon", "锻造碳纤", PlateVisualCategory.MATERIAL, true),
        BuiltinPlateSpec("vinyl_record", "复古黑胶", PlateVisualCategory.RETRO, true),
        BuiltinPlateSpec("walnut_wood", "黑胡桃木", PlateVisualCategory.MATERIAL, true),
        BuiltinPlateSpec("cinnabar_lacquer", "朱漆鎏金", PlateVisualCategory.FESTIVE, true),
        BuiltinPlateSpec("crimson_brocade", "红锦刺绣", PlateVisualCategory.FESTIVE, true),
        BuiltinPlateSpec("red_agate", "红玛瑙玉", PlateVisualCategory.FESTIVE, true),
        BuiltinPlateSpec("festive_xuan", "洒金红宣", PlateVisualCategory.FESTIVE, true),
        BuiltinPlateSpec("mother_of_pearl", "螺钿黑漆", PlateVisualCategory.JEWEL, true),
        BuiltinPlateSpec("blue_porcelain", "青花瓷釉", PlateVisualCategory.JEWEL, false),
        BuiltinPlateSpec("emerald_jade", "帝王翡翠", PlateVisualCategory.JEWEL, true),
        BuiltinPlateSpec("lapis_lazuli", "金星青金", PlateVisualCategory.JEWEL, true),
        BuiltinPlateSpec("denim_stitch", "丹宁牛仔", PlateVisualCategory.CRAFT, true),
        BuiltinPlateSpec("frosted_ice", "冰晶霜砖", PlateVisualCategory.JEWEL, false),
        BuiltinPlateSpec("hammered_copper", "锤纹古铜", PlateVisualCategory.MATERIAL, true),
        BuiltinPlateSpec("rose_quartz", "粉晶玉石", PlateVisualCategory.JEWEL, false),
        BuiltinPlateSpec("wax_seal", "火漆蜡封", PlateVisualCategory.SHAPED, true),
        BuiltinPlateSpec("octagon_jade", "八角玉牌", PlateVisualCategory.SHAPED, false),
        BuiltinPlateSpec("cloud_silicone", "云朵软胶", PlateVisualCategory.SHAPED, false),
        BuiltinPlateSpec("vintage_ticket", "复古票根", PlateVisualCategory.RETRO, false),
        BuiltinPlateSpec("transparent_pcb", "透明拆机", PlateVisualCategory.HARDWARE, true),
        BuiltinPlateSpec("camera_lens", "光学镜头", PlateVisualCategory.HARDWARE, true),
        BuiltinPlateSpec("anodized_alu", "阳极铝牌", PlateVisualCategory.HARDWARE, false),
        BuiltinPlateSpec("brick_studs", "积木方砖", PlateVisualCategory.HARDWARE, false),
        BuiltinPlateSpec("butter_biscuit", "黄油曲奇", PlateVisualCategory.SHAPED, false),
        BuiltinPlateSpec("terrazzo_stone", "意式水磨", PlateVisualCategory.MATERIAL, false),
        BuiltinPlateSpec("bamboo_weave", "和风竹编", PlateVisualCategory.CRAFT, false),
        BuiltinPlateSpec("cat_ear_jelly", "猫耳果冻", PlateVisualCategory.SHAPED, false),
        BuiltinPlateSpec("blueprint_grid", "工程蓝图", PlateVisualCategory.HARDWARE, true),
        BuiltinPlateSpec("neon_brick", "霓虹暗砖", PlateVisualCategory.HARDWARE, true),
        BuiltinPlateSpec("chalk_slate", "复古黑板", PlateVisualCategory.MATERIAL, true),
        BuiltinPlateSpec("oscilloscope_crt", "示波器屏", PlateVisualCategory.HARDWARE, true),
        BuiltinPlateSpec("grid_notebook", "手账方格", PlateVisualCategory.CRAFT, false),
        BuiltinPlateSpec("cork_board", "软木公告", PlateVisualCategory.CRAFT, false),
        BuiltinPlateSpec("kraft_journal", "牛皮手账", PlateVisualCategory.CRAFT, false),
        BuiltinPlateSpec("suitcase_ribbed", "铝箱凹凸", PlateVisualCategory.HARDWARE, false),
        BuiltinPlateSpec("floppy_disk", "3.5寸软盘", PlateVisualCategory.RETRO, false),
        BuiltinPlateSpec("mac_bezel", "1984机壳", PlateVisualCategory.RETRO, false),
        BuiltinPlateSpec("tractor_paper", "打孔连纸", PlateVisualCategory.RETRO, false),
        BuiltinPlateSpec("classic_window", "经典窗口", PlateVisualCategory.RETRO, false),
        BuiltinPlateSpec("win95_button", "Win95按钮", PlateVisualCategory.RETRO, false),
        BuiltinPlateSpec("win95_window", "Win95蓝窗", PlateVisualCategory.RETRO, false),
        BuiltinPlateSpec("cd_jewel_case", "透明光盘盒", PlateVisualCategory.RETRO, true),
        BuiltinPlateSpec("led_dot_panel", "LED点阵板", PlateVisualCategory.HARDWARE, true),
        BuiltinPlateSpec("embroidery_hoop", "木质刺绣绷", PlateVisualCategory.CRAFT, false),
        BuiltinPlateSpec("watercolor_paper", "撕边水彩纸", PlateVisualCategory.CRAFT, false),
        BuiltinPlateSpec("washi_frame", "和纸折卡", PlateVisualCategory.CRAFT, false),
        BuiltinPlateSpec("y2k_ice_box", "Y2K透塑盒", PlateVisualCategory.HARDWARE, true),
        BuiltinPlateSpec("win95_teal", "Win95青桌", PlateVisualCategory.RETRO, true),
    )

    private val RECOMMENDED_IDS = listOf(
        "wool_felt", "jade_white", "resin_flower", "forged_carbon",
        "cinnabar_lacquer", "blue_porcelain", "wax_seal", "cloud_silicone",
        "transparent_pcb", "camera_lens", "butter_biscuit", "cat_ear_jelly",
        "floppy_disk", "win95_window", "led_dot_panel", "y2k_ice_box",
    )

    private val SAFE_ASSET_KEY_RE = Regex("^[a-z0-9_]+$")
    private val SAFE_CUSTOM_PLATE_FILE_RE = Regex("^plate_[A-Za-z0-9_-]+\\.png$")
    private val PLATE_BY_ID = BUILTIN_PLATES.associateBy { it.id }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var studioRepoRef: StudioRepository? = null

    private val plateCache = object : LruCache<String, LoadedPlate>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: LoadedPlate): Int = value.bitmap.byteCount
    }
    private val overlayCache = ConcurrentHashMap<StudioPlateOverlay, Bitmap>()
    private val maskCache = ConcurrentHashMap<String, StyleMaskBundle>()
    private val missingMasks = ConcurrentHashMap.newKeySet<String>()

    fun init(context: Context, studioRepo: StudioRepository) {
        appContext = context.applicationContext
        studioRepoRef = studioRepo
    }

    fun platesForCategory(cat: PlateVisualCategory): List<BuiltinPlateSpec> = when (cat) {
        PlateVisualCategory.RECOMMENDED -> RECOMMENDED_IDS.mapNotNull { PLATE_BY_ID[it] }
        PlateVisualCategory.ALL -> BUILTIN_PLATES
        else -> BUILTIN_PLATES.filter { it.category == cat }
    }

    fun plateSpec(id: String): BuiltinPlateSpec? = PLATE_BY_ID[id]

    fun loadBackdrop(plateAssetId: String): LoadedPlate? {
        if (plateAssetId.isBlank()) return null
        plateCache.get(plateAssetId)?.let { if (!it.bitmap.isRecycled) return it }
        val ctx = appContext ?: return null
        val bmp = runCatching {
            if (plateAssetId.startsWith(CUSTOM_PREFIX)) {
                val fileName = plateAssetId.removePrefix(CUSTOM_PREFIX)
                if (!SAFE_CUSTOM_PLATE_FILE_RE.matches(fileName)) return@runCatching null
                val f = studioRepoRef?.localIconFile(fileName) ?: return@runCatching null
                BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                })
            } else {
                if (!SAFE_ASSET_KEY_RE.matches(plateAssetId)) return@runCatching null
                ctx.assets.open("backdrops/$plateAssetId.webp").use { ins ->
                    BitmapFactory.decodeStream(ins, null, BitmapFactory.Options().apply {
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    })
                }
            }
        }.getOrNull() ?: return null
        val loaded = LoadedPlate(bmp, hasNativeAlpha(bmp))
        plateCache.put(plateAssetId, loaded)
        return loaded
    }

    fun loadOverlay(overlay: StudioPlateOverlay): Bitmap? {
        val assetName = overlay.assetName ?: return null
        overlayCache[overlay]?.let { if (!it.isRecycled) return it }
        val ctx = appContext ?: return null
        val bmp = runCatching {
            ctx.assets.open("overlays/$assetName.webp").use { ins ->
                BitmapFactory.decodeStream(ins, null, BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                })
            }
        }.getOrNull() ?: return null
        overlayCache[overlay] = bmp
        return bmp
    }

    private fun loadMaskBundleFromDir(ctx: Context, dirPrefix: String): StyleMaskBundle? {
        var back: Bitmap? = null
        var cut: Bitmap? = null
        var upon: Bitmap? = null
        return try {
            val loadedBack = ctx.assets.open("$dirPrefix/back.png").use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 })
            } ?: return null
            back = loadedBack
            cut = runCatching {
                ctx.assets.open("$dirPrefix/cut.png").use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 })
                }
            }.getOrNull()
            upon = runCatching {
                ctx.assets.open("$dirPrefix/upon.png").use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 })
                }
            }.getOrNull()
            var scale = 0.68f
            var innerPad = 0.16f
            runCatching {
                ctx.assets.open("$dirPrefix/meta.json").use { ins ->
                    val text = ins.readBytes().toString(StandardCharsets.UTF_8)
                    val obj = JSONObject(text)
                    scale = obj.optDouble("scale", 0.68).toFloat().coerceIn(0.45f, 0.92f)
                    innerPad = obj.optDouble("innerPad", 0.16).toFloat().coerceIn(0.04f, 0.30f)
                }
            }
            StyleMaskBundle(loadedBack, cut, upon, scale, innerPad)
        } catch (_: Exception) {
            upon?.takeIf { !it.isRecycled }?.recycle()
            cut?.takeIf { !it.isRecycled }?.recycle()
            back?.takeIf { !it.isRecycled }?.recycle()
            null
        } catch (_: OutOfMemoryError) {
            upon?.takeIf { !it.isRecycled }?.recycle()
            cut?.takeIf { !it.isRecycled }?.recycle()
            back?.takeIf { !it.isRecycled }?.recycle()
            null
        }
    }

    fun loadStyleMask(styleId: String): StyleMaskBundle? {
        val key = when (normalizeStyleId(styleId)) {
            "crystal" -> "ios6"
            else -> normalizeStyleId(styleId)
        }
        if (!SAFE_ASSET_KEY_RE.matches(key)) return null
        if (key in missingMasks) return null
        maskCache[key]?.let { if (!it.back.isRecycled) return it }
        val ctx = appContext ?: return null
        val bundle = loadMaskBundleFromDir(ctx, "masks/$key")
            ?: if (normalizeStyleId(key) == normalizeStyleId(com.alice.toast.Product.STYLE)) {
                loadMaskBundleFromDir(ctx, "mask")
            } else {
                null
            }
        if (bundle == null) {
            missingMasks.add(key)
            return null
        }
        maskCache[key] = bundle
        return bundle
    }

    private fun hasNativeAlpha(bmp: Bitmap): Boolean {
        val w = bmp.width
        val h = bmp.height
        if (w < 8 || h < 8) return false
        val samples = intArrayOf(
            bmp.getPixel(1, 1),
            bmp.getPixel(w - 2, 1),
            bmp.getPixel(1, h - 2),
            bmp.getPixel(w - 2, h - 2),
        )
        return samples.all { Color.alpha(it) < 20 }
    }
}
