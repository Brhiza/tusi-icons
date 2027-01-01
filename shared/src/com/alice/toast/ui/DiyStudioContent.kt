package com.alice.toast

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeOverScroll
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeSwitch
import com.orange.ui.OrangeText

internal enum class GlassPresetGroup(val label: String) {
    FEATURED("精选"),
    GLASS("通透玻璃"),
    MATERIAL("玉瓷材质"),
    CRAFT("器物异形"),
    DARK_SOLID("暗夜纯彩"),
    FRAMELESS("无底"),
}

private val GLASS_FEATURED_SPECS = listOf(
    "default" to "原味默认",
    "glass_crystal_bubble" to "水滴晶玻",
    "clear_original" to "清透原彩",
    "frost_glass" to "乳霜磨砂",
    "liquid_ice" to "液态冰晶",
    "bd_ios_liquid_brand" to "iOS品牌琉璃",
    "bd_ios_liquid_orig" to "iOS原彩液玻",
    "glass_dew_dome" to "露珠穹顶",
    "aurora_glass" to "极光琉璃",
    "smoke_glass" to "烟熏暗玻",
    "obsidian_glow" to "黑曜流光",
    "ceramic_white" to "纯白陶瓷",
    "morandi_ceramic" to "莫兰迪瓷",
    "plate_jade_white" to "冰种白玉",
    "plate_porcelain_blue" to "青花瓷韵",
    "plate_cinnabar_gold" to "朱漆鎏金",
    "plate_leather_gold" to "真皮烫金",
    "plate_carbon_titanium" to "锻碳冷钛",
    "keycap_dark" to "暗黑黑键",
    "bezel_gold" to "精工黑金",
    "plate_wax_seal_gold" to "火漆金印",
)

private val GLASS_TRANSLUCENT_SPECS = listOf(
    "glass_crystal_bubble" to "水滴晶玻",
    "glass_crystal_bubble_clear" to "冰透水枕",
    "clear_original" to "清透原彩",
    "frost_glass" to "乳霜磨砂",
    "liquid_ice" to "液态冰晶",
    "bd_ios_liquid_brand" to "iOS品牌琉璃",
    "bd_ios_liquid_orig" to "iOS原彩液玻",
    "bd_ios_liquid_clear" to "iOS清透浅玻",
    "glass_dew_dome" to "露珠穹顶",
    "glass_dew_clear" to "晨霜露珠",
    "glass_prism_crystal" to "棱镜色散",
    "aurora_glass" to "极光琉璃",
    "dual_peach_cyan" to "桃青流光",
    "ag_frost_glass" to "AG 雾面玻",
    "tinted_brand" to "霓彩琉璃",
    "amber_glass" to "暖珀流金",
    "glass_opal_pearl" to "贝母流光",
    "film_frost" to "日系胶片",
    "ice_prism" to "棱镜冰砖",
)

private val GLASS_MATERIAL_SPECS = listOf(
    "plate_jade_white" to "冰种白玉",
    "plate_jade_gold" to "白玉鎏金",
    "plate_porcelain_blue" to "青花瓷韵",
    "plate_porcelain_color" to "青花原彩",
    "plate_emerald_gold" to "帝王翡翠",
    "plate_lapis_gold" to "青金星辉",
    "plate_rose_quartz_gold" to "粉晶玫金",
    "plate_rose_quartz_color" to "粉晶甜彩",
    "plate_mop_silver" to "螺钿银光",
    "plate_cinnabar_gold" to "朱漆鎏金",
    "plate_brocade_gold" to "红锦绣金",
    "plate_xuan_gold" to "洒金金印",
    "plate_wool_felt" to "羊毛毡贴布",
    "plate_resin_flower" to "干花滴胶",
    "plate_stoneware" to "釉下软陶",
    "plate_leather_gold" to "真皮烫金",
    "plate_carbon_titanium" to "锻碳冷钛",
    "plate_walnut_brass" to "胡桃镶铜",
    "plate_denim_white" to "丹宁白绣",
    "plate_frosted_ice" to "冰晶霜雕",
    "plate_terrazzo" to "意式水磨",
    "plate_bamboo_weave" to "和风竹编",
    "plate_grid_notebook" to "手账方格",
    "plate_kraft_journal" to "牛皮手账",
)

