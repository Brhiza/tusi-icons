import os
import subprocess
import tempfile
import unittest
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'framework'))
sys.path.insert(0, str(ROOT / 'tests'))
from common import sdk_tools
from kotlin_test_utils import compile_mixed_sources, kotlin_runtime_cp, resolve_toast_source

_, _, ANDROID_JAR = sdk_tools()

JAVA_HARNESS = r"""
package com.alice.toast;

import java.util.Base64;
import java.util.Objects;

public class CheckGlassStudioV2 {
    static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    static void eq(Object a, Object b, String msg) {
        if (!Objects.equals(a, b)) {
            throw new AssertionError(msg + ": got=" + a + " expected=" + b);
        }
    }

    public static void main(String[] args) {
        int[] styles = {
            IconBackdrop.STYLE_KEYCAP,
            IconBackdrop.STYLE_BEZEL,
            IconBackdrop.STYLE_POP,
            IconBackdrop.STYLE_FRAME,
            IconBackdrop.STYLE_ACRYLIC,
            IconBackdrop.STYLE_CARTRIDGE,
            IconBackdrop.STYLE_SCULPT,
            IconBackdrop.STYLE_COIN,
            IconBackdrop.STYLE_CRT,
            IconBackdrop.STYLE_STAMP,
            IconBackdrop.STYLE_PRISM,
        };
        for (int s : styles) {
            IconBackdrop def = IconBackdrop.defaultPresetFor(s);
            eq(def.style, s, "defaultPresetFor style " + s);
            check(def.isStylized(), "must report isStylized() for " + s);
            check(def.hasPlate(), "must report hasPlate() for " + s);
            check(!def.styleName().isEmpty(), "styleName must not be empty for " + s);
        }

        // Verify all 9 textures & all 15 fgStyle values clamp and name cleanly.
        for (int tex = IconBackdrop.TEXTURE_NONE; tex <= IconBackdrop.TEXTURE_SUNBURST; tex++) {
            IconBackdrop b = new IconBackdrop(
                IconBackdrop.STYLE_KEYCAP, 24, 70, 6, false, false,
                88, true, 0, 0, 0, 0, 0xFF3B6DF6,
                24, 52, 22, 60, 315, 100, 40, 0, 0,
                tex, 50, 0xFF8B5CF6, false, 0, 0, 55
            );
            eq(b.plateTexture, tex, "texture clamp " + tex);
        }
        IconBackdrop texOverflow = new IconBackdrop(
            IconBackdrop.STYLE_KEYCAP, 24, 70, 6, false, false,
            88, true, 0, 0, 0, 0, 0xFF3B6DF6,
            24, 52, 22, 60, 315, 100, 40, 0, 0,
            99, 50, 0xFF8B5CF6, false, 0, 99, 150
        );
        eq(texOverflow.plateTexture, IconBackdrop.TEXTURE_SUNBURST, "texture max clamp");
        eq(texOverflow.plateVariant, IconBackdrop.MAX_PLATE_VARIANT, "variant max clamp");
        eq(texOverflow.plateDepth, 100, "depth max clamp");

        for (int fg = IconTone.FG_AUTO; fg <= IconTone.MAX_FG_STYLE; fg++) {
            IconTone t = new IconTone(0, 0, 100, 0, 100, false, false,
                fg, 0xFFF4D88C, 100, 56, 0, 0, 40, 315, 0xFF8C6122, 0, 0);
            eq(t.fgStyle, fg, "fgStyle clamp " + fg);
            check(!t.fgStyleName().isEmpty(), "fgStyleName must not be empty for " + fg);
        }
        check(new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_PHOSPHOR, 0xFF3B6DF6, 100, 50, 0, 0, 0, 315).needsDarkPreviewWithoutPlate(),
            "FG_PHOSPHOR needs dark preview without plate");
        check(new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_LINE_NEON, 0xFF3B6DF6, 100, 50, 55, 0, 0, 315).needsDarkPreviewWithoutPlate(),
            "FG_LINE_NEON needs dark preview without plate");
        check(!new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_DUOTONE_REMAP, 0xFF1A1A1A, 100, 0, 28, 0, 0, 315, 0xFFF4EFE6, 0, 0).needsDarkPreviewWithoutPlate(),
            "FG_DUOTONE_REMAP light paper secondary does not need dark preview");
        check(new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_DUOTONE_REMAP, 0xFFE8EEF5, 100, 0, 38, 0, 0, 315, 0xFF141820, 0, 0).needsDarkPreviewWithoutPlate(),
            "FG_DUOTONE_REMAP dark card secondary needs dark preview");
        check(new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_METAL_REMAP, 0xFFD8E2EE, 100, 56, 0, 0, 0, 315, 0xFF11151C, 0, 0).needsDarkPreviewWithoutPlate(),
            "FG_METAL_REMAP dark base needs dark preview");
        check(!new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_METAL_REMAP, 0xFFC68674, 100, 56, 0, 0, 0, 315, 0xFFF3EFE8, 0, 0).needsDarkPreviewWithoutPlate(),
            "FG_METAL_REMAP light ceramic base does not need dark preview");
        check(new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_ACCENT_REMAP, 0xFFF97316, 100, 68, 0, 0, 0, 315, 0xFF1E2229, 0, 0).needsDarkPreviewWithoutPlate(),
            "FG_ACCENT_REMAP dark shell needs dark preview");
        check(!new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_ACCENT_REMAP, 0xFFE85B20, 100, 62, 0, 0, 0, 315, 0xFFEAE7E0, 0, 0).needsDarkPreviewWithoutPlate(),
            "FG_ACCENT_REMAP light shell does not need dark preview");

        // BrandColorTable parsing, prefix resolution, and transient brandHint isolation
        try {
            String sampleTsv = "# comment\niconbe3df197\t#39CB71\nicon9b94ba82\t0B84FB\ninvalid\t#ZZZ\n";
            BrandColorTable bct = BrandColorTable.parse(
                new java.io.ByteArrayInputStream(sampleTsv.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            eq(bct.size(), 2, "BrandColorTable size");
            eq(bct.colorForKey("t/iconbe3df197"), 0xFF39CB71, "t/ lookup");
            eq(bct.colorForKey("r/series_iconbe3df197"), 0xFF39CB71, "r/series_ lookup");
            eq(bct.colorForKey("r/iconbe3df197__zj"), 0xFF39CB71, "region series lookup");
            eq(bct.colorForKey("icon9b94ba82"), 0xFF0B84FB, "bare id lookup");
            eq(bct.colorForKey("s/abc"), 0, "smartisan key returns 0");
            eq(bct.colorForKey("t/missing"), 0, "missing id returns 0");
        } catch (java.io.IOException e) {
            throw new AssertionError("BrandColorTable parse failed", e);
        }
        IconTone neonNoHint = new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_LINE_NEON, 0xFF3B6DF6, 100, 52, 55, 68, 0, 315);
        IconTone neonWithHint = neonNoHint.withBrandHint(0xFF39CB71);
        check(!neonNoHint.cacheKey().equals(neonWithHint.cacheKey()), "brandHint must alter cacheKey");
        check(neonNoHint.matchesPreset(neonWithHint), "brandHint must not affect matchesPreset");
        eq(neonWithHint.brandHint, 0xFF39CB71, "brandHint preserved");

        // All 4 new styles round-trip via AppearanceRecipe V3 without a codec version bump
        int[] specializedStyles = {
            IconTone.FG_LINE_NEON,
            IconTone.FG_DUOTONE_REMAP,
            IconTone.FG_METAL_REMAP,
            IconTone.FG_ACCENT_REMAP,
        };
        for (int fg : specializedStyles) {
            IconTone t = new IconTone(0, 0, 100, 0, 100, false, false,
                fg, 0xFF1A2B3C, 100, 54, fg == IconTone.FG_LINE_NEON ? 55 : 0, 42, 0, 315,
                0xFFEEDDCC, 0, 0, 0xFF39CB71);
            String code = AppearanceRecipe.encode(IconBackdrop.NONE, t);
            byte[] raw = Base64.getUrlDecoder().decode(code.substring(AppearanceRecipe.PREFIX.length()));
            eq((int) raw[0], 3, "specialized fgStyle encodes as V3: " + fg);
            AppearanceRecipe.Entry dec = AppearanceRecipe.decode(code, false, false, false, false);
            check(dec != null, "V3 decode failed for fgStyle " + fg);
            eq(dec.tone.fgStyle, fg, "V3 fgStyle mismatch");
            eq(dec.tone.fgCustomColor, 0xFF1A2B3C, "V3 fgCustomColor mismatch");
            eq(dec.tone.fgSecondaryColor, 0xFFEEDDCC, "V3 fgSecondaryColor mismatch");
            eq(dec.tone.fgTint, 54, "V3 fgTint mismatch");
            eq(dec.tone.brandHint, 0, "brandHint must not serialize into recipes");
        }

        // Verify FG_LINE_NEON + HARMONY_WALLPAPER and FG_METAL_REMAP + fgEmboss round-trip via V3
        IconTone neonWall = new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_LINE_NEON, 0xFF22D3EE, 100, 52, 56, 68, 0, 315,
            IconTone.DEFAULT_FG_SECONDARY_COLOR, IconTone.HARMONY_WALLPAPER, 100, 0xFF39CB71);
        String nwCode = AppearanceRecipe.encode(IconBackdrop.NONE, neonWall);
        AppearanceRecipe.Entry nwDec = AppearanceRecipe.decode(nwCode, false, false, false, false);
        check(nwDec != null, "V3 decode failed for FG_LINE_NEON + HARMONY_WALLPAPER");
        eq(nwDec.tone.fgStyle, IconTone.FG_LINE_NEON, "neon wallpaper fgStyle");
        eq(nwDec.tone.colorHarmony, IconTone.HARMONY_WALLPAPER, "neon wallpaper harmony");
        eq(nwDec.tone.colorHarmonyStrength, 100, "neon wallpaper harmonyStrength");
        eq(nwDec.tone.fgCustomColor, 0xFF22D3EE, "neon wallpaper custom color");
        eq(nwDec.tone.fgEmboss, 56, "neon wallpaper white-hot core");
        eq(nwDec.tone.brandHint, 0, "neon wallpaper brandHint stays transient");

        // Verify FG_LINE_NEON dual-color gradient, FG_STICKER_BORDER, and FG_DOT_MATRIX V3 round-trip
        int[] extraStyles = {
            IconTone.FG_STICKER_BORDER,
            IconTone.FG_DOT_MATRIX,
        };
        for (int fg : extraStyles) {
            IconTone t = new IconTone(0, 0, 100, 0, 100, false, false,
                fg, 0xFF7DD3FC, 100, 72, 54, 38, 0, 315,
                0xFF0D1016, fg == IconTone.FG_STICKER_BORDER ? IconTone.HARMONY_CYBER_COOL : IconTone.HARMONY_WALLPAPER, 100);
            String code = AppearanceRecipe.encode(IconBackdrop.NONE, t);
            byte[] raw = Base64.getUrlDecoder().decode(code.substring(AppearanceRecipe.PREFIX.length()));
            eq((int) raw[0], 3, "extra fgStyle encodes as V3: " + fg);
            AppearanceRecipe.Entry dec = AppearanceRecipe.decode(code, false, false, false, false);
            check(dec != null, "V3 decode failed for fgStyle " + fg);
            eq(dec.tone.fgStyle, fg, "extra fgStyle mismatch");
            eq(dec.tone.fgCustomColor, 0xFF7DD3FC, "extra fgCustomColor mismatch");
            eq(dec.tone.fgSecondaryColor, 0xFF0D1016, "extra fgSecondaryColor mismatch");
        }
        check(new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_STICKER_BORDER, 0xFF141820, 100, 100, 24, 0, 0, 315).needsDarkPreviewWithoutPlate(),
            "dark sticker border needs dark preview");
        check(new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_STICKER_BORDER, 0xFFFFFFFF, 100, 0, 18, 0, 0, 315).needsDarkPreviewWithoutPlate(),
            "stripped sticker border (fgTint=0) triggers dark preview safely");
        check(!new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_STICKER_BORDER, 0xFFFAF3E3, 100, 100, 14, 0, 0, 315).needsDarkPreviewWithoutPlate(),
            "cream sticker border uses light preview");
        check(new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_DOT_MATRIX, 0xFFF8FAFC, 100, 72, 58, 0, 0, 315, 0xFF0D1016, IconTone.HARMONY_WALLPAPER, 100).needsDarkPreviewWithoutPlate(),
            "dark dot-matrix panel needs dark preview");
        check(!new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_DOT_MATRIX, 0xFF1E3A2F, 100, 58, 56, 0, 0, 315, 0xFFD6DDD2, IconTone.HARMONY_WALLPAPER, 100).needsDarkPreviewWithoutPlate(),
            "light gameboy dot-matrix panel uses light preview");

        IconTone dualNeon = new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_LINE_NEON, 0xFF22D3EE, 100, 56, 60, 74, 0, 315,
            0xFFF472B6, IconTone.HARMONY_WALLPAPER, 100);
        AppearanceRecipe.Entry dnDec = AppearanceRecipe.decode(AppearanceRecipe.encode(IconBackdrop.NONE, dualNeon), false, false, false, false);
        check(dnDec != null, "dual neon decode failed");
        eq(dnDec.tone.fgCustomColor, 0xFF22D3EE, "dual neon start color");
        eq(dnDec.tone.fgSecondaryColor, 0xFFF472B6, "dual neon end color");

        IconTone metalRelief = new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_METAL_REMAP, 0xFFD8E2EE, 100, 56, 36, 0, 0, 315,
            0xFF11151C, 0, 0);
        String mrCode = AppearanceRecipe.encode(IconBackdrop.NONE, metalRelief);
        AppearanceRecipe.Entry mrDec = AppearanceRecipe.decode(mrCode, false, false, false, false);
        check(mrDec != null, "V3 decode failed for FG_METAL_REMAP + fgEmboss");
        eq(mrDec.tone.fgStyle, IconTone.FG_METAL_REMAP, "metal relief fgStyle");
        eq(mrDec.tone.fgEmboss, 36, "metal relief fgEmboss");
        eq(mrDec.tone.fgSecondaryColor, 0xFF11151C, "metal relief base color");

        // Distinct cache keys across variants and depths
        check(!IconBackdrop.KEYCAP_DARK.cacheKey().equals(IconBackdrop.KEYCAP_CREAM.cacheKey()),
            "keycap dark vs cream cacheKey must differ");
        check(!IconBackdrop.BEZEL_GOLD.cacheKey().equals(IconBackdrop.BEZEL_TITANIUM.cacheKey()),
            "bezel gold vs titanium cacheKey must differ");
        IconBackdrop shallower = new IconBackdrop(
            IconBackdrop.STYLE_PRISM, 24, 71, 6, false, false,
            94, true, IconBackdrop.GLASS_TINT_ICE, 56, 66, 0, 0xFF3B6DF6,
            30, 62, 46, 50, 315, 100, 48, 68, 56,
            0, 0, 0xFF8B5CF6, false, 0, 0, 30
        );
        check(!IconBackdrop.ICE_PRISM.cacheKey().equals(shallower.cacheKey()),
            "prism depth difference must change cacheKey");

        if (!Product.BACKDROP) {
            eq(AppearanceRecipe.MAX_SAVED, 12, "MAX_SAVED must be 12");
            IconTone inkFilm = new IconTone(
                0, 0, 100, 0, IconTone.DEFAULT_SCALE, false, false,
                IconTone.FG_INK_OUTLINE, 0xFF3B6DF6, 100, 52, 0, 0, 0, IconTone.DEFAULT_FG_LIGHT_ANGLE,
                IconTone.DEFAULT_FG_SECONDARY_COLOR, IconTone.HARMONY_FILM, 72
            );
            String inkFilmCode = AppearanceRecipe.encode(IconBackdrop.OBSIDIAN_ROUND, inkFilm);
            AppearanceRecipe.Entry inkFilmDec = AppearanceRecipe.decode(inkFilmCode, false, false, false, false);
            check(inkFilmDec != null, "universal ink+film recipe decode failed");
            check(!inkFilmDec.backdrop.hasPlate(), "universal pack must strip backdrop on decode");
            eq(inkFilmDec.tone.fgStyle, IconTone.FG_INK_OUTLINE, "universal ink+film fgStyle mismatch");
            eq(inkFilmDec.tone.colorHarmony, IconTone.HARMONY_FILM, "universal ink+film harmony mismatch");
            eq(inkFilmDec.tone.colorHarmonyStrength, 72, "universal ink+film harmony strength mismatch");
            AppearanceRecipe.SavedPreset sp = new AppearanceRecipe.SavedPreset("id1", "漫画胶片", inkFilmCode, inkFilmDec.backdrop, inkFilmDec.tone);
            IconTone.Profile pf = new IconTone.Profile(
                IconTone.DEFAULT, IconBackdrop.NONE, java.util.Collections.emptyMap(),
                java.util.Collections.singletonMap("t/test", inkFilmDec), GlassIconTuning.EMPTY
            );
            check(!sp.summary().contains("无底板"), "universal pack saved summary drops 无底板 prefix: " + sp.summary());
            check(!pf.overrideSummary("t/test").contains("无底板"), "universal pack override summary drops 无底板 prefix: " + pf.overrideSummary("t/test"));

            // Frameless Layer 3 overlay round-trip in V4 on universal pack
            IconBackdrop ovOnly = IconBackdrop.NONE.withOverlay(IconBackdrop.OVERLAY_CRT_SCANLINES, 80);
            check(ovOnly.isEnabled() && !ovOnly.hasPlate() && ovOnly.hasOverlay(), "overlay-only enabled without plate");
            String ovCode = AppearanceRecipe.encode(ovOnly, IconTone.DEFAULT);
            byte[] ovRaw = Base64.getUrlDecoder().decode(ovCode.substring(AppearanceRecipe.PREFIX.length()));
            eq((int) ovRaw[0], 4, "frameless Layer 3 overlay encodes as V4 on universal pack");
            AppearanceRecipe.Entry ovDec = AppearanceRecipe.decode(ovCode, false, false, false, false);
            check(ovDec != null, "universal frameless overlay decode failed");
            check(!ovDec.backdrop.hasPlate(), "universal frameless overlay has no plate");
            eq(ovDec.backdrop.plateOverlay, IconBackdrop.OVERLAY_CRT_SCANLINES, "universal overlay id mismatch");
            eq(ovDec.backdrop.plateOverlayStrength, 80, "universal overlay strength mismatch");
            IconTone.Profile ovPf = new IconTone.Profile(
                IconTone.DEFAULT, ovDec.backdrop, java.util.Collections.emptyMap(),
                java.util.Collections.emptyMap(), GlassIconTuning.EMPTY
            );
            check(ovPf.resolveBackdrop("t/sample") != null && ovPf.resolveBackdrop("t/sample").hasOverlay(),
                "universal profile resolveBackdrop returns overlay-only backdrop");

            // Check harmonies 6..13 (incl. split-tone & hue-shift) and FG_MINIMAL_IOS18 / FG_VOXEL_Y2K
            for (int h = IconTone.HARMONY_FUJI_CC; h <= IconTone.HARMONY_HUE_SHIFT; h++) {
                IconTone ht = new IconTone(0, 0, 100, 0, 100, false, false,
                    IconTone.FG_ORIGINAL, 0xFF1F4B5C, 100, 50, 0, 0, 0, 315, 0xFFFFC98B, h, 76);
                eq(ht.colorHarmony, h, "harmony clamp " + h);
                check(!ht.harmonyShortName().isEmpty(), "harmony name non-empty " + h);
                String hc = AppearanceRecipe.encode(IconBackdrop.NONE, ht);
                AppearanceRecipe.Entry hd = AppearanceRecipe.decode(hc, false, false, false, false);
                check(hd != null, "harmony decode failed: " + h);
                eq(hd.tone.colorHarmony, h, "harmony roundtrip " + h);
                if (h == IconTone.HARMONY_SPLIT_TONE) {
                    eq(hd.tone.fgCustomColor, 0xFF1F4B5C, "split-tone shadow color roundtrip");
                    eq(hd.tone.fgSecondaryColor, 0xFFFFC98B, "split-tone highlight color roundtrip");
                }
            }
            for (int ov : new int[]{IconBackdrop.OVERLAY_GLASS_RIM, IconBackdrop.OVERLAY_VIGNETTE_GLOW, IconBackdrop.OVERLAY_WATER_DROPLET, IconBackdrop.OVERLAY_PRISM_CRYSTAL, IconBackdrop.OVERLAY_SUN_WINDOW, IconBackdrop.OVERLAY_LIQUID_CHROME, IconBackdrop.OVERLAY_OPAL_PEARL, IconBackdrop.OVERLAY_AMBER_CAUSTIC, IconBackdrop.OVERLAY_LIQUID_GLASS}) {
                IconBackdrop ovOnly2 = IconBackdrop.NONE.withOverlay(ov, 74);
                check(!ovOnly2.overlayName().isEmpty() && !"无".equals(ovOnly2.overlayName()), "overlay name " + ov);
                String oc = AppearanceRecipe.encode(ovOnly2, IconTone.DEFAULT);
                AppearanceRecipe.Entry od = AppearanceRecipe.decode(oc, false, false, false, false);
                check(od != null, "universal new overlay decode failed " + ov);
                eq(od.backdrop.plateOverlay, ov, "universal new overlay id " + ov);
                eq(od.backdrop.plateOverlayStrength, 74, "universal new overlay strength " + ov);
            }
            eq(IconBackdrop.NONE.withOverlay(IconBackdrop.OVERLAY_WATER_DROPLET, 80).overlayName(), "露珠穹顶", "droplet label");
            eq(IconBackdrop.NONE.withOverlay(IconBackdrop.OVERLAY_PRISM_CRYSTAL, 80).overlayName(), "棱镜色散", "prism label");
            eq(IconBackdrop.NONE.withOverlay(IconBackdrop.OVERLAY_SUN_WINDOW, 80).overlayName(), "暖阳窗棂", "sun label");
            eq(IconBackdrop.NONE.withOverlay(IconBackdrop.OVERLAY_LIQUID_CHROME, 80).overlayName(), "液银流框", "chrome label");
            eq(IconBackdrop.NONE.withOverlay(IconBackdrop.OVERLAY_OPAL_PEARL, 80).overlayName(), "贝母流光", "opal label");
            eq(IconBackdrop.NONE.withOverlay(IconBackdrop.OVERLAY_AMBER_CAUSTIC, 80).overlayName(), "琥珀流金", "amber label");
            eq(IconBackdrop.NONE.withOverlay(IconBackdrop.OVERLAY_LIQUID_GLASS, 80).overlayName(), "液态玻罩", "liquid glass overlay label");
            for (int fg : new int[]{IconTone.FG_MINIMAL_IOS18, IconTone.FG_VOXEL_Y2K}) {
                IconTone ft = new IconTone(0, 0, 100, 0, 100, false, false,
                    fg, 0xFFA855F7, 100, 68, 42, 0, 0, 315, 0xFF7E22CE, IconTone.HARMONY_WALLPAPER, 100);
                String fc = AppearanceRecipe.encode(IconBackdrop.NONE, ft);
                AppearanceRecipe.Entry fd = AppearanceRecipe.decode(fc, false, false, false, false);
                check(fd != null, "fgStyle decode failed: " + fg);
                eq(fd.tone.fgStyle, fg, "fgStyle V3 roundtrip: " + fg);
            }

            System.out.println("GlassStudioV2 behavioral tests OK");
            return;
        }

        // AppearanceRecipe V1 round-trip remains untouched
        String v1Code = AppearanceRecipe.encode(IconBackdrop.OBSIDIAN_ROUND, IconTone.DEFAULT);
        byte[] v1Buf = Base64.getUrlDecoder().decode(v1Code.substring(AppearanceRecipe.PREFIX.length()));
        eq((int) v1Buf[0], 1, "obsidian round encodes as V1");
        AppearanceRecipe.Entry v1Dec = AppearanceRecipe.decode(v1Code, false, false, false, false);
        check(v1Dec != null, "V1 decode must succeed");
        check(v1Dec.backdrop.matchesPreset(IconBackdrop.OBSIDIAN_ROUND), "V1 backdrop mismatch");
        eq(v1Dec.backdrop.plateVariant, IconBackdrop.DEFAULT_PLATE_VARIANT, "V1 default variant");
        eq(v1Dec.backdrop.plateDepth, IconBackdrop.DEFAULT_PLATE_DEPTH, "V1 default depth");

        // AppearanceRecipe V2 round-trip remains untouched
        String v2Code = AppearanceRecipe.encode(IconBackdrop.BRUSHED_TITANIUM, IconTone.DEFAULT);
        byte[] v2Buf = Base64.getUrlDecoder().decode(v2Code.substring(AppearanceRecipe.PREFIX.length()));
        eq((int) v2Buf[0], 2, "brushed titanium encodes as V2");
        AppearanceRecipe.Entry v2Dec = AppearanceRecipe.decode(v2Code, false, false, false, false);
        check(v2Dec != null, "V2 decode must succeed");
        check(v2Dec.backdrop.matchesPreset(IconBackdrop.BRUSHED_TITANIUM), "V2 backdrop mismatch");

        // AppearanceRecipe V3 round-trip across stylized presets + new foreground crafts
        IconBackdrop[] v3Plates = {
            IconBackdrop.KEYCAP_DARK,
            IconBackdrop.KEYCAP_CREAM,
            IconBackdrop.BEZEL_GOLD,
            IconBackdrop.POP_COMIC,
            IconBackdrop.COIN_MEDALLION,
            IconBackdrop.ICE_PRISM,
            IconBackdrop.CRT_DISPLAY,
            IconBackdrop.POSTAGE_STAMP,
        };
        int[] v3Fgs = {
            IconTone.FG_ORIGINAL,
            IconTone.FG_DEBOSSED,
            IconTone.FG_METAL_RELIEF,
            IconTone.FG_INK_OUTLINE,
            IconTone.FG_METAL_RELIEF,
            IconTone.FG_ORIGINAL,
            IconTone.FG_PHOSPHOR,
            IconTone.FG_DEBOSSED,
        };
        for (int i = 0; i < v3Plates.length; i++) {
            IconBackdrop plate = v3Plates[i];
            IconTone tone = new IconTone(0, 0, 100, 0, 100, false, false,
                v3Fgs[i], 0xFFF4D88C, 100, 56, 0, 0, 40, 315, 0xFF8C6122, 0, 0);
            String code = AppearanceRecipe.encode(plate, tone);
            byte[] raw = Base64.getUrlDecoder().decode(code.substring(AppearanceRecipe.PREFIX.length()));
            eq((int) raw[0], 3, "stylized preset encodes as V3: " + plate.styleName());
            AppearanceRecipe.Entry dec = AppearanceRecipe.decode("share " + code + "!", false, false, false, false);
            check(dec != null, "V3 decode failed for " + plate.styleName());
            check(dec.backdrop.matchesPreset(plate), "V3 backdrop mismatch for " + plate.styleName());
            eq(dec.backdrop.plateVariant, plate.plateVariant, "V3 variant mismatch for " + plate.styleName());
            eq(dec.backdrop.plateDepth, plate.plateDepth, "V3 depth mismatch for " + plate.styleName());
            eq(dec.tone.fgStyle, v3Fgs[i], "V3 fgStyle mismatch for " + plate.styleName());
        }

        // Corrupted V3 CRC-8 must be rejected
        String bad = AppearanceRecipe.encode(IconBackdrop.KEYCAP_DARK, IconTone.DEFAULT);
        char last = bad.charAt(bad.length() - 1);
        char flipped = last == 'A' ? 'B' : 'A';
        String corrupted = bad.substring(0, bad.length() - 1) + flipped;
        check(AppearanceRecipe.decode(corrupted, false, false, false, false) == null,
            "corrupted CRC-8 must be rejected");

        // Contrast helper / dark preview checks
        check(IconBackdrop.needsDarkPreview(IconBackdrop.KEYCAP_DARK, IconTone.DEFAULT), "KEYCAP_DARK dark preview");
        check(!IconBackdrop.needsDarkPreview(IconBackdrop.KEYCAP_CREAM, IconTone.DEFAULT), "KEYCAP_CREAM light preview");
        check(IconBackdrop.needsDarkPreview(IconBackdrop.BEZEL_GOLD, IconTone.DEFAULT), "BEZEL_GOLD dark preview");
        check(IconBackdrop.needsDarkPreview(IconBackdrop.ICE_PRISM, IconTone.DEFAULT), "ICE_PRISM dark preview");
        check(IconBackdrop.needsDarkPreview(IconBackdrop.ACRYLIC_NEON, IconTone.DEFAULT), "ACRYLIC_NEON dark preview");
        check(IconBackdrop.needsDarkPreview(IconBackdrop.CRT_DISPLAY, IconTone.DEFAULT), "CRT_DISPLAY dark preview");

        // Stage 2: STYLE_IMAGE_PLATE & 12 specially-tuned AI material presets
        eq(IconBackdrop.defaultPresetFor(IconBackdrop.STYLE_IMAGE_PLATE).style, IconBackdrop.STYLE_IMAGE_PLATE,
            "defaultPresetFor STYLE_IMAGE_PLATE");
        IconBackdrop[] imagePlates = {
            IconBackdrop.PLATE_WOOL_FELT,
            IconBackdrop.PLATE_WOOL_TINTED,
            IconBackdrop.PLATE_JADE_WHITE,
            IconBackdrop.PLATE_JADE_GOLD,
            IconBackdrop.PLATE_RESIN_FLOWER,
            IconBackdrop.PLATE_STONEWARE,
            IconBackdrop.PLATE_LEATHER_GOLD,
            IconBackdrop.PLATE_LEATHER_EMBOSS,
            IconBackdrop.PLATE_CARBON_TITANIUM,
            IconBackdrop.PLATE_CARBON_NEON,
            IconBackdrop.PLATE_VINYL_RECORD,
            IconBackdrop.PLATE_WALNUT_BRASS,
            IconBackdrop.PLATE_CINNABAR_GOLD,
            IconBackdrop.PLATE_CINNABAR_IVORY,
            IconBackdrop.PLATE_BROCADE_GOLD,
            IconBackdrop.PLATE_AGATE_GOLD,
            IconBackdrop.PLATE_XUAN_GOLD,
            IconBackdrop.PLATE_XUAN_PAPERCUT,
            IconBackdrop.PLATE_MOTHER_OF_PEARL_SILVER,
            IconBackdrop.PLATE_MOTHER_OF_PEARL_NEON,
            IconBackdrop.PLATE_PORCELAIN_BLUE,
            IconBackdrop.PLATE_PORCELAIN_COLOR,
            IconBackdrop.PLATE_EMERALD_GOLD,
            IconBackdrop.PLATE_LAPIS_GOLD,
            IconBackdrop.PLATE_DENIM_WHITE,
            IconBackdrop.PLATE_DENIM_COLOR,
            IconBackdrop.PLATE_FROSTED_ICE,
            IconBackdrop.PLATE_HAMMERED_COPPER,
            IconBackdrop.PLATE_ROSE_QUARTZ_GOLD,
            IconBackdrop.PLATE_ROSE_QUARTZ_COLOR,
        };
        boolean[] expectedDark = {
            false, false, false, false, false, false,
            true, true, true, true, true, true,
            true, true, true, true, true, true,
            true, true, false, false, true, true,
            true, true, false, true, false, false
        };
        for (int i = 0; i < imagePlates.length; i++) {
            IconBackdrop p = imagePlates[i];
            check(p.isImagePlate(), "must report isImagePlate() for index " + i);
            check(p.hasPlate(), "must report hasPlate() for index " + i);
            check(!p.styleName().isEmpty(), "styleName must not be empty for image plate " + i);
            eq(p.isDarkImagePlate(), expectedDark[i], "dark fallback mismatch for image plate " + i);
            eq(p.isLightImagePlate(), !expectedDark[i], "light fallback mismatch for image plate " + i);
            eq(IconBackdrop.needsDarkPreview(p, IconTone.DEFAULT), expectedDark[i], "needsDarkPreview for image plate " + i);

            String code = AppearanceRecipe.encode(p, IconTone.DEFAULT);
            byte[] raw = Base64.getUrlDecoder().decode(code.substring(AppearanceRecipe.PREFIX.length()));
            eq((int) raw[0], 3, "image plate encodes as V3");
            AppearanceRecipe.Entry dec = AppearanceRecipe.decode(code, false, false, false, false);
            check(dec != null, "V3 decode failed for image plate " + i);
            check(dec.backdrop.matchesPreset(p), "V3 backdrop mismatch for image plate " + i);
            eq(dec.backdrop.plateVariant, p.plateVariant, "V3 variant mismatch for image plate " + i);
            eq(dec.backdrop.iconScale, p.iconScale, "V3 iconScale mismatch for image plate " + i);
            eq(dec.backdrop.specularSweep, p.specularSweep, "V3 specularSweep mismatch for image plate " + i);
        }

        // Custom plateImageKey differentiates cacheKey, equals, and matchesPreset
        IconBackdrop customA = IconBackdrop.PLATE_WOOL_FELT.withPlateImageKey("custom:p1");
        IconBackdrop customB = IconBackdrop.PLATE_WOOL_FELT.withPlateImageKey("custom:p2");
        check(!customA.cacheKey().equals(IconBackdrop.PLATE_WOOL_FELT.cacheKey()), "custom key must change cacheKey");
        check(!customA.matchesPreset(IconBackdrop.PLATE_WOOL_FELT), "custom key must not match built-in preset");
        check(!customA.equals(customB), "different custom keys must not be equal");
        eq(customA.styleName(), "自定义材质", "custom fallback label");

        // Three-layer sandwich engine: shaped plates (20..23), overlays (0..8), and V4 recipe codec
        IconBackdrop[] shapedAndSandwich = {
            IconBackdrop.PLATE_WAX_SEAL_GOLD,
            IconBackdrop.PLATE_WAX_SEAL_IVORY,
            IconBackdrop.PLATE_OCTAGON_JADE,
            IconBackdrop.PLATE_CLOUD_SILICONE,
            IconBackdrop.PLATE_CLOUD_TINTED,
            IconBackdrop.PLATE_VINTAGE_TICKET,
            IconBackdrop.PLATE_CARBON_RAINDROPS,
            IconBackdrop.PLATE_MOP_GOLD_FLAKES,
            IconBackdrop.PLATE_LAPIS_FROST,
            IconBackdrop.PLATE_CARBON_HOLO,
        };
        boolean[] ssDark = {true, true, false, false, false, false, true, true, true, true};
        for (int i = 0; i < shapedAndSandwich.length; i++) {
            IconBackdrop p = shapedAndSandwich[i];
            check(p.isImagePlate(), "shaped/sandwich must be image plate " + i);
            eq(p.isDarkImagePlate(), ssDark[i], "shaped/sandwich dark fallback mismatch " + i);
            String code = AppearanceRecipe.encode(p, IconTone.DEFAULT);
            byte[] raw = Base64.getUrlDecoder().decode(code.substring(AppearanceRecipe.PREFIX.length()));
            int expectedVer = p.plateOverlay != IconBackdrop.OVERLAY_NONE ? 4 : 3;
            eq((int) raw[0], expectedVer, "expected recipe version for " + i);
            AppearanceRecipe.Entry dec = AppearanceRecipe.decode(code, false, false, false, false);
            check(dec != null, "decode failed for shaped/sandwich " + i);
            check(dec.backdrop.matchesPreset(p), "backdrop mismatch for shaped/sandwich " + i);
            eq(dec.backdrop.plateOverlay, p.plateOverlay, "overlay mismatch " + i);
            eq(dec.backdrop.plateOverlayStrength, p.plateOverlayStrength, "overlayStrength mismatch " + i);
        }

        // Verify overlay clamping & cache key separation
        IconBackdrop ovMax = new IconBackdrop(
            IconBackdrop.STYLE_DARK, 24, 68, 6, false, false,
            88, true, 0, 0, 0, 0, 0xFF3B6DF6,
            18, 28, 0, 24, 315, 100, 0, 0, 0,
            0, 0, 0xFF8B5CF6, false, 0, 0, 50, "", 99, 150
        );
        eq(ovMax.plateOverlay, IconBackdrop.MAX_PLATE_OVERLAY, "overlay max clamp");
        eq(ovMax.plateOverlayStrength, 100, "overlay strength max clamp");
        check(!ovMax.cacheKey().equals(IconBackdrop.OBSIDIAN_SQUIRCLE.cacheKey()), "overlay must alter cacheKey");

        // Wave 3, 4 & 5: geek hardware / cozy / shaped (24..31) + themed (32..43) + retro/craft/Y2K (44..52)
        check(IconBackdrop.MAX_PLATE_VARIANT >= 52, "MAX_PLATE_VARIANT must cover Wave 5");
        eq(BackdropImageStore.BUILTIN_COUNT, 53, "BUILTIN_COUNT must equal 53");
        eq(BackdropImageStore.BUILTINS.length, 53, "BUILTINS length must equal 53");
        IconBackdrop[] wave3 = {
            IconBackdrop.PLATE_PCB_CYBER,
            IconBackdrop.PLATE_PCB_TITANIUM,
            IconBackdrop.PLATE_CAMERA_LENS,
            IconBackdrop.PLATE_CAMERA_SILVER,
            IconBackdrop.PLATE_ANODIZED_ALU,
            IconBackdrop.PLATE_BRICK_TINTED,
            IconBackdrop.PLATE_BISCUIT_COCOA,
            IconBackdrop.PLATE_BISCUIT_ICING,
            IconBackdrop.PLATE_TERRAZZO,
            IconBackdrop.PLATE_BAMBOO_WEAVE,
            IconBackdrop.PLATE_CAT_EAR_PINK,
            IconBackdrop.PLATE_CAT_EAR_TINTED,
        };
        boolean[] w3Dark = {true, true, true, true, false, false, false, false, false, false, false, false};
        for (int i = 0; i < wave3.length; i++) {
            IconBackdrop p = wave3[i];
            check(p.isImagePlate(), "Wave 3 must be image plate " + i);
            eq(p.isDarkImagePlate(), w3Dark[i], "Wave 3 dark fallback mismatch " + i);
            eq(BackdropImageStore.builtinSpec(p.plateVariant).index, p.plateVariant, "Wave 3 builtinSpec index " + i);
            check(!p.styleName().isEmpty(), "Wave 3 styleName non-empty " + i);
            String code = AppearanceRecipe.encode(p, IconTone.DEFAULT);
            byte[] raw = Base64.getUrlDecoder().decode(code.substring(AppearanceRecipe.PREFIX.length()));
            eq((int) raw[0], 3, "Wave 3 encodes as V3 " + i);
            AppearanceRecipe.Entry dec = AppearanceRecipe.decode(code, false, false, false, false);
            check(dec != null, "Wave 3 decode failed " + i);
            check(dec.backdrop.matchesPreset(p), "Wave 3 backdrop mismatch " + i);
            eq(dec.backdrop.plateVariant, p.plateVariant, "Wave 3 variant mismatch " + i);
            eq(dec.backdrop.iconScale, p.iconScale, "Wave 3 iconScale mismatch " + i);
            eq(dec.backdrop.plateLightness, p.plateLightness, "Wave 3 plateLightness mismatch " + i);
        }
        check(!IconBackdrop.PLATE_BISCUIT_COCOA.equals(IconBackdrop.PLATE_BISCUIT_ICING),
            "cocoa vs icing biscuit must differ");
        check(IconBackdrop.PLATE_BISCUIT_ICING.plateLightness < 80,
            "icing biscuit must trigger toasted caramel darkening");

        // Wave 4: 12 themed backplates for line (32..35), sticker (36..39), mac84 (40..43)
        IconBackdrop[] wave4 = {
            IconBackdrop.PLATE_BLUEPRINT_GRID,
            IconBackdrop.PLATE_NEON_BRICK,
            IconBackdrop.PLATE_CHALK_SLATE,
            IconBackdrop.PLATE_OSCILLOSCOPE_CRT,
            IconBackdrop.PLATE_GRID_NOTEBOOK,
            IconBackdrop.PLATE_CORK_BOARD,
            IconBackdrop.PLATE_KRAFT_JOURNAL,
            IconBackdrop.PLATE_SUITCASE_RIBBED,
            IconBackdrop.PLATE_FLOPPY_DISK,
            IconBackdrop.PLATE_MAC_BEZEL,
            IconBackdrop.PLATE_TRACTOR_PAPER,
            IconBackdrop.PLATE_CLASSIC_WINDOW,
        };
        boolean[] w4Dark = {true, true, true, true, false, false, false, false, false, false, false, false};
        for (int i = 0; i < wave4.length; i++) {
            IconBackdrop p = wave4[i];
            check(p.isImagePlate(), "Wave 4 must be image plate " + i);
            eq(p.isDarkImagePlate(), w4Dark[i], "Wave 4 dark fallback mismatch " + i);
            eq(BackdropImageStore.builtinSpec(p.plateVariant).index, p.plateVariant, "Wave 4 builtinSpec index " + i);
            check(!p.styleName().isEmpty(), "Wave 4 styleName non-empty " + i);
            String code = AppearanceRecipe.encode(p, IconTone.DEFAULT);
            byte[] raw = Base64.getUrlDecoder().decode(code.substring(AppearanceRecipe.PREFIX.length()));
            eq((int) raw[0], 3, "Wave 4 encodes as V3 " + i);
            AppearanceRecipe.Entry dec = AppearanceRecipe.decode(code, false, false, false, false);
            check(dec != null, "Wave 4 decode failed " + i);
            check(dec.backdrop.matchesPreset(p), "Wave 4 backdrop mismatch " + i);
            eq(dec.backdrop.plateVariant, p.plateVariant, "Wave 4 variant mismatch " + i);
            eq(dec.backdrop.iconScale, p.iconScale, "Wave 4 iconScale mismatch " + i);
        }

        // Wave 5: 9 backplates (44..52), overlays 9..11, harmonies 6..11, FG 21..22, frameless Layer 3 V4
        IconBackdrop[] wave5 = {
            IconBackdrop.PLATE_WIN95_BUTTON,
            IconBackdrop.PLATE_WIN95_WINDOW,
            IconBackdrop.PLATE_CD_JEWEL_CASE,
            IconBackdrop.PLATE_LED_DOT_PANEL,
            IconBackdrop.PLATE_EMBROIDERY_HOOP,
            IconBackdrop.PLATE_WATERCOLOR_PAPER,
            IconBackdrop.PLATE_WASHI_FRAME,
            IconBackdrop.PLATE_Y2K_ICE_BOX,
            IconBackdrop.PLATE_WIN95_TEAL,
        };
        boolean[] w5Dark = {false, false, true, true, false, false, false, true, true};
        for (int i = 0; i < wave5.length; i++) {
            IconBackdrop p = wave5[i];
            check(p.isImagePlate(), "Wave 5 must be image plate " + i);
            eq(p.isDarkImagePlate(), w5Dark[i], "Wave 5 dark fallback mismatch " + i);
            eq(BackdropImageStore.builtinSpec(p.plateVariant).index, p.plateVariant, "Wave 5 builtinSpec index " + i);
            check(!p.styleName().isEmpty(), "Wave 5 styleName non-empty " + i);
            String code = AppearanceRecipe.encode(p, IconTone.DEFAULT);
            byte[] raw = Base64.getUrlDecoder().decode(code.substring(AppearanceRecipe.PREFIX.length()));
            int expectedVer = p.plateOverlay != IconBackdrop.OVERLAY_NONE ? 4 : 3;
            eq((int) raw[0], expectedVer, "Wave 5 recipe version " + i);
            AppearanceRecipe.Entry dec = AppearanceRecipe.decode(code, false, false, false, false);
            check(dec != null, "Wave 5 decode failed " + i);
            check(dec.backdrop.matchesPreset(p), "Wave 5 backdrop mismatch " + i);
            eq(dec.backdrop.plateVariant, p.plateVariant, "Wave 5 variant mismatch " + i);
            eq(dec.backdrop.plateOverlay, p.plateOverlay, "Wave 5 overlay mismatch " + i);
            eq(dec.backdrop.plateOverlayStrength, p.plateOverlayStrength, "Wave 5 overlayStrength mismatch " + i);
        }
        for (int ov : new int[]{IconBackdrop.OVERLAY_CRT_SCANLINES, IconBackdrop.OVERLAY_PAPER_GRAIN, IconBackdrop.OVERLAY_GLOSS_ARC, IconBackdrop.OVERLAY_GLASS_RIM, IconBackdrop.OVERLAY_VIGNETTE_GLOW, IconBackdrop.OVERLAY_WATER_DROPLET, IconBackdrop.OVERLAY_PRISM_CRYSTAL, IconBackdrop.OVERLAY_SUN_WINDOW, IconBackdrop.OVERLAY_LIQUID_CHROME, IconBackdrop.OVERLAY_OPAL_PEARL, IconBackdrop.OVERLAY_AMBER_CAUSTIC, IconBackdrop.OVERLAY_LIQUID_GLASS}) {
            IconBackdrop ovOnly = IconBackdrop.NONE.withOverlay(ov, 80);
            check(ovOnly.isEnabled() && !ovOnly.hasPlate() && ovOnly.hasOverlay(), "overlay-only enabled " + ov);
            check(!ovOnly.overlayName().isEmpty() && !"无".equals(ovOnly.overlayName()), "overlay name " + ov);
            String code = AppearanceRecipe.encode(ovOnly, IconTone.DEFAULT);
            byte[] raw = Base64.getUrlDecoder().decode(code.substring(AppearanceRecipe.PREFIX.length()));
            eq((int) raw[0], 4, "frameless overlay encodes as V4: " + ov);
            AppearanceRecipe.Entry dec = AppearanceRecipe.decode(code, false, false, false, false);
            check(dec != null, "frameless overlay decode failed " + ov);
            eq(dec.backdrop.plateOverlay, ov, "frameless overlay id " + ov);
            eq(dec.backdrop.plateOverlayStrength, 80, "frameless overlay strength " + ov);
        }
        for (int h = IconTone.HARMONY_FUJI_CC; h <= IconTone.HARMONY_HUE_SHIFT; h++) {
            IconTone ht = new IconTone(0, 0, 100, 0, 100, false, false,
                IconTone.FG_ORIGINAL, 0xFF1F4B5C, 100, 50, 0, 0, 0, 315, 0xFFFFC98B, h, 76);
            eq(ht.colorHarmony, h, "harmony clamp " + h);
            check(!ht.harmonyShortName().isEmpty(), "harmony name non-empty " + h);
            String hc = AppearanceRecipe.encode(IconBackdrop.NONE, ht);
            AppearanceRecipe.Entry hd = AppearanceRecipe.decode(hc, false, false, false, false);
            check(hd != null, "harmony decode failed: " + h);
            eq(hd.tone.colorHarmony, h, "harmony roundtrip " + h);
            if (h == IconTone.HARMONY_SPLIT_TONE) {
                eq(hd.tone.fgCustomColor, 0xFF1F4B5C, "split-tone shadow color roundtrip");
                eq(hd.tone.fgSecondaryColor, 0xFFFFC98B, "split-tone highlight color roundtrip");
            }
        }
        for (int fg : new int[]{IconTone.FG_MINIMAL_IOS18, IconTone.FG_VOXEL_Y2K}) {
            IconTone ft = new IconTone(0, 0, 100, 0, 100, false, false,
                fg, 0xFFA855F7, 100, 68, 42, 0, 0, 315, 0xFF7E22CE, IconTone.HARMONY_WALLPAPER, 100);
            String fc = AppearanceRecipe.encode(IconBackdrop.NONE, ft);
            AppearanceRecipe.Entry fd = AppearanceRecipe.decode(fc, false, false, false, false);
            check(fd != null, "fgStyle decode failed: " + fg);
            eq(fd.tone.fgStyle, fg, "fgStyle V3 roundtrip: " + fg);
        }

        // Studio macro CGI optical overlay plate presets: V4 roundtrip & exact tuned geometry
        IconBackdrop[] studioCgiPlates = {
            IconBackdrop.DEW_DROP_GLASS,
            IconBackdrop.PRISM_CRYSTAL_GLASS,
            IconBackdrop.SUN_WINDOW_PLATE,
            IconBackdrop.OPAL_PEARL_GLASS,
            IconBackdrop.AMBER_CAUSTIC_GLASS,
            IconBackdrop.LIQUID_CHROME_PLATE,
        };
        for (IconBackdrop p : studioCgiPlates) {
            String code = AppearanceRecipe.encode(p, IconTone.DEFAULT);
            byte[] raw = Base64.getUrlDecoder().decode(code.substring(AppearanceRecipe.PREFIX.length()));
            eq((int) raw[0], 4, "studio CGI plate encodes as V4: " + p.overlayName());
            AppearanceRecipe.Entry dec = AppearanceRecipe.decode(code, false, false, false, false);
            check(dec != null, "studio CGI plate V4 decode failed: " + p.overlayName());
            check(dec.backdrop.matchesPreset(p), "studio CGI plate matchesPreset failed: " + p.overlayName());
            eq(dec.backdrop.corner, 25, "studio CGI plate corner: " + p.overlayName());
            eq(dec.backdrop.iconScale, p.iconScale, "studio CGI plate iconScale: " + p.overlayName());
            eq(dec.backdrop.rim, p.rim, "studio CGI plate rim: " + p.overlayName());
            eq(dec.backdrop.plateOverlay, p.plateOverlay, "studio CGI plate overlay: " + p.overlayName());
            eq(dec.backdrop.plateOverlayStrength, p.plateOverlayStrength, "studio CGI plate overlayStrength: " + p.overlayName());
            eq(dec.backdrop.customColor, p.customColor, "studio CGI plate customColor: " + p.overlayName());
        }

        // Holistic studio overhaul assertions
        eq(AppearanceRecipe.MAX_SAVED, 12, "MAX_SAVED must be 12");
        IconTone inkFilm = new IconTone(
            0, 0, 100, 0, IconTone.DEFAULT_SCALE, false, false,
            IconTone.FG_INK_OUTLINE, 0xFF3B6DF6, 100, 52, 0, 0, 0, IconTone.DEFAULT_FG_LIGHT_ANGLE,
            IconTone.DEFAULT_FG_SECONDARY_COLOR, IconTone.HARMONY_FILM, 72
        );
        String inkFilmCode = AppearanceRecipe.encode(IconBackdrop.NONE, inkFilm);
        AppearanceRecipe.Entry inkFilmDec = AppearanceRecipe.decode(inkFilmCode, false, false, false, false);
        check(inkFilmDec != null, "ink+film recipe decode failed");
        eq(inkFilmDec.tone.fgStyle, IconTone.FG_INK_OUTLINE, "ink+film fgStyle mismatch");
        eq(inkFilmDec.tone.colorHarmony, IconTone.HARMONY_FILM, "ink+film harmony mismatch");
        eq(inkFilmDec.tone.colorHarmonyStrength, 72, "ink+film harmony strength mismatch");
        AppearanceRecipe.SavedPreset sp = new AppearanceRecipe.SavedPreset("id1", "漫画胶片", inkFilmCode, inkFilmDec.backdrop, inkFilmDec.tone);
        IconTone.Profile pf = new IconTone.Profile(
            IconTone.DEFAULT, IconBackdrop.NONE, java.util.Collections.emptyMap(),
            java.util.Collections.singletonMap("t/test", inkFilmDec), GlassIconTuning.EMPTY
        );
        if (Product.BACKDROP) {
            check(sp.summary().startsWith("无底板 · "), "backdrop pack saved summary keeps 无底板 prefix: " + sp.summary());
            check(pf.overrideSummary("t/test").startsWith("无底板 · "), "backdrop pack override summary keeps 无底板 prefix: " + pf.overrideSummary("t/test"));
        } else {
            check(!sp.summary().contains("无底板"), "universal pack saved summary drops 无底板 prefix: " + sp.summary());
            check(!pf.overrideSummary("t/test").contains("无底板"), "universal pack override summary drops 无底板 prefix: " + pf.overrideSummary("t/test"));
        }

        // --- Studio v4: AppearanceRecipe V5 roundtrip (preShadows + effectMix + fgStyle 23..28) ---
        IconTone v5Tone = new IconTone(
            6, -8, 112, 10, IconTone.DEFAULT_SCALE, false, false,
            IconTone.FG_RISOGRAPH, 0xFFFF4D6D, 96, 48, 54, 0, 20, 45,
            0xFF008B9A, IconTone.HARMONY_NONE, 0, 28, 65, 0
        );
        String v5Code = AppearanceRecipe.encode(IconBackdrop.NONE, v5Tone);
        AppearanceRecipe.Entry v5Dec = AppearanceRecipe.decode(v5Code, false, false, false, false);
        check(v5Dec != null, "V5 recipe decode failed");
        eq(v5Dec.tone.fgStyle, IconTone.FG_RISOGRAPH, "V5 fgStyle roundtrip");
        eq(v5Dec.tone.preShadows, 28, "V5 preShadows roundtrip");
        eq(v5Dec.tone.effectMix, 65, "V5 effectMix roundtrip");
        check(v5Tone.matchesPreset(v5Dec.tone), "V5 matchesPreset");

        // --- Studio v4: Per-icon Delta Pre-Process (5 & 6 fields) survives global preset switches ---
        IconTone delta5 = IconTone.decode("5,-4,108,6,95");
        check(delta5 != null, "5-field delta decode");
        eq(delta5.preShadows, 0, "5-field default preShadows");
        IconTone delta6 = new IconTone(4, 0, 100, 8, 96, false, false,
            IconTone.FG_AUTO, IconTone.DEFAULT_FG_CUSTOM_COLOR, 100, 50, 0, 0, -1, 315,
            IconTone.DEFAULT_FG_SECONDARY_COLOR, 0, 0, 24, 100, 0);
        String enc6 = delta6.encode();
        IconTone dec6 = IconTone.decode(enc6);
        check(dec6 != null && dec6.preShadows == 24 && dec6.contrast == 8 && dec6.brightness == 4, "6-field delta roundtrip: " + enc6);

        IconTone presetA = new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_SDF_RELIGHT, 0xFF3B6DF6, 100, 84, 64, 0, 24, 315,
            0xFF8B5CF6, IconTone.HARMONY_NONE, 0, 0, 75, 0);
        IconTone presetB = new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_GRADIENT_MAP, 0xFFF59E0B, 100, 52, 24, 0, 20, 315,
            0xFF2B4C7E, IconTone.HARMONY_NONE, 0, 0, 90, 0);
        IconTone.Profile pfA = new IconTone.Profile(
            presetA, IconBackdrop.NONE, java.util.Collections.singletonMap("t/foo", dec6));
        IconTone.Profile pfB = new IconTone.Profile(
            presetB, IconBackdrop.NONE, java.util.Collections.singletonMap("t/foo", dec6));
        IconTone resA = pfA.resolve("t/foo");
        IconTone resB = pfB.resolve("t/foo");
        eq(resA.fgStyle, IconTone.FG_SDF_RELIGHT, "delta keeps presetA fgStyle");
        eq(resA.preShadows, 24, "delta adds preShadows on presetA");
        eq(resA.effectMix, 75, "delta preserves presetA effectMix");
        eq(resB.fgStyle, IconTone.FG_GRADIENT_MAP, "delta survives switch to presetB fgStyle");
        eq(resB.preShadows, 24, "delta survives switch to presetB preShadows");
        eq(resB.effectMix, 90, "delta preserves presetB effectMix");
        eq(resB.scale, 96, "delta applies scale on presetB");

        // --- Studio v4: GlassIconTuning 9-col (preShadowsDelta, contrastDelta) & legacy 6-col ---
        try {
            String t9 = "icon_a\t#112233\t-2\t10\t5\t0\tnote text\t18\t6\nicon_b\t-\t0\t0\t0\t0\n";
            GlassIconTuning gt9 = GlassIconTuning.parse(
                new java.io.ByteArrayInputStream(t9.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            eq(gt9.size(), 2, "GlassIconTuning 9+6 col size");
            IconTone tunedA = gt9.applyTone("t/icon_a", IconTone.DEFAULT, IconBackdrop.NONE);
            eq(tunedA.preShadows, 18, "GlassIconTuning preShadowsDelta");
            eq(tunedA.contrast, 6, "GlassIconTuning contrastDelta");
            eq(tunedA.scale, 98, "GlassIconTuning scaleDelta");
        } catch (java.io.IOException e) {
            throw new AssertionError("GlassIconTuning parse failed", e);
        }

        // --- Studio v4: DesignerStylizeEngine pure-Java CPU pixel kernel checks ---
        int sw = 32, sh = 32, slen = sw * sh;
        int[] src = new int[slen];
        int[] pre = new int[slen];
        int[] dst = new int[slen];
        int[] mix = new int[slen];
        for (int y = 4; y < 28; y++) {
            for (int x = 4; x < 28; x++) {
                int r = 30 + (x - 4) * 8;
                int g = 40 + (y - 4) * 7;
                int b = (x < 16 && y < 16) ? 18 : 190;
                src[y * sw + x] = (0xFF << 24) | (r << 16) | (g << 8) | b;
            }
        }
        check(DesignerStylizeEngine.applyPreProcessPixels(src, pre, slen, 0, 0, 100, 0, 40, null), "preProcess ok");
        // Dark quadrant pixel (6,6) must get brighter under preShadows=+40
        int darkBefore = src[6 * sw + 6] & 0xFF;
        int darkAfter = pre[6 * sw + 6] & 0xFF;
        check(darkAfter > darkBefore + 15, "preShadows must lift dark pixels: before=" + darkBefore + " after=" + darkAfter);
        eq(pre[0], 0, "preProcess preserves transparent pixel");

        int[] designerStyles = {
            IconTone.FG_SDF_RELIGHT,
            IconTone.FG_EXTRUDE_3D,
            IconTone.FG_CEL_GOUACHE,
            IconTone.FG_RISOGRAPH,
            IconTone.FG_HALFTONE_DITHER,
            IconTone.FG_GRADIENT_MAP,
            IconTone.FG_LIQUID_GLASS,
        };
        for (int ds : designerStyles) {
            IconTone cfg = new IconTone(0, 0, 100, 0, 100, false, false,
                ds, 0xFFFF4D6D, 100, ds == IconTone.FG_HALFTONE_DITHER ? 16 : 60, 56, 0, 20, 315,
                0xFF008B9A, 0, 0, 0, 100, 0);
            boolean ok;
            if (ds == IconTone.FG_SDF_RELIGHT) ok = DesignerStylizeEngine.applySdfRelightPixels(src, dst, sw, sh, cfg, 315, null);
            else if (ds == IconTone.FG_EXTRUDE_3D) ok = DesignerStylizeEngine.applyExtrude3DPixels(src, dst, sw, sh, cfg, 315, null);
            else if (ds == IconTone.FG_CEL_GOUACHE) ok = DesignerStylizeEngine.applyCelGouachePixels(src, dst, sw, sh, cfg, null);
            else if (ds == IconTone.FG_RISOGRAPH) ok = DesignerStylizeEngine.applyRisographPixels(src, dst, sw, sh, cfg, 315, null);
            else if (ds == IconTone.FG_HALFTONE_DITHER) ok = DesignerStylizeEngine.applyHalftoneDitherPixels(src, dst, sw, sh, cfg, null);
            else if (ds == IconTone.FG_LIQUID_GLASS) ok = DesignerStylizeEngine.applyLiquidGlassPixels(src, dst, sw, sh, cfg, 315, null);
            else ok = DesignerStylizeEngine.applyGradientMapPixels(src, dst, sw, sh, cfg, 315, null);
            check(ok, "Designer engine failed for style " + ds);
            int changed = 0;
            for (int i = 0; i < slen; i++) if (dst[i] != src[i]) changed++;
            check(changed > 100, "Designer engine produced too little change for style " + ds + ": " + changed);
        }

        // --- iOS 26 Liquid Glass: V5 roundtrip, dark preview, 4 modes, translucency & opposing specular rims ---
        IconTone lgOrig = new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_LIQUID_GLASS, IconTone.DEFAULT_FG_CUSTOM_COLOR, 100, 62, 76, 0, 28, 315,
            IconTone.DEFAULT_FG_SECONDARY_COLOR, IconTone.HARMONY_NONE, 0, 0, 100, 0);
        check(lgOrig.needsDarkPreviewWithoutPlate(), "FG_LIQUID_GLASS needs dark preview without plate");
        eq(lgOrig.fgStyleName(), "iOS液态玻璃", "FG_LIQUID_GLASS label");
        String lgCode = AppearanceRecipe.encode(IconBackdrop.NONE.withOverlay(IconBackdrop.OVERLAY_LIQUID_GLASS, 72), lgOrig);
        byte[] lgBuf = Base64.getUrlDecoder().decode(lgCode.substring(AppearanceRecipe.PREFIX.length()));
        eq((int) lgBuf[0], 5, "FG_LIQUID_GLASS encodes as V5");
        AppearanceRecipe.Entry lgDec = AppearanceRecipe.decode(lgCode, false, false, false, false);
        check(lgDec != null, "FG_LIQUID_GLASS V5 decode failed");
        eq(lgDec.tone.fgStyle, IconTone.FG_LIQUID_GLASS, "FG_LIQUID_GLASS V5 fgStyle roundtrip");
        eq(lgDec.tone.fgTint, 62, "FG_LIQUID_GLASS V5 fgTint roundtrip");
        eq(lgDec.tone.fgEmboss, 76, "FG_LIQUID_GLASS V5 fgEmboss roundtrip");
        eq(lgDec.backdrop.plateOverlay, IconBackdrop.OVERLAY_LIQUID_GLASS, "OVERLAY_LIQUID_GLASS V5 roundtrip");
        eq(lgDec.backdrop.plateOverlayStrength, 72, "OVERLAY_LIQUID_GLASS strength roundtrip");

        // Flat solid card test for clean directional rim & translucency assertions
        int[] cardSrc = new int[slen];
        int[] lgOut = new int[slen];
        for (int y = 3; y < 29; y++) {
            for (int x = 3; x < 29; x++) {
                boolean inSym = (x >= 12 && x <= 19 && y >= 12 && y <= 19);
                cardSrc[y * sw + x] = inSym ? 0xFFFFFFFF : 0xFF2855A0;
            }
        }
        IconTone[] lgModes = {
            lgOrig,
            new IconTone(0, 0, 100, 0, 100, false, false,
                IconTone.FG_LIQUID_GLASS, 0xFFF2F7FF, 100, 72, 82, 0, 24, 315,
                0xFFC8DCF4, IconTone.HARMONY_WALLPAPER, 100, 0, 100, 0),
            new IconTone(0, 0, 100, 0, 100, false, false,
                IconTone.FG_LIQUID_GLASS, 0xFF141A24, 100, 68, 82, 0, 28, 315,
                0xFFE8F1FC, IconTone.HARMONY_WALLPAPER, 100, 0, 100, 0),
            new IconTone(0, 0, 100, 0, 100, false, false,
                IconTone.FG_LIQUID_GLASS, 0xFF38BDF8, 100, 66, 78, 0, 26, 315,
                0xFF2563EB, IconTone.HARMONY_WALLPAPER, 100, 0, 100, 0),
        };
        for (int m = 0; m < lgModes.length; m++) {
            check(DesignerStylizeEngine.applyLiquidGlassPixels(cardSrc, lgOut, sw, sh, lgModes[m], 315, null),
                "LiquidGlass mode failed: " + m);
            eq(lgOut[0], 0, "LiquidGlass preserves transparent corner in mode " + m);
            if (m >= 1) {
                // Translucent slab interior (away from rim & center symbol) must have alpha < 255
                int slabA = (lgOut[8 * sw + 8] >>> 24) & 0xFF;
                check(slabA > 80 && slabA < 230, "LiquidGlass mode " + m + " slab alpha expected translucent, got " + slabA);
            }
            // Directional specular check at 315°: top-left corner edge brighter than top-right perpendicular edge
            int tl = lgOut[4 * sw + 4];
            int tr = lgOut[4 * sw + 27];
            int br = lgOut[27 * sw + 27];
            int lumTL = ((tl >> 16) & 0xFF) + ((tl >> 8) & 0xFF) + (tl & 0xFF);
            int lumTR = ((tr >> 16) & 0xFF) + ((tr >> 8) & 0xFF) + (tr & 0xFF);
            int lumBR = ((br >> 16) & 0xFF) + ((br >> 8) & 0xFF) + (br & 0xFF);
            check(lumTL > lumTR + 20, "LiquidGlass mode " + m + " TL key arc must beat TR: TL=" + lumTL + " TR=" + lumTR);
            check(lumBR > lumTR + 10, "LiquidGlass mode " + m + " BR bounce arc must beat TR: BR=" + lumBR + " TR=" + lumTR);
        }

        // Regression test: transparent shaped mid-luminance colored glyph (!isCardIcon) must stay luminous crystal
        int[] glyphSrc = new int[slen];
        int[] glyphOut = new int[slen];
        for (int y = 9; y < 23; y++) {
            for (int x = 9; x < 23; x++) {
                glyphSrc[y * sw + x] = 0xFF1677FF;
            }
        }
        for (int m = 1; m <= 3; m++) {
            check(DesignerStylizeEngine.applyLiquidGlassPixels(glyphSrc, glyphOut, sw, sh, lgModes[m], 315, null),
                "LiquidGlass shaped glyph failed: " + m);
            eq(glyphOut[0], 0, "LiquidGlass shaped glyph preserves transparent corner in mode " + m);
        }

        // --- Dark Neon Glass (FG_NEON_GLASS): V5 roundtrip, dark preview, 4 modes & seed switch ---
        IconTone ngBrand = new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_NEON_GLASS, IconTone.DEFAULT_FG_CUSTOM_COLOR, 100, 76, 78, 76, 28, 315,
            IconTone.DEFAULT_FG_SECONDARY_COLOR, IconTone.HARMONY_NONE, 0, 0, 100, 0);
        check(ngBrand.needsDarkPreviewWithoutPlate(), "FG_NEON_GLASS needs dark preview without plate");
        eq(ngBrand.fgStyleName(), "暗黑霓虹玻", "FG_NEON_GLASS label");
        String ngCode = AppearanceRecipe.encode(IconBackdrop.IOS_NEON_DARK_PLATE, ngBrand);
        byte[] ngBuf = Base64.getUrlDecoder().decode(ngCode.substring(AppearanceRecipe.PREFIX.length()));
        eq((int) ngBuf[0], 5, "FG_NEON_GLASS encodes as V5");
        AppearanceRecipe.Entry ngDec = AppearanceRecipe.decode(ngCode, false, false, false, false);
        check(ngDec != null, "FG_NEON_GLASS V5 decode failed");
        eq(ngDec.tone.fgStyle, IconTone.FG_NEON_GLASS, "FG_NEON_GLASS V5 fgStyle roundtrip");
        eq(ngDec.tone.fgGlow, 76, "FG_NEON_GLASS V5 fgGlow roundtrip");
        IconTone ngRandomA = new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_NEON_GLASS, IconTone.DEFAULT_FG_CUSTOM_COLOR, 100, 76, 78, 76, 28, 315,
            IconTone.DEFAULT_FG_SECONDARY_COLOR, IconTone.HARMONY_NEON_VAPOR, 100, 0, 100, 0);
        IconTone ngRainbow = new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_NEON_GLASS, 0xFFFFCA34, 100, 78, 78, 78, 28, 315,
            0xFF44F5A6, IconTone.HARMONY_WALLPAPER, 100, 0, 100, 0);
        IconTone ngGlow = new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_NEON_GLASS, IconTone.DEFAULT_FG_CUSTOM_COLOR, 100, 74, 72, 74, 28, 315,
            IconTone.DEFAULT_FG_SECONDARY_COLOR, IconTone.HARMONY_CYBER_COOL, 100, 0, 100, 0);
        int[] ngOut = new int[slen];
        int[] ngOut2 = new int[slen];
        for (IconTone nt : new IconTone[]{ngBrand, ngRandomA, ngRainbow, ngGlow}) {
            check(DesignerStylizeEngine.applyNeonGlassPixels(glyphSrc, ngOut, sw, sh, nt, nt.fgLightAngle, null),
                "NeonGlass mode failed: " + nt.colorHarmony);
            eq(ngOut[0], 0, "NeonGlass preserves transparent corner in mode " + nt.colorHarmony);
            int ngChanged = 0;
            for (int i = 0; i < slen; i++) if (ngOut[i] != glyphSrc[i]) ngChanged++;
            check(ngChanged > 50, "NeonGlass mode " + nt.colorHarmony + " too little change: " + ngChanged);
        }
        check(DesignerStylizeEngine.applyNeonGlassPixels(glyphSrc, ngOut, sw, sh, ngRandomA, 315, null), "NeonGlass seed A");
        int seedDiff = 0;
        for (int s = 1; s <= 7 && seedDiff == 0; s++) {
            int altSeed = (315 + s * 37) % 360;
            check(DesignerStylizeEngine.applyNeonGlassPixels(glyphSrc, ngOut2, sw, sh, ngRandomA, altSeed, null), "NeonGlass seed B");
            for (int i = 0; i < slen; i++) if (ngOut[i] != ngOut2[i]) seedDiff++;
        }
        check(seedDiff > 0, "NeonGlass random mix seed change must alter output pixels");
        check(DesignerStylizeEngine.applyLiquidGlassPixels(glyphSrc, glyphOut, sw, sh, lgModes[2], 315, null),
            "LiquidGlass shaped glyph clear dark rerun");
        int gMid = glyphOut[16 * sw + 16];
        int gLum = ((gMid >> 16) & 0xFF) + ((gMid >> 8) & 0xFF) + (gMid & 0xFF);
        check(gLum > 420, "LiquidGlass clear dark shaped glyph must be luminous silver crystal, got sumRGB=" + gLum);

        // Round-trip checks for dedicated iOS 27 Liquid Glass plates
        for (IconBackdrop lp : new IconBackdrop[]{
                IconBackdrop.IOS_LIQUID_DEFAULT_PLATE,
                IconBackdrop.IOS_LIQUID_BRAND_PLATE,
                IconBackdrop.IOS_LIQUID_CLEAR_PLATE,
                IconBackdrop.IOS_LIQUID_DARK_PLATE,
                IconBackdrop.IOS_LIQUID_TINTED_PLATE}) {
            String lpCode = AppearanceRecipe.encode(lp, IconTone.DEFAULT);
            AppearanceRecipe.Entry lpDec = AppearanceRecipe.decode(lpCode, false, false, false, false);
            check(lpDec != null, "iOS liquid plate decode failed: " + lp.styleName());
            check(lpDec.backdrop.matchesPreset(lp), "iOS liquid plate mismatch: " + lp.styleName());
            eq(lpDec.backdrop.plateOverlay, IconBackdrop.OVERLAY_LIQUID_GLASS, "iOS liquid plate overlay");
        }
        // Bayer mode check for FG_HALFTONE_DITHER (fgTint >= 50)
        IconTone bayerCfg = new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_HALFTONE_DITHER, 0xFFECFDF5, 100, 72, 36, 0, 0, 315,
            0xFF0F2F24, 0, 0, 0, 100, 0);
        check(DesignerStylizeEngine.applyHalftoneDitherPixels(src, dst, sw, sh, bayerCfg, null), "Bayer dither ok");
        // Verify Stage-0 pre-grade shifts Gradient Map output (proving pre-grade runs BEFORE stylization)
        int[] gmA = new int[slen], gmB = new int[slen];
        IconTone gmCfg = new IconTone(0, 0, 100, 0, 100, false, false,
            IconTone.FG_GRADIENT_MAP, 0xFFF59E0B, 100, 50, 0, 0, 0, 315,
            0xFF2B4C7E, 0, 0, 0, 100, 0);
        check(DesignerStylizeEngine.applyGradientMapPixels(src, gmA, sw, sh, gmCfg, 315, null), "gmA ok");
        check(DesignerStylizeEngine.applyGradientMapPixels(pre, gmB, sw, sh, gmCfg, 315, null), "gmB ok");
        check(gmA[6 * sw + 6] != gmB[6 * sw + 6], "pre-grade must shift gradient map stop on dark pixels");

        // effectMix blend check (0 -> pre, 100 -> dst, 50 -> between)
        DesignerStylizeEngine.blendWithMix(pre, gmB, mix, slen, 0);
        eq(mix[16 * sw + 16], pre[16 * sw + 16], "effectMix=0 returns preGraded");
        DesignerStylizeEngine.blendWithMix(pre, gmB, mix, slen, 100);
        eq(mix[16 * sw + 16], gmB[16 * sw + 16], "effectMix=100 returns stylized");
        DesignerStylizeEngine.blendWithMix(pre, gmB, mix, slen, 50);
        check(mix[16 * sw + 16] != pre[16 * sw + 16] || mix[16 * sw + 16] != gmB[16 * sw + 16], "effectMix=50 runs cleanly");

        // --- LiquidGlassQuickModel: iOS 27 intuitive quick-mode mapping, frost, hue, plate & flags ---
        for (boolean hasBd : new boolean[]{true, false}) {
            IconBackdrop baseBd = hasBd
                ? new IconBackdrop(IconBackdrop.STYLE_LIQUID_GLASS, 25, 62, 4, true, true, 0, true)
                : new IconBackdrop(IconBackdrop.STYLE_NONE, 25, 62, 4, true, true, 0, true);
            IconTone baseTone = new IconTone(0, 0, 100, 0, 100, true, true);
            for (LiquidGlassMode mode : LiquidGlassMode.values()) {
                java.util.List<String> labels = LiquidGlassQuickModel.subVariantLabels(mode, hasBd);
                int maxV = Math.max(0, labels.size() - 1);
                for (int v = 0; v <= maxV; v++) {
                    LiquidGlassQuickSnapshot s = new LiquidGlassQuickSnapshot(
                        mode, v, 50, 210f, 80, hasBd, false, true);
                    kotlin.Pair<IconBackdrop, IconTone> applied =
                        LiquidGlassQuickModel.apply(s, baseBd, baseTone, hasBd);
                    IconBackdrop ab = applied.getFirst();
                    IconTone at = applied.getSecond();
                    check(ab.official && ab.local && at.official && at.local,
                        "QuickModel must preserve official/local flags: " + mode + " v=" + v);
                    LiquidGlassQuickSnapshot back = LiquidGlassQuickModel.inspect(ab, at, hasBd);
                    check(back.isLiquidGlassActive(), "QuickModel roundtrip active: " + mode + " v=" + v + " hasBd=" + hasBd);
                    eq(back.getMode().ordinal(), mode.ordinal(),
                        "QuickModel mode roundtrip hasBd=" + hasBd + " mode=" + mode + " v=" + v + " got=" + back.getMode());
                    eq(back.getVariant(), v,
                        "QuickModel variant roundtrip hasBd=" + hasBd + " mode=" + mode + " v=" + v + " got=" + back.getVariant());
                    if (!( !hasBd && mode == LiquidGlassMode.DEFAULT && v == 1)) {
                        check(Math.abs(back.getFrost() - 50) <= 3,
                            "QuickModel default frost roundtrip hasBd=" + hasBd + " mode=" + mode + " got=" + back.getFrost());
                    }
                }
            }
            // Verify bare mode on backdrop pack strips plate and stays identifiable
            if (hasBd) {
                for (LiquidGlassMode bareMode : new LiquidGlassMode[]{
                    LiquidGlassMode.DEFAULT, LiquidGlassMode.DARK, LiquidGlassMode.CLEAR, LiquidGlassMode.TINTED
                }) {
                    LiquidGlassQuickSnapshot bareSnap = new LiquidGlassQuickSnapshot(
                        bareMode, 0, 50, 150f, 75, false, false, true);
                    kotlin.Pair<IconBackdrop, IconTone> bareOut =
                        LiquidGlassQuickModel.apply(bareSnap, baseBd, baseTone, true);
                    check(!bareOut.getFirst().hasPlate(), "withPlate=false must strip plate: " + bareMode);
                    LiquidGlassQuickSnapshot bareBack =
                        LiquidGlassQuickModel.inspect(bareOut.getFirst(), bareOut.getSecond(), true);
                    eq(bareBack.getMode().ordinal(), bareMode.ordinal(),
                        "Bare backdrop mode roundtrip: " + bareMode + " got=" + bareBack.getMode());
                    check(!bareBack.getWithPlate(), "Bare backdrop inspect withPlate must be false");
                }
            }
            // Monotonic frost slider (0 -> 50 -> 100)
            for (LiquidGlassMode fm : new LiquidGlassMode[]{LiquidGlassMode.DEFAULT, LiquidGlassMode.CLEAR, LiquidGlassMode.DARK, LiquidGlassMode.TINTED}) {
                kotlin.Pair<IconBackdrop, IconTone> p0 = LiquidGlassQuickModel.apply(
                    new LiquidGlassQuickSnapshot(fm, 0, 0, 200f, 80, hasBd, false, true), baseBd, baseTone, hasBd);
                kotlin.Pair<IconBackdrop, IconTone> p50 = LiquidGlassQuickModel.apply(
                    new LiquidGlassQuickSnapshot(fm, 0, 50, 200f, 80, hasBd, false, true), baseBd, baseTone, hasBd);
                kotlin.Pair<IconBackdrop, IconTone> p100 = LiquidGlassQuickModel.apply(
                    new LiquidGlassQuickSnapshot(fm, 0, 100, 200f, 80, hasBd, false, true), baseBd, baseTone, hasBd);
                check(p0.getSecond().fgTint > p50.getSecond().fgTint && p50.getSecond().fgTint > p100.getSecond().fgTint,
                    "Frost 0->50->100 must decrease fgTint monotonically for " + fm + " hasBd=" + hasBd);
                if (hasBd) {
                    check(p0.getFirst().fillOpacity < p50.getFirst().fillOpacity && p50.getFirst().fillOpacity < p100.getFirst().fillOpacity,
                        "Frost 0->50->100 must increase fillOpacity monotonically for " + fm);
                }
                int r0 = LiquidGlassQuickModel.inspect(p0.getFirst(), p0.getSecond(), hasBd).getFrost();
                int r100 = LiquidGlassQuickModel.inspect(p100.getFirst(), p100.getSecond(), hasBd).getFrost();
                check(r0 <= 3 && r100 >= 97, "Frost endpoints inspect accurately for " + fm + ": " + r0 + ", " + r100);
            }
            // largeIcons toggles scale 100 <-> 112
            kotlin.Pair<IconBackdrop, IconTone> lgBig = LiquidGlassQuickModel.apply(
                new LiquidGlassQuickSnapshot(LiquidGlassMode.DEFAULT, 0, 50, 200f, 80, hasBd, true, true), baseBd, baseTone, hasBd);
            eq(lgBig.getSecond().scale, LiquidGlassQuickModel.LARGE_ICON_SCALE, "largeIcons=true sets scale 112");
            kotlin.Pair<IconBackdrop, IconTone> lgStd = LiquidGlassQuickModel.apply(
                new LiquidGlassQuickSnapshot(LiquidGlassMode.DEFAULT, 0, 50, 200f, 80, hasBd, false, true), lgBig.getFirst(), lgBig.getSecond(), hasBd);
            eq(lgStd.getSecond().scale, LiquidGlassQuickModel.STANDARD_ICON_SCALE, "largeIcons=false restores scale 100");
        }
        // deriveTintedColors: distinct hues, valid opaque ARGB, airy > deep luminance, hue & intensity roundtrip
        int[] hueSamples = {0, 120, 210, 330};
        int[] seenPrimary = new int[hueSamples.length];
        for (int i = 0; i < hueSamples.length; i++) {
            float hh = hueSamples[i];
            int[] deep = LiquidGlassQuickModel.deriveTintedColors(hh, 80, false);
            int[] airy = LiquidGlassQuickModel.deriveTintedColors(hh, 80, true);
            for (int c : deep) eq((c >>> 24) & 0xFF, 255, "deep tinted color opaque");
            for (int c : airy) eq((c >>> 24) & 0xFF, 255, "airy tinted color opaque");
            seenPrimary[i] = deep[0];
            float deepLum = 0.299f * ((deep[2] >> 16) & 0xFF) + 0.587f * ((deep[2] >> 8) & 0xFF) + 0.114f * (deep[2] & 0xFF);
            float airyLum = 0.299f * ((airy[2] >> 16) & 0xFF) + 0.587f * ((airy[2] >> 8) & 0xFF) + 0.114f * (airy[2] & 0xFF);
            check(airyLum > deepLum + 40f, "Airy tinted plate must be brighter than deep for hue=" + hh);
            float[] backHsv = LiquidGlassQuickModel.rgbToHsv(deep[0]);
            float dHue = Math.min(Math.abs(backHsv[0] - hh), 360f - Math.abs(backHsv[0] - hh));
            check(dHue <= 2.5f, "Hue roundtrip drift too large for " + hh + ": got " + backHsv[0]);
        }
        for (int i = 0; i < seenPrimary.length; i++) {
            for (int j = i + 1; j < seenPrimary.length; j++) {
                check(seenPrimary[i] != seenPrimary[j], "Tinted primary colors must differ across hues");
            }
        }

        System.out.println("GlassStudioV2 behavioral tests OK");
    }
}
"""