private val GLASS_CRAFT_SPECS = listOf(
    "keycap_dark" to "暗黑黑键",
    "keycap_cream" to "复古奶键",
    "keycap_ice" to "冰透键帽",
    "bezel_gold" to "精工黑金",
    "bezel_titanium" to "冷钛表圈",
    "bezel_rose_gold" to "玫瑰金瓷",
    "coin_medallion" to "滚边银徽",
    "polaroid_frame" to "胶片画框",
    "postage_stamp" to "齿孔邮票",
    "soft_sculpt" to "陶瓷软雕",
    "acrylic_neon" to "导光灯牌",
    "acrylic_full_rim" to "霓虹灯框",
    "plate_wax_seal_gold" to "火漆金印",
    "plate_octagon_jade" to "八角玉雕",
    "plate_cloud_silicone" to "云朵软胶",
    "plate_vintage_ticket" to "复古票根",
    "plate_camera_lens" to "莱卡镜头",
    "plate_biscuit_cocoa" to "黄油曲奇",
    "plate_cat_ear_pink" to "猫耳甜粉",
    "plate_pcb_cyber" to "拆机赛博",
    "plate_anodized_alu" to "精工铝牌",
    "plate_vinyl_record" to "复古黑胶",
    "plate_cd_jewel_case" to "透明光盘盒",
    "plate_y2k_ice_box" to "Y2K透塑盒",
)

private val GLASS_DARK_SOLID_SPECS = listOf(
    "smoke_glass" to "烟熏暗玻",
    "obsidian_glow" to "黑曜流光",
    "obsidian_gold" to "黑曜鎏金",
    "obsidian_white" to "暗夜纯白",
    "glass_liquid_chrome" to "液银流框",
    "brushed_titanium" to "拉丝钛金",
    "liquid_chrome" to "液态铬银",
    "bd_ios_liquid_dark_color" to "iOS暗黑原彩",
    "bd_ios_liquid_dark" to "iOS暗夜清玻",
    "bd_neon_brand_flow" to "暗玻原色流光",
    "bd_neon_aurora" to "暗玻极光紫蓝",
    "ceramic_white" to "纯白陶瓷",
    "morandi_ceramic" to "莫兰迪瓷",
    "pastel_soft" to "柔彩淡雅",
    "vivid_brand" to "全彩渐变",
    "light_mix" to "浅色混搭",
    "monet_plate" to "莫奈雾蓝",
    "sage_plate" to "莫奈鼠尾草",
)

private val GLASS_FRAMELESS_SPECS = listOf(
    "default" to "原味默认",
    "bare_frosted" to "无底霜白",
    "bare_white" to "无底纯白",
    "bare_charcoal" to "无底深炭",
    "bare_neon" to "无底霓虹",
    "bare_monet" to "无底莫奈",
    "bd_ios_liquid_bare" to "无底液态玻",
)

private val CURATED_LINE_SPECS = listOf(
    "default" to "原味默认",
    "line_neon_bare" to "霓虹原彩",
    "line_thin_bare" to "极细彩线",
    "line_tube_bare" to "加粗灯管",
    "line_cyber_flow" to "赛博流光",
    "line_pink_cyan" to "粉青灯管",
    "line_sunset_neon" to "日落霓虹",
    "line_obsidian_neon" to "黑曜霓虹",
    "line_aurora_tube" to "极光灯管",
    "line_obsidian_gold" to "黑曜鎏金",
    "line_carbon_neon" to "碳纤霓虹",
    "line_neon_frame" to "霓虹细框",
    "line_smoke_neon" to "烟熏彩线",
    "line_hyper_white" to "冰蓝液玻",
    "line_ceramic_color" to "陶瓷彩线",
    "line_keycap_neon" to "暗黑键帽",
    "line_pcb_neon" to "拆机霓虹",
    "line_blueprint" to "工程蓝图",
    "line_neon_brick" to "霓虹暗砖",
    "line_oscilloscope" to "示波器屏",
    "line_chalk_slate" to "复古黑板",
)

private val CURATED_STICKER_SPECS = listOf(
    "stk_orig_bare" to "原版白边",
    "stk_holo_bare" to "幻彩镭射",
    "stk_obsidian_bare" to "暗夜黑边",
    "stk_gold_bare" to "鎏金烫边",
    "stk_rose_bare" to "玫瑰金边",
    "stk_cream_bare" to "奶油复古贴",
    "stk_mint_bare" to "薄荷糖边",
    "sticker_grid_notebook" to "手账方格",
    "sticker_cork_board" to "软木公告",
    "sticker_kraft_journal" to "牛皮手账",
    "sticker_suitcase_travel" to "铝箱旅行贴",
    "sticker_suitcase_holo" to "镭射铝箱贴",
    "sticker_chalk_board" to "黑板贴纸",
    "sticker_wool_felt" to "羊毛毡贴",
    "sticker_polaroid" to "拍立得贴纸",
    "sticker_vintage_ticket" to "票根贴纸",
    "sticker_obsidian_holo" to "黑曜镭射贴",
)

private val CURATED_SKETCH_SPECS = listOf(
    "sk_orig_bare" to "原版手绘",
    "sk_watercolor" to "撕边水彩纸",
    "sk_grid" to "手账方格",
    "sk_kraft" to "牛皮手账",
    "sk_ticket" to "复古票根",
    "sk_washi" to "和纸折卡",
    "sk_wool" to "羊毛毡底",
    "sk_cork" to "软木公告",
    "sk_terrazzo" to "意式水磨",
    "sk_polaroid" to "胶片画框",
    "sk_stamp" to "齿孔邮票",
    "sk_grain_bare" to "水彩纸纹",
    "sk_fuji_bare" to "富士手账",
    "sk_matcha_bare" to "奶油抹茶",
)

private val CURATED_DOTMATRIX_SPECS = listOf(
    "default" to "原味默认",
    "dm_lp_neon" to "霓虹彩灯",
    "dm_lp_nothing_red" to "Nothing红白双灯",
    "dm_lp_nothing" to "Nothing白灯",
    "dm_lp_amber" to "经典琥珀灯",
    "dm_lp_green" to "绿磷雷达",
    "dm_lp_ice" to "赛博冰蓝",
    "dm_lp_violet" to "紫电矩阵",
    "dm_lp_gameboy" to "掌机灰壳",
    "dm_panel_rgb" to "LED点阵面板",
    "dm_panel_nothing_red" to "点阵红白双灯",
    "dm_panel_amber" to "点阵琥珀灯",
    "dm_oscilloscope" to "示波器绿磷",
    "dm_mac_bezel" to "1984灰壳",
    "dm_y2k_box" to "Y2K透塑盒",
    "dm_pcb" to "拆机赛博",
)

private val CURATED_MAC84_SPECS = listOf(
    "mac_orig_bare" to "原版像素",
    "mac_cream_bare" to "经典米白",
    "mac_dark_bare" to "反白暗夜",
    "mac_green_bare" to "绿磷终端",
    "mac_amber_bare" to "琥珀终端",
    "mac_gameboy_bare" to "掌机绿屏",
    "mac_bp_bare" to "蓝图制图",
    "mac_sakura_bare" to "樱花像素",
    "mac_ink_bare" to "墨水宣纸",
    "mac_ice_bare" to "冰蓝电子",
    "mac_cyber_bare" to "赛博紫屏",
    "mac_sepia_bare" to "牛皮纸印",
    "mac84_floppy_disk" to "3.5寸软盘",
    "mac84_mac_bezel" to "1984机壳",
    "mac84_tractor_paper" to "打孔连纸",
    "mac84_classic_window" to "经典窗口",
    "mac84_oscilloscope" to "绿磷示波器",
    "mac84_blueprint" to "蓝图像素",
    "mac84_crt_amber" to "琥珀机匣",
    "mac84_keycap_dark" to "暗夜键帽",
)

private val CURATED_CLEARVOXEL_SPECS = listOf(
    "cv_orig_bare" to "原版透块",
    "cv_atomic_purple" to "原子紫壳",
    "cv_ice_blue" to "果冻冰蓝",
    "cv_neon_lime" to "荧光青柠",
    "cv_peach_ice" to "蜜桃冰晶",
    "cv_smoke_crystal" to "烟熏水晶",
    "cv_amber_shell" to "琥珀透壳",
    "cv_mint_glass" to "薄荷玻璃",
    "cv_sakura_clear" to "樱花透明",
    "cv_y2k_box" to "Y2K透塑盒",
    "cv_y2k_box_purple" to "透塑紫壳",
    "cv_pcb_cyber" to "拆机电路",
    "cv_anodized" to "精工铝牌",
    "cv_led_panel" to "LED点阵面板",
    "cv_blueprint" to "工程蓝图",
    "cv_oscilloscope" to "示波器屏",
    "cv_carbon" to "锻造碳纤",
    "cv_cd_case" to "透明光盘盒",
)