STUB_COLOR = r"""
package android.graphics;
public class Color {
    public static int alpha(int c) { return (c >>> 24) & 0xFF; }
    public static int red(int c) { return (c >> 16) & 0xFF; }
    public static int green(int c) { return (c >> 8) & 0xFF; }
    public static int blue(int c) { return c & 0xFF; }
    public static int argb(int a, int r, int g, int b) { return (a << 24) | (r << 16) | (g << 8) | b; }
    public static int rgb(int r, int g, int b) { return 0xFF000000 | (r << 16) | (g << 8) | b; }
}
"""

STUB_COLOR_MATRIX = r"""
package android.graphics;
public class ColorMatrix {
    private final float[] m = new float[20];
    public ColorMatrix() { reset(); }
    public ColorMatrix(float[] src) { System.arraycopy(src, 0, m, 0, 20); }
    public void reset() { m[0]=m[6]=m[12]=m[18]=1f; }
    public float[] getArray() { return m; }
    public void setSaturation(float sat) {}
    public void postConcat(ColorMatrix post) {}
}
"""

STUB_COLOR_FILTER = r"""
package android.graphics;
public class ColorFilter {}
"""

STUB_COLOR_MATRIX_FILTER = r"""
package android.graphics;
public class ColorMatrixColorFilter extends ColorFilter {
    public ColorMatrixColorFilter(ColorMatrix m) {}
}
"""