private val CURATED_WIN95_SPECS = listOf(
    "w95_orig_bare" to "原版像素",
    "w95_button" to "Win95灰按钮",
    "w95_window" to "Win95蓝条窗",
    "w95_teal" to "Win95青绿桌",
    "w95_cd_case" to "透明光盘盒",
    "w95_floppy" to "3.5寸软盘",
    "w95_classic_win" to "经典窗口",
    "w95_mac_bezel" to "1984机壳",
    "w95_tractor" to "打孔连纸",
    "w95_crt" to "荧光机匣",
    "w95_keycap" to "暗黑黑键",
    "w95_btn_scan" to "灰钮扫描线",
    "w95_teal_scan" to "青桌扫描线",
    "w95_bare_scan" to "无底扫描线",
    "w95_bare_gloss" to "经典高光弧",
    "w95_noir" to "复古黑银",
)

private val CURATED_PLUSH_SPECS = listOf(
    "pl_orig_bare" to "原版毛绒",
    "pl_hoop" to "木质刺绣绷",
    "pl_denim" to "丹宁牛仔",
    "pl_wool" to "羊毛毡底",
    "pl_cork" to "软木公告",
    "pl_bamboo" to "和风竹编",
    "pl_grid" to "手账方格",
    "pl_kraft" to "牛皮手账",
    "pl_washi" to "和纸折卡",
    "pl_cloud" to "云朵软胶",
    "pl_matcha_bare" to "奶油抹茶",
    "pl_morandi_bare" to "莫兰迪柔雾",
)

private val CURATED_ORIGAMI_SPECS = listOf(
    "or_orig_bare" to "原版折纸",
    "or_washi" to "和纸折卡",
    "or_xuan" to "洒金红宣",
    "or_grid" to "手账方格",
    "or_kraft" to "牛皮手账",
    "or_watercolor" to "撕边水彩纸",
    "or_terrazzo" to "意式水磨",
    "or_bamboo" to "和风竹编",
    "or_wool" to "羊毛毡底",
    "or_stamp" to "齿孔邮票",
    "or_grain_bare" to "水彩纸纹",
    "or_film_bare" to "日系胶片",
)

private val CURATED_SOLID_TONE_SPECS = listOf(
    "tone_default" to "原味默认",
    "tone_bright" to "明亮通透",
    "tone_cool" to "冷白清冽",
    "tone_film" to "暖阳胶片",
    "tone_fuji" to "富士负片",
    "tone_kodak" to "柯达金卷",
    "tone_morandi" to "莫兰迪雾",
    "tone_matcha" to "奶油抹茶",
    "tone_autumn" to "暖秋焦糖",
    "tone_soft_warm" to "护眼柔光",
    "tone_bw" to "高反差黑白",
    "tone_gloss_arc" to "经典高光弧",
    "tone_crystal_bubble" to "水滴晶玻",
    "tone_water_droplet" to "露珠穹顶",
    "tone_sun_window" to "暖阳窗棂",
    "tone_opal_pearl" to "贝母流光",
    "tone_liquid_chrome" to "液银流框",
    "tone_emboss" to "立体浮雕",
)

private val SOLID_SIGNATURE_SPECS: Map<String, List<Pair<String, String>>> = mapOf(
    "ios6" to listOf(
        "ios6_dew_dome" to "露珠釉面",
        "ios6_amber_caustic" to "琥珀釉光",
        "ios6_gloss" to "经典镜面",
        "ios6_gloss_rim" to "水晶高光",
        "ios6_warm_gloss" to "暖釉复古",
        "ios6_dome" to "厚滴胶面",
        "ios6_rain" to "雨滴镜面",
    ),
    "liuli" to listOf(
        "ll_dew_dome" to "露珠琉璃",
        "ll_prism" to "棱镜琉璃",
        "ll_rim" to "琉璃细边",
        "ll_holo" to "幻彩琉璃",
        "ll_resin" to "通透滴胶",
        "ll_frost" to "冰霜琉璃",
        "ll_gold" to "金箔琉璃",
        "ll_chrome" to "液态银釉",
    ),
    "spatial" to listOf(
        "sp_dew_dome" to "空间露珠",
        "sp_liquid_chrome" to "液银空间",
        "sp_glass_rim" to "空间玻边",
        "sp_gloss" to "悬浮镜光",
        "sp_vignette" to "景深暗角",
        "sp_frost" to "雾面凝霜",
        "sp_silver" to "钛银浮雕",
    ),
    "kcute" to listOf(
        "kc_opal_pearl" to "贝母奶珠",
        "kc_sun_window" to "暖阳窗光",
        "kc_matcha" to "奶油抹茶",
        "kc_sakura" to "樱花海盐",
        "kc_dome" to "果冻糖衣",
        "kc_morandi" to "软萌雾粉",
        "kc_caramel" to "焦糖奶昔",
    ),
    "blackgold" to listOf(
        "bg_titanium" to "冷钛黑曜",
        "bg_rose" to "曜黑玫瑰金",
        "bg_emerald" to "翡翠古铜",
        "bg_cobalt" to "午夜钴银",
        "bg_cinnabar" to "朱漆鎏金",
        "bg_ivory_rose" to "白玉玫金",
        "bg_porcelain" to "青花蓝瓷",
    ),
    "braun" to listOf(
        "br_stealth" to "暗夜潜行橙",
        "br_moss" to "青苔工业绿",
        "br_leica" to "徕卡赤红",
        "br_silver_orange" to "工业银橙",
        "br_black_gold" to "博朗黑金",
        "br_sky_dot" to "经典冰蓝点",
        "br_salt" to "海盐薄荷壳",
    ),
    "minimal" to listOf(
        "min_ios18_brand" to "iOS18原彩",
        "min_ios18_deep" to "深邃暗曜",
        "min_ios18_ice" to "冰蓝霓光",
        "min_ios18_titan" to "钛银冷光",
        "min_ios18_gold" to "香槟暗金",
        "min_ios18_aurora" to "极光青紫",
        "min_ios18_emerald" to "翡翠暗屏",
    ),
)

internal fun curatedGlassPresetSpecs(group: GlassPresetGroup): List<Pair<String, String>> = when (group) {
    GlassPresetGroup.FEATURED -> GLASS_FEATURED_SPECS
    GlassPresetGroup.GLASS -> GLASS_TRANSLUCENT_SPECS
    GlassPresetGroup.MATERIAL -> GLASS_MATERIAL_SPECS
    GlassPresetGroup.CRAFT -> GLASS_CRAFT_SPECS
    GlassPresetGroup.DARK_SOLID -> GLASS_DARK_SOLID_SPECS
    GlassPresetGroup.FRAMELESS -> GLASS_FRAMELESS_SPECS
}

internal data class DiyPresetEntry(
    val id: String,
    val rawPresetId: String,
    val name: String,
    val backdrop: IconBackdrop,
    val tone: IconTone,
    val darkStage: Boolean,
    val isFilterPreset: Boolean,
)

internal fun curatedPresetSpecsForStyle(styleId: String, hasBackdrop: Boolean): List<Pair<String, String>> {
    val norm = styleId.lowercase()
    if (hasBackdrop) {
        return when (norm) {
            "line" -> CURATED_LINE_SPECS
            "sticker" -> CURATED_STICKER_SPECS
            "sketch" -> CURATED_SKETCH_SPECS
            "dotmatrix" -> CURATED_DOTMATRIX_SPECS
            "mac84" -> CURATED_MAC84_SPECS
            "clearvoxel" -> CURATED_CLEARVOXEL_SPECS
            "win95" -> CURATED_WIN95_SPECS
            "plush" -> CURATED_PLUSH_SPECS
            "origami" -> CURATED_ORIGAMI_SPECS
            else -> GlassPresetGroup.entries
                .flatMap { curatedGlassPresetSpecs(it) }
                .distinctBy { it.first }
        }
    }
    val signature = SOLID_SIGNATURE_SPECS[norm].orEmpty()
    return (signature + CURATED_SOLID_TONE_SPECS).distinctBy { it.first }
}