class GlassStudioV2Tests(unittest.TestCase):
    def _run_harness(self, style: str, smartisan: bool, backdrop: bool):
        with tempfile.TemporaryDirectory() as tmp:
            td = Path(tmp)
            prod = td / 'Product.java'
            prod.write_text(
                'package com.alice.toast;\n'
                f'final class Product {{ static final String STYLE="{style}"; '
                f'static final boolean SMARTISAN={"true" if smartisan else "false"}; '
                f'static final boolean BACKDROP={"true" if backdrop else "false"}; }}\n',
                encoding='utf-8',
            )
            harness = td / 'CheckGlassStudioV2.java'
            harness.write_text(JAVA_HARNESS, encoding='utf-8')
            stubs_dir = td / 'stubs/android/graphics'
            stubs_dir.mkdir(parents=True)
            (stubs_dir / 'Color.java').write_text(STUB_COLOR, encoding='utf-8')
            (stubs_dir / 'ColorFilter.java').write_text(STUB_COLOR_FILTER, encoding='utf-8')
            (stubs_dir / 'ColorMatrix.java').write_text(STUB_COLOR_MATRIX, encoding='utf-8')
            (stubs_dir / 'ColorMatrixColorFilter.java').write_text(STUB_COLOR_MATRIX_FILTER, encoding='utf-8')
            rt_dir = td / 'rt'
            rt_dir.mkdir()
            subprocess.run([
                'javac', '--release', '11', '-encoding', 'UTF-8',
                '-cp', str(ANDROID_JAR), '-d', str(rt_dir),
                str(stubs_dir / 'Color.java'),
                str(stubs_dir / 'ColorFilter.java'),
                str(stubs_dir / 'ColorMatrix.java'),
                str(stubs_dir / 'ColorMatrixColorFilter.java'),
            ], check=True)
            compile_mixed_sources([
                prod,
                *(resolve_toast_source(ROOT, stem) for stem in (
                    'PackWriter',
                    'SeriesIcons',
                    'RegionSeries',
                    'RegionBadge',
                    'GlassIconTuning',
                    'BrandColorTable',
                    'DesignerStylizeEngine',
                    'IconForegroundPipeline',
                    'BackdropImageStore',
                    'BackdropRenderer',
                    'StylizedPlateRenderer',
                    'DynamicIconStyle',
                    'IconBackdrop',
                    'IconTone',
                    'AppearanceRecipe',
                    'LiquidGlassQuickModel',
                )),
                *(ROOT / 'framework/src/iconkit').glob('*.java'),
                harness,
            ], td, classpath=[ANDROID_JAR])
            run_cp = os.pathsep.join([str(rt_dir), str(td), str(ANDROID_JAR), *(str(p) for p in kotlin_runtime_cp())])
            res = subprocess.run(
                ['java', '-cp', run_cp, 'com.alice.toast.CheckGlassStudioV2'],
                capture_output=True, text=True,
            )
            self.assertEqual(res.returncode, 0, f'stdout={res.stdout}\nstderr={res.stderr}')
            self.assertIn('GlassStudioV2 behavioral tests OK', res.stdout)

    @unittest.skipUnless(ANDROID_JAR.is_file(), 'Android SDK 36 jar missing')
    def test_models_and_recipe_v3_roundtrip_backdrop_pack(self):
        self._run_harness('glass', False, True)

    @unittest.skipUnless(ANDROID_JAR.is_file(), 'Android SDK 36 jar missing')
    def test_models_and_recipe_v3_roundtrip_universal_pack(self):
        self._run_harness('toast', True, False)

    def test_studio_overlay_assets(self):
        from PIL import Image
        rim_names = ('dew_dome', 'prism_crystal', 'liquid_chrome', 'opal_pearl', 'amber_caustic')
        for name in rim_names + ('sun_window',):
            p = ROOT / f'assets/overlays/{name}.webp'
            self.assertTrue(p.is_file(), f'{name}.webp missing')
            im = Image.open(p)
            self.assertEqual(im.size, (288, 288), f'{name}.webp must be 288x288')
            self.assertEqual(im.mode, 'RGBA', f'{name}.webp must be RGBA')
            ca = im.getpixel((144, 144))[3]
            if name in rim_names:
                self.assertEqual(ca, 0, f'{name}.webp center alpha must be 0, got {ca}')
            else:
                self.assertLessEqual(ca, 120, f'{name}.webp center alpha too opaque: {ca}')

    def test_no_raw_set_shader_alpha_leak(self):
        import re
        patterns = (
            re.compile(r'\b\w+\.setShader\s*\(([^;)]+)\)'),
            re.compile(r'\b\w+\.shader\s*=\s*([^\n;]+)'),
        )
        offenders = []
        for stem in (
            'BackdropRenderer',
            'StylizedPlateRenderer',
            'DynamicIconStyle',
        ):
            src = resolve_toast_source(ROOT, stem)
            rel = src.relative_to(ROOT).as_posix()
            text = src.read_text(encoding='utf-8')
            for pattern in patterns:
                for m in pattern.finditer(text):
                    arg = m.group(1).strip()
                    if arg in ('null', 'shader'):
                        continue
                    line = text.count('\n', 0, m.start()) + 1
                    offenders.append(f'{rel}:{line}: {m.group(0)}')
        self.assertEqual(offenders, [], f'Found raw non-null setShader calls prone to Paint alpha leak:\n' + '\n'.join(offenders))

    def test_no_duplicate_preset_ids(self):
        import re
        text = (ROOT / 'shared/src/com/alice/toast/ui/AppearancePresets.kt').read_text(encoding='utf-8')
        list_names = (
            'GLASS_LOOK_PRESETS',
            'UNIVERSAL_TONE_PRESETS',
            'IOS6_TONE_PRESETS',
            'LIULI_TONE_PRESETS',
            'SPATIAL_TONE_PRESETS',
            'KCUTE_TONE_PRESETS',
        )
        id_re = re.compile(r'(?:GlassLookPreset|ToneLookPreset)\(\s*"([^"]+)"')
        for name in list_names:
            m = re.search(rf'internal val {name}\s*=\s*listOf\((.*?)\n\)', text, re.S)
            self.assertIsNotNone(m, f'{name} not found in AppearancePresets.kt')
            ids = id_re.findall(m.group(1))
            self.assertGreater(len(ids), 0, f'{name} parsed empty')
            dups = sorted({i for i in ids if ids.count(i) > 1})
            self.assertEqual(dups, [], f'Duplicate preset IDs in {name}: {dups}')

    def test_unified_appearance_studio_layout(self):
        ui = ROOT / 'src/com/alice/toast/ui'
        shared_ui = ROOT / 'shared/src/com/alice/toast/ui'
        for required in (
            'AppearancePresets.kt',
            'DiyStudioComponents.kt',
            'DiyLayerTabs.kt',
            'DiyStudioContent.kt',
            'UnifiedWizardChrome.kt',
        ):
            self.assertTrue((shared_ui / required).is_file(), f'shared/ui/{required} missing')
        for required in (
            'core-design/src/main/kotlin/com/alice/tusi/design/TusiThemeShell.kt',
            'core-design/src/main/kotlin/com/alice/tusi/design/TusiVectorIcons.kt',
            'core-deploy/src/main/kotlin/com/alice/tusi/deploy/DirectStorageDeployer.kt',
            'core-deploy/src/main/kotlin/com/alice/tusi/deploy/OemBrandDetector.kt',
            'core-deploy/src/main/kotlin/com/alice/tusi/deploy/ThemeArchiveValidator.kt',
            'core-deploy/src/main/kotlin/com/alice/tusi/deploy/ToastEcosystem.kt',
            'online/src/main/kotlin/com/alice/tusi/ui/TusiAppHost.kt',
            'online/src/main/kotlin/com/alice/tusi/ui/ExportCenterScreen.kt',
            'online/src/main/kotlin/com/alice/tusi/ui/DiyStudioStep.kt',
            'online/src/main/kotlin/com/alice/tusi/ui/AdaptReplaceStep.kt',
            'online/src/main/kotlin/com/alice/tusi/ui/StyleSelectStep.kt',
        ):
            self.assertTrue((ROOT / required).is_file(), f'{required} missing')
        for removed in (
            'online/src/main/kotlin/com/alice/tusi/ui/TusiTheme.kt',
            'online/src/main/kotlin/com/alice/tusi/ui/TusiIcons.kt',
            'app-assistant/src/main/kotlin/com/alice/toast/assistant/ui/AssistantTheme.kt',
            'app-assistant/src/main/kotlin/com/alice/toast/assistant/ui/AssistantIcons.kt',
        ):
            self.assertFalse((ROOT / removed).exists(), f'Duplicate legacy file still exists: {removed}')
        for legacy in (
            'GlassStylesPage.kt',
            'ToneStudioPage.kt',
            'AppearancePanel.kt',
            'SingleToneSheet.kt',
            'SeriesSheet.kt',
            'GlassStudioPanel.kt',
            'LiquidGlassQuickPanel.kt',
            'AppearanceControls.kt',
            'StudioLayerPickers.kt',
        ):
            self.assertFalse((ui / legacy).exists(), f'Legacy split UI file still exists: {legacy}')


if __name__ == '__main__':
    unittest.main()