private fun resolveBackdropPresets(styleId: String, specs: List<Pair<String, String>>): List<DiyPresetEntry> {
    val norm = styleId.lowercase()
    val pool = when (norm) {
        "line" -> LINE_LOOK_PRESETS
        "sticker" -> STICKER_LOOK_PRESETS
        "sketch" -> SKETCH_LOOK_PRESETS
        "dotmatrix" -> DOTMATRIX_LOOK_PRESETS
        "mac84" -> MAC84_LOOK_PRESETS
        "clearvoxel" -> CLEARVOXEL_LOOK_PRESETS
        "win95" -> WIN95_LOOK_PRESETS
        "plush" -> PLUSH_LOOK_PRESETS
        "origami" -> ORIGAMI_LOOK_PRESETS
        else -> GLASS_LOOK_PRESETS + DESIGNER_BACKDROP_PRESETS
    }
    val byId = pool.associateBy { it.id }
    val defaultDark = norm == "line" || norm == "dotmatrix"
    return buildList {
        specs.forEach { (id, label) ->
            if (id == "default") {
                add(
                    DiyPresetEntry(
                        id = "b_default",
                        rawPresetId = "default",
                        name = label,
                        backdrop = IconBackdrop.NONE,
                        tone = IconTone.DEFAULT,
                        darkStage = defaultDark,
                        isFilterPreset = false,
                    ),
                )
            } else {
                byId[id]?.let { p ->
                    add(
                        DiyPresetEntry(
                            id = "b_${p.id}",
                            rawPresetId = p.id,
                            name = label,
                            backdrop = p.backdrop,
                            tone = p.tone,
                            darkStage = p.darkCardStage,
                            isFilterPreset = false,
                        ),
                    )
                }
            }
        }
    }
}

private fun resolveSolidTonePresets(styleId: String, specs: List<Pair<String, String>>): List<DiyPresetEntry> {
    val norm = styleId.lowercase()
    val sigPool = when (norm) {
        "ios6" -> IOS6_TONE_PRESETS
        "liuli" -> LIULI_TONE_PRESETS
        "spatial" -> SPATIAL_TONE_PRESETS
        "kcute" -> KCUTE_TONE_PRESETS
        "blackgold" -> BLACKGOLD_TONE_PRESETS
        "braun" -> BRAUN_TONE_PRESETS
        "minimal" -> MINIMAL_TONE_PRESETS
        else -> emptyList()
    }
    val byId = (sigPool + UNIVERSAL_TONE_PRESETS).associateBy { it.id }
    return buildList {
        specs.forEach { (id, label) ->
            byId[id]?.let { p ->
                val bd = IconBackdrop.NONE.withOverlay(p.overlay, p.overlayStrength)
                add(
                    DiyPresetEntry(
                        id = "t_${p.id}",
                        rawPresetId = p.id,
                        name = label,
                        backdrop = bd,
                        tone = p.tone,
                        darkStage = p.darkCardStage,
                        isFilterPreset = true,
                    ),
                )
            }
        }
    }
}

internal fun curatedPresetsForStyle(
    styleId: String,
    hasBackdrop: Boolean,
    glassGroup: GlassPresetGroup? = null,
): List<DiyPresetEntry> {
    val norm = styleId.lowercase()
    if (hasBackdrop) {
        val specs = if (glassGroup != null && (norm == "glass" || norm == "clear")) {
            curatedGlassPresetSpecs(glassGroup)
        } else {
            curatedPresetSpecsForStyle(styleId, hasBackdrop = true)
        }
        return resolveBackdropPresets(styleId, specs)
    }
    return resolveSolidTonePresets(styleId, curatedPresetSpecsForStyle(styleId, hasBackdrop = false))
}

/**
 * Canonical pack-aware DIY studio shared by `tusi-icons` and `tusi-app`.
 * - Backdrop-capable packs (`hasBackdrop = true`): 3 tabs (`风格预设` | `底板` | `微调`).
 * - Solid packs (`hasBackdrop = false`): 2 tabs (`风格预设` | `微调`).
 * Signature stays backwards-compatible with offline `AppearanceStudioPage` & `SingleIconStudioPage`.
 */
@Composable
internal fun DiyStudioContent(
    styleId: String,
    backdrop: IconBackdrop,
    tone: IconTone,
    renderer: DiySampleRenderer,
    customPlates: List<BackdropImageStore.CustomPlateInfo>,
    onEmit: (IconBackdrop, IconTone) -> Unit,
    modifier: Modifier = Modifier,
    hasBackdrop: Boolean = true,
    startPad: Dp = 0.dp,
    endPad: Dp = 0.dp,
    initialTab: Int = 0,
    onApplyPreset: ((IconBackdrop, IconTone, isFilterPreset: Boolean) -> Unit)? = null,
    unadaptedMask: Boolean? = null,
    onUnadaptedMaskChange: ((Boolean) -> Unit)? = null,
    onPickCustomPlate: () -> Unit = {},
    onDeleteCustomPlate: (String) -> Unit = {},
    favoritePresetIds: Set<String> = emptySet(),
    onToggleFavoritePreset: ((String) -> Unit)? = null,
    savedPresets: List<AppearanceRecipe.SavedPreset> = emptyList(),
    onSelectSavedPreset: ((AppearanceRecipe.SavedPreset) -> Unit)? = null,
    @Suppress("UNUSED_PARAMETER") lockedLayers: Set<Int> = emptySet(),
    @Suppress("UNUSED_PARAMETER") onToggleLockLayer: ((Int) -> Unit)? = null,
    extraColorBottomContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val norm = styleId.lowercase()
    val tabs = remember(hasBackdrop) {
        if (hasBackdrop) listOf("风格预设", "底板", "微调") else listOf("风格预设", "微调")
    }
    var activeTab by remember(initialTab, hasBackdrop) {
        mutableIntStateOf(initialTab.coerceIn(0, tabs.lastIndex))
    }
    val showGlassGroups = hasBackdrop && (norm == "glass" || norm == "clear")
    var activeGlassGroup by remember(norm) { mutableStateOf(GlassPresetGroup.FEATURED) }

    val curatedPresets = remember(styleId, hasBackdrop, showGlassGroups, activeGlassGroup) {
        curatedPresetsForStyle(
            styleId = styleId,
            hasBackdrop = hasBackdrop,
            glassGroup = if (showGlassGroups) activeGlassGroup else null,
        )
    }
    val largeIcons = tone.scale >= LiquidGlassQuickModel.LARGE_ICON_SCALE

    Column(modifier = modifier.fillMaxSize()) {
        OrangeSegmentedTabRow(
            tabs = tabs,
            selectedIndex = activeTab,
            onTabSelected = { activeTab = it },
            accentSelected = true,
            height = 32.dp,
            cornerRadius = 10.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPad, end = endPad, bottom = 7.dp),
        )

        when {
            activeTab == 0 -> DiyCuratedPresetsTab(
                presets = curatedPresets,
                hasBackdrop = hasBackdrop,
                showGlassGroups = showGlassGroups,
                activeGlassGroup = activeGlassGroup,
                onGlassGroupChange = { activeGlassGroup = it },
                backdrop = backdrop,
                tone = tone,
                largeIcons = largeIcons,
                renderer = renderer,
                unadaptedMask = unadaptedMask,
                onUnadaptedMaskChange = onUnadaptedMaskChange,
                favoritePresetIds = favoritePresetIds,
                onToggleFavoritePreset = onToggleFavoritePreset,
                savedPresets = savedPresets,
                onSelectSavedPreset = { saved ->
                    if (onSelectSavedPreset != null) {
                        onSelectSavedPreset(saved)
                    } else {
                        val nextBd = if (hasBackdrop) saved.backdrop
                        else IconBackdrop.NONE.withOverlay(saved.backdrop.plateOverlay, saved.backdrop.plateOverlayStrength)
                        onEmit(nextBd, saved.tone.copy(scale = tone.scale))
                    }
                },
                startPad = startPad,
                endPad = endPad,
                onScaleToggle = { isLarge ->
                    val scale = if (isLarge) LiquidGlassQuickModel.LARGE_ICON_SCALE
                    else LiquidGlassQuickModel.STANDARD_ICON_SCALE
                    onEmit(backdrop, tone.copy(scale = scale))
                },
                onPresetClick = { p ->
                    if (onApplyPreset != null) {
                        onApplyPreset(p.backdrop, p.tone, p.isFilterPreset)
                    } else {
                        val mergedTone = p.tone.copy(scale = tone.scale)
                        val mergedBd = if (hasBackdrop) {
                            p.backdrop
                        } else {
                            IconBackdrop.NONE.withOverlay(p.backdrop.plateOverlay, p.backdrop.plateOverlayStrength)
                        }
                        onEmit(mergedBd, mergedTone)
                    }
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            hasBackdrop && activeTab == 1 -> DiyBackdropTab(
                backdrop = backdrop,
                tone = tone,
                renderer = renderer,
                customPlates = customPlates,
                startPad = startPad,
                endPad = endPad,
                onEmit = onEmit,
                onPickCustomPlate = onPickCustomPlate,
                onDeleteCustomPlate = onDeleteCustomPlate,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            else -> DiyFineTuneTab(
                styleId = styleId,
                hasBackdrop = hasBackdrop,
                backdrop = backdrop,
                tone = tone,
                renderer = renderer,
                startPad = startPad,
                endPad = endPad,
                onEmit = onEmit,
                extraColorBottomContent = extraColorBottomContent,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun DiyCuratedPresetsTab(
    presets: List<DiyPresetEntry>,
    hasBackdrop: Boolean,
    showGlassGroups: Boolean,
    activeGlassGroup: GlassPresetGroup,
    onGlassGroupChange: (GlassPresetGroup) -> Unit,
    backdrop: IconBackdrop,
    tone: IconTone,
    largeIcons: Boolean,
    renderer: DiySampleRenderer,
    unadaptedMask: Boolean?,
    onUnadaptedMaskChange: ((Boolean) -> Unit)?,
    favoritePresetIds: Set<String>,
    onToggleFavoritePreset: ((String) -> Unit)?,
    savedPresets: List<AppearanceRecipe.SavedPreset>,
    onSelectSavedPreset: (AppearanceRecipe.SavedPreset) -> Unit,
    startPad: Dp,
    endPad: Dp,
    onScaleToggle: (Boolean) -> Unit,
    onPresetClick: (DiyPresetEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = OrangeTheme.colors
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 78.dp),
        modifier = modifier.orangeOverScroll(),
        contentPadding = PaddingValues(start = startPad, end = endPad, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(key = "diy_quick_bar", span = { GridItemSpan(maxLineSpan) }) {
            OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OrangeText(
                            text = "大小",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.textSecondary,
                            maxLines = 1,
                        )
                        OrangeSegmentedTabRow(
                            tabs = listOf("标准", "大图"),
                            selectedIndex = if (largeIcons) 1 else 0,
                            onTabSelected = { idx -> onScaleToggle(idx == 1) },
                            accentSelected = false,
                            height = 26.dp,
                            cornerRadius = 8.dp,
                            modifier = Modifier.width(100.dp),
                        )
                    }
                    if (unadaptedMask != null && onUnadaptedMaskChange != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.clickable { onUnadaptedMaskChange(!unadaptedMask) },
                        ) {
                            OrangeText(
                                text = "未适配遮罩",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.textSecondary,
                                maxLines = 1,
                            )
                            OrangeSwitch(
                                checked = unadaptedMask,
                                onCheckedChange = onUnadaptedMaskChange,
                            )
                        }
                    }
                }
            }
        }

        if (showGlassGroups) {
            item(key = "diy_glass_groups", span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    contentPadding = PaddingValues(vertical = 1.dp),
                ) {
                    items(GlassPresetGroup.entries, key = { it.name }) { group ->
                        OrangeChip(
                            label = group.label,
                            selected = activeGlassGroup == group,
                            minHeight = 26.dp,
                            cornerRadius = 8.dp,
                            contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                            onClick = { onGlassGroupChange(group) },
                        )
                    }
                }
            }
        }

        if (savedPresets.isNotEmpty()) {
            items(savedPresets, key = { "saved_${it.id}" }) { saved ->
                val previewBd = if (hasBackdrop) saved.backdrop
                else IconBackdrop.NONE.withOverlay(saved.backdrop.plateOverlay, saved.backdrop.plateOverlayStrength)
                DiyRenderedSampleCard(
                    label = saved.name,
                    selected = saved.matches(backdrop, tone),
                    darkStage = IconBackdrop.needsDarkPreview(saved.backdrop, saved.tone),
                    renderer = renderer,
                    backdrop = previewBd,
                    tone = saved.tone.copy(scale = IconTone.DEFAULT_SCALE),
                    onClick = { onSelectSavedPreset(saved) },
                )
            }
        }

        items(presets, key = { it.id }) { p ->
            val selected = remember(backdrop, tone, p, hasBackdrop) {
                if (p.isFilterPreset) {
                    !backdrop.hasPlate() &&
                        backdrop.plateOverlay == p.backdrop.plateOverlay &&
                        tone.matchesPreset(p.tone)
                } else {
                    p.backdrop.matchesPreset(backdrop) &&
                        p.tone.fgStyle == tone.fgStyle &&
                        p.tone.fgCustomColor == tone.fgCustomColor &&
                        p.tone.colorHarmony == tone.colorHarmony
                }
            }
            DiyRenderedSampleCard(
                label = p.name,
                selected = selected,
                darkStage = p.darkStage,
                renderer = renderer,
                backdrop = p.backdrop,
                tone = p.tone,
                favorite = p.rawPresetId in favoritePresetIds,
                onToggleFavorite = onToggleFavoritePreset?.let { toggle -> { toggle(p.rawPresetId) } },
                onClick = { onPresetClick(p) },
            )
        }
    }
}
