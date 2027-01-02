"""Verify single-source parity across theme-vendors.json, Java ThemeVendorRules, export_themes, and audit_themes."""
from io import BytesIO
import json
from pathlib import Path
import re
import struct
import subprocess
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET
from zipfile import ZipFile

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "framework"))
sys.path.insert(0, str(ROOT / "tools"))

import audit_themes
from common import read_tsv_data
import export_themes
import theme_vendors


def _parse_java_string_array(text: str, name: str) -> list[str]:
    m = re.search(rf'static final String\[\] {name} = (?:new String\[0\]|new String\[\]\{{(.*?)\}});', text, re.S)
    assert m, f"Missing Java array {name}"
    body = m.group(1) or ""
    return re.findall(r'"([^"]*)"', body)


def _parse_java_pairs(text: str, name: str) -> list[list[str]]:
    m = re.search(rf'static final String\[\]\[\] {name} = new String\[\]\[]\{{(.*?)\}};', text, re.S)
    assert m, f"Missing Java pairs {name}"
    return [[a, b] for a, b in re.findall(r'\{"([^"]*)",\s*"([^"]*)"\}', m.group(1))]


def _parse_java_fallbacks(text: str, name: str) -> list[dict]:
    m = re.search(rf'static final SystemFallback\[\] {name} = new SystemFallback\[\]\{{(.*?)\}};', text, re.S)
    assert m, f"Missing Java fallbacks {name}"
    return [
        {"target": t, "drawable": d, "always": a == "true"}
        for t, d, a in re.findall(r'new SystemFallback\("([^"]*)",\s*"([^"]*)",\s*(true|false)\)', m.group(1))
    ]


class ThemeParityTest(unittest.TestCase):
    def test_json_java_python_rules_parity(self):
        data = json.loads((ROOT / "design/theme-vendors.json").read_text(encoding="utf-8"))
        java_text = (ROOT / "framework/src/iconkit/ThemeVendorRules.java").read_text(encoding="utf-8")

        self.assertEqual(theme_vendors.ENGINE_VERSION, data["engineVersion"])
        self.assertEqual(theme_vendors.DEFAULT_COLOR_EDITOR_VERSION, data["defaultColorEditorVersion"])
        self.assertIn(f'ENGINE_VERSION = "{data["engineVersion"]}"', java_text)
        self.assertIn(f'DEFAULT_COLOR_EDITOR_VERSION = "{data["defaultColorEditorVersion"]}"', java_text)

        for vkey, vdata in data["vendors"].items():
            const = vkey.upper()
            self.assertEqual(_parse_java_string_array(java_text, f"{const}_PREFIXES"), vdata["systemPrefixes"])
            self.assertEqual(_parse_java_string_array(java_text, f"{const}_EXACT"), vdata["systemExact"])
            self.assertEqual(_parse_java_pairs(java_text, f"{const}_ALIASES"), vdata["aliases"])
            self.assertEqual(_parse_java_fallbacks(java_text, f"{const}_FALLBACKS"), vdata["fallbacks"])
            # Single-pass topological closure: every source key must reach its full alias closure in 1 pass.
            aliases = vdata["aliases"]
            for src in sorted({s for s, _ in aliases}):
                m1 = {src: "v"}
                for s, t in aliases:
                    if s in m1 and t not in m1:
                        m1[t] = m1[s]
                m2 = dict(m1)
                for s, t in aliases:
                    if s in m2 and t not in m2:
                        m2[t] = m2[s]
                self.assertEqual(m1, m2, f"{vkey} alias not single-pass closed for {src}: missing {sorted(set(m2) - set(m1))}")

        self.assertEqual(export_themes.ENGINE_VERSION, data["engineVersion"])
        self.assertEqual(export_themes.DEFAULT_COLOR_EDITOR_VERSION, data["defaultColorEditorVersion"])
        self.assertEqual(audit_themes.HWT_HNT_REQUIRED, tuple(data["requiredFiles"]["hwt_hnt"]))
        self.assertEqual(audit_themes.MTZ_REQUIRED, tuple(data["requiredFiles"]["mtz"]))
        self.assertEqual(audit_themes.ITZ_REQUIRED, tuple(data["requiredFiles"]["itz"]))
        self.assertEqual(audit_themes.COLOR_REQUIRED, tuple(data["requiredFiles"]["color"]))
        self.assertEqual(audit_themes.MAGISK_REQUIRED, tuple(data["requiredFiles"]["magisk"]))
        self.assertEqual(audit_themes.FORMAT_MAX_BYTES, theme_vendors.format_max_bytes())

    def test_fallback_drawables_exist_in_catalog(self):
        catalog_ids = {r[0] for r in read_tsv_data(ROOT / "assets/catalog.tsv") if r}
        alias_ids = {r[0] for r in read_tsv_data(ROOT / "assets/aliases.tsv") if r}
        known = catalog_ids | alias_ids
        for vkey, vdata in theme_vendors.VENDORS.items():
            for fb in vdata["fallbacks"]:
                self.assertIn(fb["drawable"], known, f"{vkey}:{fb['target']} -> {fb['drawable']}")

    def test_python_java_export_parity_and_audit(self):
        # Build a small synthetic APK with representative vendor alias sources and fallback drawables.
        fallback_ids = sorted({
            fb["drawable"]
            for vdata in theme_vendors.VENDORS.values()
            for fb in vdata["fallbacks"]
        })
        sample_png_buf = BytesIO()
        Image.new("RGBA", (64, 64), (220, 120, 60, 255)).save(sample_png_buf, "PNG")
        sample_png = sample_png_buf.getvalue()

        appfilter_xml = (
            '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
            '  <item component="ComponentInfo{com.miui.weather2/com.miui.weather2.ActivityWeatherMain}" drawable="icon8ac90cfc"/>\n'
            '  <item component="ComponentInfo{com.huawei.music/com.huawei.music.Main}" drawable="iconeb4af34d"/>\n'
            '  <item component="ComponentInfo{com.android.bbkcalculator/com.android.bbkcalculator.Calculator}" drawable="icon3c302a2d"/>\n'
            '  <item component="ComponentInfo{com.heytap.market/com.heytap.market.Main}" drawable="toast_app_market"/>\n'
            '  <item component="ComponentInfo{com.demo.app/com.demo.app.Main}" drawable="toast_self"/>\n'
            '</resources>\n'
        )
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            apk_path = tmp_path / "sample.apk"
            with ZipFile(apk_path, "w") as z:
                z.writestr("assets/appfilter.xml", appfilter_xml.encode("utf-8"))
                z.writestr("assets/aliases.tsv", b"")
                for key in set(fallback_ids) | {"toast_self"}:
                    z.writestr(f"res/drawable-nodpi-v4/{key}.png", sample_png)

            classes_dir = tmp_path / "classes"
            classes_dir.mkdir()
            driver = tmp_path / "JavaExportParity.java"
            driver.write_text(
                '''import iconkit.ThemeArchive;
import iconkit.ThemeVendorRules;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
public class JavaExportParity {
    public static void main(String[] args) throws Exception {
        File apkFile = new File(args[0]);
        File outDir = new File(args[1]);
        String fmtName = args[2];
        ThemeArchive.Format fmt = ThemeArchive.Format.valueOf(fmtName);
        Map<String, String> base = new LinkedHashMap<>();
        base.put("com.miui.weather2", "icon8ac90cfc");
        base.put("com.huawei.music", "iconeb4af34d");
        base.put("com.android.bbkcalculator", "icon3c302a2d");
        base.put("com.heytap.market", "toast_app_market");
        base.put("com.demo.app", "toast_self");
        try (ZipFile z = new ZipFile(apkFile)) {
            Set<String> avail = new HashSet<>();
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                String n = en.nextElement().getName();
                if (n.startsWith("res/drawable-nodpi-v4/") && n.endsWith(".png")) {
                    avail.add(n.substring("res/drawable-nodpi-v4/".length(), n.length() - 4));
                }
            }
            LinkedHashMap<String, String> supp = ThemeArchive.supplementSystemSlots(
                fmt, base, id -> avail.contains(id) ? id : null, null);
            LinkedHashMap<String, String> exp = ThemeArchive.expandAliases(fmt, supp);
            File out = new File(outDir, "java_" + fmtName.toLowerCase(Locale.ROOT) + "." + fmt.suffix);
            ThemeArchive.Renderer renderer = new ThemeArchive.Renderer() {
                @Override public void icon(String key, OutputStream os) throws IOException {
                    BufferedImage src;
                    try (InputStream is = z.getInputStream(z.getEntry("res/drawable-nodpi-v4/" + key + ".png"))) { src = ImageIO.read(is); }
                    int sz = fmt.canvas();
                    int side = ThemeVendorRules.packDrawSide(fmt, null);
                    int off = (sz - side) / 2;
                    BufferedImage dst = new BufferedImage(sz, sz, BufferedImage.TYPE_INT_ARGB);
                    java.awt.Graphics2D g = dst.createGraphics();
                    g.drawImage(src, off, off, side, side, null);
                    g.dispose();
                    ImageIO.write(dst, "png", os);
                }
                @Override public void preview(int off, int cols, int rows, int w, int h, boolean png, OutputStream os) throws IOException {
                    java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(
                        w, h, png ? java.awt.image.BufferedImage.TYPE_INT_ARGB : java.awt.image.BufferedImage.TYPE_INT_RGB);
                    javax.imageio.ImageIO.write(img, png ? "png" : "jpg", os);
                }
            };
            try (OutputStream os = new FileOutputStream(out)) {
                ThemeArchive.write(os, fmt, "ToastTest", "ToastTest", "Brhiza", "1.0.0", ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION, exp, renderer, outDir);
            }
        }
    }
}
''',
                encoding="utf-8",
            )
            subprocess.run(
                ["javac", "--release", "11", "-encoding", "UTF-8", "-d", classes_dir,
                 *(ROOT / "framework/src/iconkit").glob("*.java"), driver],
                check=True,
            )
            import base64
            tiny_b64 = base64.b64encode(sample_png).decode("ascii")

            cases = [
                ("itz", "ITZ", "py_test.itz"),
                ("mtz", "MTZ", "py_test.mtz"),
                ("hwt", "HWT", "py_test.hwt"),
                ("hnt", "HNT", "py_test.hnt"),
                ("theme", "COLOR", "py_test.theme"),
                ("magisk", "MAGISK", "py_test_magisk.zip"),
            ]
            for py_fmt, java_fmt, py_name in cases:
                py_out = tmp_path / py_name
                subprocess.run(
                    [sys.executable, str(ROOT / "framework/export_themes.py"),
                     str(apk_path), str(py_out),
                     "--title", "ToastTest", "--version", "1.0.0", "--author", "Brhiza"],
                    check=True,
                    capture_output=True,
                )
                subprocess.run(
                    ["java", "-ea", "-cp", str(classes_dir), "JavaExportParity",
                     str(apk_path), str(tmp_path), java_fmt, tiny_b64],
                    check=True,
                )
                java_ext = "zip" if java_fmt == "MAGISK" else py_fmt
                java_out = tmp_path / f"java_{java_fmt.lower()}.{java_ext}"

                py_report = audit_themes.audit_theme(py_out, fmt=py_fmt)
                java_report = audit_themes.audit_theme(java_out, fmt=py_fmt)
                self.assertTrue(py_report["ok"], f"Python {py_fmt} errors: {py_report['errors']}")
                self.assertEqual(py_report["warnings"], [], f"Python {py_fmt} warnings: {py_report['warnings']}")
                self.assertTrue(java_report["ok"], f"Java {java_fmt} errors: {java_report['errors']}")
                self.assertEqual(java_report["warnings"], [], f"Java {java_fmt} warnings: {java_report['warnings']}")

                # Verify raw LFH header of nested `icons` entry in Python ZIPs has no data descriptor.
                if py_fmt != "itz":
                    with ZipFile(py_out) as z:
                        info = z.getinfo("icons")
                        z.fp.seek(info.header_offset)
                        lfh = z.fp.read(30)
                        lfh_flags, = struct.unpack("<H", lfh[6:8])
                        self.assertEqual(lfh_flags & 0x08, 0, f"{py_fmt} icons LFH has bit 3 set")

                # Compare exported icon key sets between Python and Java.
                def _icon_keys(archive_path: Path, fmt: str) -> set[str]:
                    cfg = export_themes.FORMATS[fmt]
                    prefix = cfg["prefix"]
                    with ZipFile(archive_path) as outer:
                        if cfg["nested"]:
                            with ZipFile(BytesIO(outer.read("icons"))) as inner:
                                if fmt == "theme":
                                    idx = ET.fromstring(inner.read("allApps.xml"))
                                    return {el.attrib["package"] for el in idx}
                                return {n[len(prefix):-4] for n in inner.namelist() if n.startswith(prefix) and n.endswith(".png")}
                        return {n[len(prefix):-4] for n in outer.namelist() if n.startswith(prefix) and n.endswith(".png")}

                self.assertEqual(
                    _icon_keys(py_out, py_fmt),
                    _icon_keys(java_out, py_fmt),
                    f"Icon entry mismatch for {py_fmt}",
                )
                if py_fmt == "theme":
                    self.assertEqual(py_report["metrics"]["unique_pngs"], java_report["metrics"]["unique_pngs"])
                    self.assertLess(py_report["metrics"]["unique_pngs"], py_report["metrics"]["icons"])
                if py_fmt == "magisk":
                    with ZipFile(py_out) as pz, ZipFile(java_out) as jz:
                        for script in ("META-INF/com/google/android/update-binary", "customize.sh", "post-fs-data.sh", "service.sh", "uninstall.sh"):
                            self.assertEqual(pz.read(script), jz.read(script), f"Magisk script mismatch: {script}")
                if py_fmt in ("hwt", "hnt"):
                    with ZipFile(py_out) as pz, ZipFile(java_out) as jz:
                        self.assertEqual(pz.read("unlock/theme.xml"), jz.read("unlock/theme.xml"), f"{py_fmt} unlock/theme.xml mismatch")
                # Verify rendered icon bounding boxes match between Python and Java normalized sizing.
                with ZipFile(py_out) as pz, ZipFile(java_out) as jz:
                    cfg = export_themes.FORMATS[py_fmt]
                    prefix = cfg["prefix"]
                    p_in = ZipFile(BytesIO(pz.read("icons"))) if cfg["nested"] else pz
                    j_in = ZipFile(BytesIO(jz.read("icons"))) if cfg["nested"] else jz
                    try:
                        p_name = next(n for n in p_in.namelist() if n.startswith(prefix) and n.endswith(".png"))
                        j_name = p_name if py_fmt != "theme" else next(n for n in j_in.namelist() if n.startswith(prefix) and n.endswith(".png"))
                        with Image.open(BytesIO(p_in.read(p_name))) as pi, Image.open(BytesIO(j_in.read(j_name))) as ji:
                            pb = pi.convert("RGBA").getchannel("A").point(lambda a: 255 if a > 12 else 0).getbbox()
                            jb = ji.convert("RGBA").getchannel("A").point(lambda a: 255 if a > 12 else 0).getbbox()
                            self.assertEqual(pb, jb, f"{py_fmt} icon bbox mismatch py={pb} java={jb}")
                    finally:
                        if cfg["nested"]:
                            p_in.close()
                            j_in.close()

    def test_python_java_dynamic_export_parity_and_audit(self):
        sample_png_buf = BytesIO()
        Image.new("RGBA", (64, 64), (80, 160, 220, 255)).save(sample_png_buf, "PNG")
        sample_png = sample_png_buf.getvalue()
        fallback_ids = sorted({
            fb["drawable"]
            for vdata in theme_vendors.VENDORS.values()
            for fb in vdata["fallbacks"]
        })
        dyn_assets = [
            "calendar_bg.png", "calendar_bg_dark.png",
            "calendar_bg_vivo.png", "calendar_bg_vivo_dark.png",
            "calendar_bg_miui.png", "calendar_bg_huawei.png", "calendar_bg_coloros.png",
            "clock_bg.png", "clock_dial.png", "clock_hour.png", "clock_minute.png", "clock_second.png",
            "weather_bg.png", "weather_sunny.png", "weather_cloudy.png", "weather_overcast.png",
            "weather_fog.png", "weather_rain.png", "weather_thunder.png", "weather_snow.png",
            *(f"calendar_digit_{d}.png" for d in range(10)),
        ]
        meta_bytes = b'{"calendarDateColor":"#112233","calendarWeekdayColor":"#D93829","weatherTextColor":"#FAFAFA"}'
        appfilter_xml = (
            '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
            '  <item component="ComponentInfo{com.miui.weather2/com.miui.weather2.ActivityWeatherMain}" drawable="icon8ac90cfc"/>\n'
            '  <item component="ComponentInfo{com.huawei.music/com.huawei.music.Main}" drawable="iconeb4af34d"/>\n'
            '  <item component="ComponentInfo{com.android.bbkcalculator/com.android.bbkcalculator.Calculator}" drawable="icon3c302a2d"/>\n'
            '  <item component="ComponentInfo{com.heytap.market/com.heytap.market.Main}" drawable="toast_app_market"/>\n'
            '  <item component="ComponentInfo{com.demo.app/com.demo.app.Main}" drawable="toast_self"/>\n'
            '</resources>\n'
        )
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            apk_path = tmp_path / "dyn_sample.apk"
            with ZipFile(apk_path, "w") as z:
                z.writestr("assets/appfilter.xml", appfilter_xml.encode("utf-8"))
                z.writestr("assets/aliases.tsv", b"")
                for key in set(fallback_ids) | {"toast_self"}:
                    z.writestr(f"res/drawable-nodpi-v4/{key}.png", sample_png)
                for name in dyn_assets:
                    z.writestr(f"assets/dynamic/{name}", sample_png)
                z.writestr("assets/dynamic/meta.json", meta_bytes)

            classes_dir = tmp_path / "classes"
            classes_dir.mkdir()
            driver = tmp_path / "JavaDynParity.java"
            driver.write_text(
                '''import iconkit.ThemeArchive;
import iconkit.ThemeVendorRules;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
public class JavaDynParity {
    public static void main(String[] args) throws Exception {
        File apkFile = new File(args[0]);
        File outDir = new File(args[1]);
        ThemeArchive.Format fmt = ThemeArchive.Format.valueOf(args[2]);
        Map<String, String> base = new LinkedHashMap<>();
        base.put("com.miui.weather2", "icon8ac90cfc");
        base.put("com.huawei.music", "iconeb4af34d");
        base.put("com.android.bbkcalculator", "icon3c302a2d");
        base.put("com.heytap.market", "toast_app_market");
        base.put("com.demo.app", "toast_self");
        try (ZipFile z = new ZipFile(apkFile)) {
            Set<String> avail = new HashSet<>();
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                String n = en.nextElement().getName();
                if (n.startsWith("res/drawable-nodpi-v4/") && n.endsWith(".png")) {
                    avail.add(n.substring("res/drawable-nodpi-v4/".length(), n.length() - 4));
                }
            }
            LinkedHashMap<String, String> supp = ThemeArchive.supplementSystemSlots(
                fmt, base, id -> avail.contains(id) ? id : null, null);
            LinkedHashMap<String, String> exp = ThemeArchive.expandAliases(fmt, supp);
            File out = new File(outDir, "java_" + args[2].toLowerCase(Locale.ROOT) + "." + fmt.suffix);
            ThemeArchive.Renderer renderer = new ThemeArchive.Renderer() {
                @Override public void icon(String key, OutputStream os) throws IOException {
                    BufferedImage src;
                    try (InputStream is = z.getInputStream(z.getEntry("res/drawable-nodpi-v4/" + key + ".png"))) { src = ImageIO.read(is); }
                    int sz = fmt.canvas();
                    int side = ThemeVendorRules.packDrawSide(fmt, null);
                    int off = (sz - side) / 2;
                    BufferedImage dst = new BufferedImage(sz, sz, BufferedImage.TYPE_INT_ARGB);
                    java.awt.Graphics2D g = dst.createGraphics();
                    g.drawImage(src, off, off, side, side, null);
                    g.dispose();
                    ImageIO.write(dst, "png", os);
                }
                @Override public void preview(int off, int cols, int rows, int w, int h, boolean png, OutputStream os) throws IOException {
                    BufferedImage img = new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
                    ImageIO.write(img, png ? "png" : "jpg", os);
                }
                @Override public boolean hasDynamicAsset(String relPath) {
                    if (relPath.startsWith("dynamic/")) return z.getEntry("assets/" + relPath) != null;
                    return z.getEntry("res/drawable-nodpi-v4/" + relPath + ".png") != null;
                }
                @Override public byte[] readDynamicMeta() throws IOException {
                    ZipEntry e = z.getEntry("assets/dynamic/meta.json");
                    if (e == null) return null;
                    try (InputStream is = z.getInputStream(e)) { return is.readAllBytes(); }
                }
                @Override public boolean renderVivoWeatherSprite(String relPath, int targetSize, int targetInset, OutputStream os) throws IOException {
                    dynamicAsset(relPath, targetSize, targetInset, 0, os);
                    return true;
                }
                @Override public void dynamicAsset(String relPath, int size, int inset, OutputStream os) throws IOException {
                    dynamicAsset(relPath, size, inset, 0, os);
                }
                @Override public void dynamicAsset(String relPath, int size, int inset, int rotateDegrees, OutputStream os) throws IOException {
                    String path = relPath.startsWith("dynamic/") ? "assets/" + relPath : "res/drawable-nodpi-v4/" + relPath + ".png";
                    BufferedImage src;
                    try (InputStream is = z.getInputStream(z.getEntry(path))) { src = ImageIO.read(is); }
                    BufferedImage dst = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
                    java.awt.Graphics2D g = dst.createGraphics();
                    if (rotateDegrees != 0) {
                        g.rotate(Math.toRadians(rotateDegrees), size / 2.0, size / 2.0);
                    }
                    g.drawImage(src, inset, inset, size - 2 * inset, size - 2 * inset, null);
                    g.dispose();
                    ImageIO.write(dst, "png", os);
                }
            };
            try (OutputStream os = new FileOutputStream(out)) {
                ThemeArchive.write(os, fmt, "ToastDyn", "ToastDyn", "Brhiza", "1.0.0", ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION, exp, renderer, outDir, null, true);
            }
        }
    }
}
''',
                encoding="utf-8",
            )
            subprocess.run(
                ["javac", "--release", "11", "-encoding", "UTF-8", "-d", classes_dir,
                 *(ROOT / "framework/src/iconkit").glob("*.java"), driver],
                check=True,
            )

            cases = [
                ("itz", "ITZ", "py_dyn.itz"),
                ("mtz", "MTZ", "py_dyn.mtz"),
                ("hwt", "HWT", "py_dyn.hwt"),
                ("hnt", "HNT", "py_dyn.hnt"),
                ("theme", "COLOR", "py_dyn.theme"),
                ("magisk", "MAGISK", "py_dyn_magisk.zip"),
            ]
            for py_fmt, java_fmt, py_name in cases:
                py_out = tmp_path / py_name
                subprocess.run(
                    [sys.executable, str(ROOT / "framework/export_themes.py"),
                     str(apk_path), str(py_out),
                     "--title", "ToastDyn", "--version", "1.0.0", "--author", "Brhiza", "--dynamic-icons"],
                    check=True, capture_output=True,
                )
                subprocess.run(
                    ["java", "-ea", "-cp", str(classes_dir), "JavaDynParity",
                     str(apk_path), str(tmp_path), java_fmt],
                    check=True,
                )
                java_ext = "zip" if java_fmt == "MAGISK" else py_fmt
                java_out = tmp_path / f"java_{java_fmt.lower()}.{java_ext}"

                py_report = audit_themes.audit_theme(py_out, fmt=py_fmt)
                java_report = audit_themes.audit_theme(java_out, fmt=py_fmt)
                self.assertTrue(py_report["ok"], f"Python {py_fmt} dyn errors: {py_report['errors']}")
                self.assertEqual(py_report["warnings"], [], f"Python {py_fmt} dyn warnings: {py_report['warnings']}")
                self.assertTrue(java_report["ok"], f"Java {java_fmt} dyn errors: {java_report['errors']}")
                self.assertEqual(java_report["warnings"], [], f"Java {java_fmt} dyn warnings: {java_report['warnings']}")
                self.assertEqual(py_report["metrics"]["dynamic_icons"], java_report["metrics"]["dynamic_icons"])

                def _dyn_paths(archive_path: Path, fmt: str) -> set[str]:
                    cfg = export_themes.FORMATS[fmt]
                    with ZipFile(archive_path) as outer:
                        if cfg["nested"]:
                            extra = {n for n in outer.namelist() if n.endswith(".android.launcher")}
                            with ZipFile(BytesIO(outer.read("icons"))) as inner:
                                dyn = {
                                    n for n in inner.namelist()
                                    if not n.endswith("/") and (n.startswith("fancy_icons/") or n.startswith("dynamic_icons/"))
                                }
                            return dyn | extra
                        return {
                            n for n in outer.namelist()
                            if not n.endswith("/") and n.startswith("icons/dynamic_icon/")
                        }

                self.assertEqual(
                    _dyn_paths(py_out, py_fmt),
                    _dyn_paths(java_out, py_fmt),
                    f"Dynamic asset path mismatch for {py_fmt}",
                )
                if py_fmt == "itz":
                    with ZipFile(py_out) as pz, ZipFile(java_out) as jz:
                        for rel in (
                            "icons/dynamic_icon/com.vivo.weather/manifest.xml",
                            "icons/dynamic_icon/com.vivo.weather/dynamic_weather_degree.png",
                            "icons/dynamic_icon/com.vivo.weather/dynamic_weather_minus.png",
                        ):
                            self.assertEqual(pz.read(rel), jz.read(rel), f"ITZ weather parity mismatch: {rel}")

    def test_python_java_styled_dynamic_parity(self):
        font_path = Path(__file__).resolve().parents[2] / "tusi-icons-studio/studio/dynamic_fonts/silkscreen-bold-digits.ttf"
        if not font_path.is_file():
            self.skipTest("缺少私有工作室测试字体 silkscreen-bold-digits.ttf")
        font_bytes = font_path.read_bytes()
        sample_png_buf = BytesIO()
        Image.new("RGBA", (64, 64), (220, 232, 244, 255)).save(sample_png_buf, "PNG")
        sample_png = sample_png_buf.getvalue()
        fallback_ids = sorted({
            fb["drawable"]
            for vdata in theme_vendors.VENDORS.values()
            for fb in vdata["fallbacks"]
        })
        meta_bytes = (
            b'{"calendarUseBg":true,"calendarAntiAlias":false,"calendarDateColor":"#252328",'
            b'"weatherTextColor":"#252328","weatherPillFill":"#FFFFFEF9",'
            b'"weatherPillBorder":"#252328","weatherPillBorderWidth":2,"weatherPillRadius":0}'
        )
        appfilter_xml = (
            '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
            '  <item component="ComponentInfo{com.miui.weather2/com.miui.weather2.ActivityWeatherMain}" drawable="toast_self"/>\n'
            '</resources>\n'
        )
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            apk_path = tmp_path / "styled_sample.apk"
            with ZipFile(apk_path, "w") as z:
                z.writestr("assets/appfilter.xml", appfilter_xml.encode("utf-8"))
                z.writestr("assets/aliases.tsv", b"")
                for key in set(fallback_ids) | {"toast_self"}:
                    z.writestr(f"res/drawable-nodpi-v4/{key}.png", sample_png)
                for name in (
                    "calendar_bg.png", "clock_dial.png", "clock_hour.png", "clock_minute.png",
                    "weather_bg.png", "weather_sunny.png", "weather_cloudy.png", "weather_overcast.png",
                    "weather_fog.png", "weather_rain.png", "weather_thunder.png", "weather_snow.png",
                ):
                    z.writestr(f"assets/dynamic/{name}", sample_png)
                z.writestr("assets/dynamic/digits.ttf", font_bytes)
                z.writestr("assets/dynamic/meta.json", meta_bytes)

            classes_dir = tmp_path / "classes"
            classes_dir.mkdir()
            driver = tmp_path / "JavaStyledParity.java"
            driver.write_text(
                '''import iconkit.ThemeArchive;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
public class JavaStyledParity {
    public static void main(String[] args) throws Exception {
        File apkFile = new File(args[0]);
        File outDir = new File(args[1]);
        ThemeArchive.Format fmt = ThemeArchive.Format.valueOf(args[2]);
        Map<String, String> base = new LinkedHashMap<>();
        base.put("com.miui.weather2", "toast_self");
        try (ZipFile z = new ZipFile(apkFile)) {
            LinkedHashMap<String, String> exp = ThemeArchive.expandAliases(fmt, base);
            File out = new File(outDir, "java_" + args[2].toLowerCase(Locale.ROOT) + "." + fmt.suffix);
            ThemeArchive.Renderer renderer = new ThemeArchive.Renderer() {
                @Override public void icon(String key, OutputStream os) throws IOException {
                    int sz = fmt.canvas();
                    ImageIO.write(new BufferedImage(sz, sz, BufferedImage.TYPE_INT_ARGB), "png", os);
                }
                @Override public void preview(int off, int cols, int rows, int w, int h, boolean png, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB), png ? "png" : "jpg", os);
                }
                @Override public boolean hasDynamicAsset(String relPath) {
                    return z.getEntry("assets/" + relPath) != null;
                }
                @Override public byte[] readDynamicMeta() throws IOException {
                    try (InputStream is = z.getInputStream(z.getEntry("assets/dynamic/meta.json"))) { return is.readAllBytes(); }
                }
                @Override public byte[] readDynamicFont() throws IOException {
                    try (InputStream is = z.getInputStream(z.getEntry("assets/dynamic/digits.ttf"))) { return is.readAllBytes(); }
                }
                @Override public boolean renderStyledCalendarDay(int day, int size, int inset, OutputStream os) throws IOException {
                    BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
                    java.awt.Graphics2D g = img.createGraphics();
                    g.setColor(new java.awt.Color(220, 120, 60, 255));
                    g.fillRect(inset, inset, size - 2 * inset, size - 2 * inset);
                    g.dispose();
                    ImageIO.write(img, "png", os);
                    return true;
                }
                @Override public boolean renderVivoWeatherSprite(String relPath, int targetSize, int targetInset, OutputStream os) throws IOException {
                    dynamicAsset(relPath, targetSize, targetInset, 0, os);
                    return true;
                }
                @Override public void dynamicAsset(String relPath, int size, int inset, OutputStream os) throws IOException {
                    BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
                    java.awt.Graphics2D g = img.createGraphics();
                    g.setColor(new java.awt.Color(220, 120, 60, 255));
                    g.fillRect(inset, inset, size - 2 * inset, size - 2 * inset);
                    g.dispose();
                    ImageIO.write(img, "png", os);
                }
            };
            try (OutputStream os = new FileOutputStream(out)) {
                ThemeArchive.write(os, fmt, "StyledDyn", "StyledDyn", "Brhiza", "1.0.0", ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION, exp, renderer, outDir, null, true);
            }
        }
    }
}
''',
                encoding="utf-8",
            )
            subprocess.run(
                ["javac", "--release", "11", "-encoding", "UTF-8", "-d", classes_dir,
                 *(ROOT / "framework/src/iconkit").glob("*.java"), driver],
                check=True,
            )
            for py_fmt, java_fmt in (("mtz", "MTZ"), ("hwt", "HWT"), ("hnt", "HNT"), ("itz", "ITZ")):
                py_out = tmp_path / f"py_styled.{py_fmt}"
                subprocess.run(
                    [sys.executable, str(ROOT / "framework/export_themes.py"),
                     str(apk_path), str(py_out),
                     "--title", "StyledDyn", "--version", "1.0.0", "--author", "Brhiza", "--dynamic-icons"],
                    check=True, capture_output=True,
                )
                subprocess.run(
                    ["java", "-ea", "-cp", str(classes_dir), "JavaStyledParity",
                     str(apk_path), str(tmp_path), java_fmt],
                    check=True,
                )
                java_out = tmp_path / f"java_{java_fmt.lower()}.{py_fmt}"
                py_rep = audit_themes.audit_theme(py_out, fmt=py_fmt)
                java_rep = audit_themes.audit_theme(java_out, fmt=py_fmt)
                self.assertTrue(py_rep["ok"], f"py {py_fmt}: {py_rep['errors']}")
                self.assertTrue(java_rep["ok"], f"java {java_fmt}: {java_rep['errors']}")
                if py_fmt == "mtz":
                    with ZipFile(py_out) as pz, ZipFile(java_out) as jz:
                        with ZipFile(BytesIO(pz.read("icons"))) as pi, ZipFile(BytesIO(jz.read("icons"))) as ji:
                            self.assertEqual(
                                pi.read("fancy_icons/com.miui.weather2/manifest.xml"),
                                ji.read("fancy_icons/com.miui.weather2/manifest.xml"),
                            )
                            self.assertEqual(
                                pi.read("fancy_icons/com.miui.weather2/digits.ttf"),
                                ji.read("fancy_icons/com.miui.weather2/digits.ttf"),
                            )
                elif py_fmt in ("hwt", "hnt"):
                    launcher = "com.hihonor.android.launcher" if py_fmt == "hnt" else "com.huawei.android.launcher"
                    with ZipFile(py_out) as pz, ZipFile(java_out) as jz:
                        self.assertNotIn(launcher, pz.namelist())
                        self.assertNotIn(launcher, jz.namelist())
                elif py_fmt == "itz":
                    with ZipFile(py_out) as pz, ZipFile(java_out) as jz:
                        py_dyn = {n for n in pz.namelist() if n.startswith("icons/dynamic_icon/")}
                        java_dyn = {n for n in jz.namelist() if n.startswith("icons/dynamic_icon/")}
                        self.assertEqual(py_dyn, java_dyn, "ITZ OS4/OS7 dynamic_icon entry mismatch between Python and Java")
                        self.assertIn("icons/dynamic_icon/com.android.BBKClock/clock_dial_2x2_0.png", py_dyn)
                        self.assertIn("icons/dynamic_icon/com.android.BBKClock/dark/clock_dial_center_2x2.png", py_dyn)
                        self.assertIn("icons/dynamic_icon/com.bbk.calendar/calendar_bg_1x1_0.png", py_dyn)
                        self.assertIn("icons/dynamic_icon/com.vivo.weather/dark/dynamic_weather_sun_1x1.png", py_dyn)

    def test_python_java_full_theme_parity_and_audit(self):
        theme_meta = (
            '{"schemaVersion":1,"style":"toast","displayName":"吐司拟物主题",'
            '"palette":{"accent":"#C86432","qsActiveBg":"#C86432","folderBgLight":"#CCFAF3E8"},'
            '"lockscreen":{"clockColor":"#FFF8EE","dateColor":"#E8D9C5","unlockHint":"上滑解锁","styleVariant":"skeuo"},'
            '"launcher":{"folderCornerRadius":22,"indicatorActive":"#C86432"}}'
        ).encode("utf-8")
        wall_buf = BytesIO()
        Image.new("RGB", (320, 640), (242, 232, 218)).save(wall_buf, "WEBP", quality=80)
        wall_webp = wall_buf.getvalue()
        land_buf = BytesIO()
        Image.new("RGB", (640, 400), (238, 226, 210)).save(land_buf, "WEBP", quality=80)
        land_webp = land_buf.getvalue()
        ui_buf = BytesIO()
        Image.new("RGBA", (96, 96), (200, 100, 50, 220)).save(ui_buf, "PNG")
        ui_png = ui_buf.getvalue()
        fallback_ids = sorted({
            fb["drawable"]
            for vdata in theme_vendors.VENDORS.values()
            for fb in vdata["fallbacks"]
        })
        appfilter_xml = (
            '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
            '  <item component="ComponentInfo{com.demo.app/com.demo.app.Main}" drawable="toast_self"/>\n'
            '</resources>\n'
        )
        theme_files = {
            "theme/theme.json": theme_meta,
            "theme/wallpaper_home_light.webp": wall_webp,
            "theme/wallpaper_home_dark.webp": wall_webp,
            "theme/wallpaper_lock.webp": wall_webp,
            "theme/wallpaper_land.webp": land_webp,
            **{f"theme/{n}": ui_png for n in (
                "folder_bg.png", "folder_bg_dark.png", "indicator_active.png", "indicator_inactive.png",
                "qs_tile_on.png", "qs_tile_off.png", "qs_tile_off_dark.png", "status_battery_frame.png",
                "lock_clock_frame.png", "lock_badge.png", "lock_charge_icon.png",
                "clock_dial_day.png", "clock_hand_hour.png", "clock_hand_minute.png", "clock_hand_second.png",
                "dial_btn.png", "dial_btn_dark.png", "dial_call.png",
                "mms_bubble_out.png", "mms_bubble_in.png",
                *(f"status_wifi_{i}.png" for i in range(5)),
                *(f"status_signal_{i}.png" for i in range(5)),
            )},
            **{f"theme/settings/{k}.png": ui_png for k in (
                "wifi", "bt", "display", "sound", "battery", "storage", "security", "about"
            )},
        }
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            apk_path = tmp_path / "full_parity.apk"
            with ZipFile(apk_path, "w") as z:
                z.writestr("assets/appfilter.xml", appfilter_xml.encode("utf-8"))
                z.writestr("assets/aliases.tsv", b"")
                for key in set(fallback_ids) | {"toast_self"}:
                    z.writestr(f"res/drawable-nodpi-v4/{key}.png", ui_png)
                for rel, raw in theme_files.items():
                    z.writestr(f"assets/{rel}", raw)

            classes_dir = tmp_path / "classes"
            classes_dir.mkdir()
            driver = tmp_path / "JavaFullParity.java"
            driver.write_text(
                '''import iconkit.ThemeArchive;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
public class JavaFullParity {
    public static void main(String[] args) throws Exception {
        File apkFile = new File(args[0]);
        File outDir = new File(args[1]);
        ThemeArchive.Format fmt = ThemeArchive.Format.valueOf(args[2]);
        Map<String, String> base = new LinkedHashMap<>();
        base.put("com.demo.app", "toast_self");
        try (ZipFile z = new ZipFile(apkFile)) {
            Set<String> avail = new HashSet<>();
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                String n = en.nextElement().getName();
                if (n.startsWith("res/drawable-nodpi-v4/") && n.endsWith(".png")) {
                    avail.add(n.substring("res/drawable-nodpi-v4/".length(), n.length() - 4));
                }
            }
            LinkedHashMap<String, String> supp = ThemeArchive.supplementSystemSlots(
                fmt, base, id -> avail.contains(id) ? id : null, null);
            LinkedHashMap<String, String> exp = ThemeArchive.expandAliases(fmt, supp);
            File out = new File(outDir, "java_full_" + args[2].toLowerCase(Locale.ROOT) + "." + fmt.suffix);
            ThemeArchive.Renderer renderer = new ThemeArchive.Renderer() {
                @Override public void icon(String key, OutputStream os) throws IOException {
                    int sz = fmt.canvas();
                    ImageIO.write(new BufferedImage(sz, sz, BufferedImage.TYPE_INT_ARGB), "png", os);
                }
                @Override public void preview(int off, int cols, int rows, int w, int h, boolean png, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB), png ? "png" : "jpg", os);
                }
                @Override public boolean hasFullThemeAsset(String relPath) {
                    return z.getEntry("assets/" + relPath) != null;
                }
                @Override public byte[] readFullThemeMeta() throws IOException {
                    try (InputStream is = z.getInputStream(z.getEntry("assets/theme/theme.json"))) { return is.readAllBytes(); }
                }
                @Override public byte[] readFullThemeAssetBytes(String relPath) throws IOException {
                    ZipEntry e = z.getEntry("assets/" + relPath);
                    if (e == null) return null;
                    try (InputStream is = z.getInputStream(e)) { return is.readAllBytes(); }
                }
                @Override public void themeImage(String relPath, int w, int h, boolean png, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB), png ? "png" : "jpg", os);
                }
                @Override public void renderFullPreview(String kind, int w, int h, boolean png, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB), png ? "png" : "jpg", os);
                }
            };
            try (OutputStream os = new FileOutputStream(out)) {
                ThemeArchive.write(os, fmt, "FullParity", "FullParity", "Brhiza", "1.0.0", ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION, exp, renderer, outDir, null, false, true);
            }
        }
    }
}
''',
                encoding="utf-8",
            )
            subprocess.run(
                ["javac", "--release", "11", "-encoding", "UTF-8", "-d", classes_dir,
                 *(ROOT / "framework/src/iconkit").glob("*.java"), driver],
                check=True,
            )
            for py_fmt, java_fmt in (("itz", "ITZ"), ("hwt", "HWT"), ("hnt", "HNT"), ("mtz", "MTZ"), ("theme", "COLOR")):
                py_out = tmp_path / f"py_full.{py_fmt}"
                subprocess.run(
                    [sys.executable, str(ROOT / "framework/export_themes.py"),
                     str(apk_path), str(py_out),
                     "--title", "FullParity", "--version", "1.0.0", "--author", "Brhiza", "--full-theme"],
                    check=True, capture_output=True,
                )
                subprocess.run(
                    ["java", "-ea", "-cp", str(classes_dir), "JavaFullParity",
                     str(apk_path), str(tmp_path), java_fmt],
                    check=True,
                )
                java_out = tmp_path / f"java_full_{java_fmt.lower()}.{py_fmt}"
                py_rep = audit_themes.audit_theme(py_out, fmt=py_fmt)
                java_rep = audit_themes.audit_theme(java_out, fmt=py_fmt)
                self.assertTrue(py_rep["ok"], f"py full {py_fmt}: {py_rep['errors']}")
                self.assertEqual(py_rep["warnings"], [], f"py full {py_fmt} warnings: {py_rep['warnings']}")
                self.assertTrue(java_rep["ok"], f"java full {java_fmt}: {java_rep['errors']}")
                self.assertEqual(java_rep["warnings"], [], f"java full {java_fmt} warnings: {java_rep['warnings']}")
                self.assertEqual(py_rep["metrics"]["full_theme_modules"], java_rep["metrics"]["full_theme_modules"])

                with ZipFile(py_out) as pz, ZipFile(java_out) as jz:
                    self.assertEqual(set(pz.namelist()), set(jz.namelist()), f"Full theme outer entries mismatch for {py_fmt}")
                    for outer_xml in ("unlock/theme.xml", "unlock/lockscreen/manifest.xml"):
                        if outer_xml in pz.namelist():
                            self.assertEqual(pz.read(outer_xml), jz.read(outer_xml), f"XML mismatch {py_fmt}:{outer_xml}")
                    for mod in (
                        "assets", "miui.systemui.plugin", "com.miui.home", "com.miui.securitycenter",
                        "framework-miui-res", "framework-res-hwext", "framework-res-hnext",
                        "com.huawei.android.launcher", "com.hihonor.android.launcher",
                        "com.hihonor.filemanager", "com.hihonor.deskclock", "com.hihonor.calendar",
                        "com.hihonor.notepad", "com.hihonor.phone.recorder", "com.hihonor.photos",
                        "com.hihonor.systemmanager", "com.hihonor.phoneservice", "com.hihonor.health",
                        "com.hihonor.magichome", "com.hihonor.parentcontrol", "com.hihonor.assistant",
                        "com.android.systemui.notification",
                        "com.coloros.alarmclock", "com.coloros.calculator", "com.coloros.calendar",
                        "com.coloros.filemanager", "com.coloros.note", "com.coloros.weather2",
                        "com.coloros.phonemanager", "com.coloros.gallery3d", "com.oplus.battery",
                        "com.oplus.notificationmanager", "clock_2x4", "clock_2x2",
                        "com.android.systemui", "com.vivo.systemuiplugin", "com.android.settings", "com.android.contacts",
                        "com.huawei.contacts", "com.hihonor.contacts", "com.android.mms", "com.hihonor.mms",
                        "com.android.phone", "com.android.server.telecom", "com.huawei.phone.recorder",
                        "com.android.dialer", "com.android.incallui", "com.android.launcher",
                        "com.android.filemanager", "com.android.fileexplorer", "com.android.BBKClock", "com.android.deskclock",
                        "com.android.calendar", "com.miui.calculator", "com.miui.notes",
                        "com.miui.weather2", "com.android.thememanager", "com.miui.gallery",
                        "com.miui.powerkeeper", "com.bbk.launcher2", "com.vivo.puresearch",
                        "com.vivo.timerwidget", "com.vivo.widget.gallery", "com.vivo.card",
                        "com.vivo.notes", "com.android.notes", "com.vivo.gallery", "com.vivo.browser",
                        "com.android.bbkmusic", "com.bbk.calendar", "com.vivo.soundrecorder",
                        "com.android.bbksoundrecorder", "com.iqoo.secure", "com.vivo.imanager",
                        "com.vivo.musicwidgetmix", "com.vivo.widgetweather",
                        "com.vivo.doubletimezoneclock", "com.vivo.widget.timemanager",
                        "com.vivo.originui.aar", "com.vivo.originui", "originui",
                        "com.vivo.wallet", "com.android.bbkcalculator", "com.vivo.weather",
                        "com.android.packageinstaller", "vivo", "framework-res", "lockscreen",
                    ):
                        if mod in pz.namelist():
                            with ZipFile(BytesIO(pz.read(mod))) as pm, ZipFile(BytesIO(jz.read(mod))) as jm:
                                self.assertEqual(set(pm.namelist()), set(jm.namelist()), f"Nested entries mismatch for {py_fmt}:{mod}")
                                for xml_name in pm.namelist():
                                    if xml_name.endswith(".xml"):
                                        self.assertEqual(pm.read(xml_name), jm.read(xml_name), f"XML mismatch {py_fmt}:{mod}/{xml_name}")
                    if py_fmt == "itz":
                        with ZipFile(BytesIO(pz.read("lockscreen"))) as pl, ZipFile(BytesIO(jz.read("lockscreen"))) as jl:
                            with ZipFile(BytesIO(pl.read("lockscreen.itz"))) as pi, ZipFile(BytesIO(jl.read("lockscreen.itz"))) as ji:
                                self.assertEqual(pi.read("description.xml"), ji.read("description.xml"), "XML mismatch itz:lockscreen.itz/description.xml")
                                with ZipFile(BytesIO(pi.read("lockscreen/1720772889149.zip"))) as pin, ZipFile(BytesIO(ji.read("lockscreen/1720772889149.zip"))) as jin:
                                    self.assertEqual(pin.read("manifest.xml"), jin.read("manifest.xml"), "XML mismatch itz:lockscreen/manifest.xml")

    def test_v9_control_center_python_java_parity(self):
        theme_meta = (
            '{"schemaVersion":1,"style":"liuli","displayName":"吐司琉璃主题",'
            '"palette":{"accent":"#2E86AB","accentSecondary":"#1B5E7A",'
            '"surfaceLight":"#F0F7FA","surfaceCardLight":"#FFFFFF","textPrimaryDark":"#EAF6FA",'
            '"qsActiveBg":"#2E86AB","folderBgLight":"#CCF0F7FA"},'
            '"lockscreen":{"clockColor":"#FFFFFF","dateColor":"#DCEEF5","unlockHint":"上滑解锁","styleVariant":"glass"},'
            '"launcher":{"folderCornerRadius":22,"indicatorActive":"#2E86AB"}}'
        ).encode("utf-8")
        wall_buf = BytesIO()
        Image.new("RGB", (320, 640), (242, 232, 218)).save(wall_buf, "WEBP", quality=80)
        land_buf = BytesIO()
        Image.new("RGB", (640, 400), (238, 226, 210)).save(land_buf, "WEBP", quality=80)
        webp_buf = BytesIO()
        Image.new("RGBA", (32, 32), (200, 90, 40, 255)).save(webp_buf, "WEBP", lossless=True)
        png_off_buf = BytesIO()
        Image.new("RGBA", (32, 32), (74, 63, 53, 255)).save(png_off_buf, "PNG")
        png_vol_buf = BytesIO()
        Image.new("RGBA", (32, 32), (10, 20, 30, 255)).save(png_vol_buf, "PNG")
        png_music_buf = BytesIO()
        Image.new("RGBA", (32, 32), (235, 245, 250, 255)).save(png_music_buf, "PNG")
        png_footer_buf = BytesIO()
        Image.new("RGBA", (32, 32), (220, 238, 246, 255)).save(png_footer_buf, "PNG")
        png_power_buf = BytesIO()
        Image.new("RGBA", (32, 32), (46, 134, 171, 255)).save(png_power_buf, "PNG")
        assets = {
            "theme/theme.json": theme_meta,
            "theme/wallpaper_home_light.webp": wall_buf.getvalue(),
            "theme/wallpaper_home_dark.webp": wall_buf.getvalue(),
            "theme/wallpaper_lock.webp": wall_buf.getvalue(),
            "theme/wallpaper_land.webp": land_buf.getvalue(),
            # Legacy qs/cc/focus assets must be ignored identically by Python and Java.
            "theme/qs/qs_wifi_on.webp": webp_buf.getvalue(),
            "theme/qs/qs_wifi_off.png": png_off_buf.getvalue(),
            "theme/focus/sleep_on.webp": webp_buf.getvalue(),
            "theme/focus/sleep_off.png": png_off_buf.getvalue(),
            "theme/cc/cc_setting.png": png_off_buf.getvalue(),
            "theme/cc/cc_volume_speaker.png": png_off_buf.getvalue(),
            # Kept assets
            "theme/qs_music_tile_bg.png": png_music_buf.getvalue(),
            "theme/footer_volume_bg.png": png_footer_buf.getvalue(),
            "theme/vol/vol_media_light.png": png_vol_buf.getvalue(),
            "theme/vol/vol_media_mute_light.png": png_vol_buf.getvalue(),
            **{f"theme/power/{pk}.png": png_power_buf.getvalue() for pk in ("reboot", "shutdown", "sos", "update")},
        }
        fallback_ids = sorted({
            fb["drawable"]
            for vdata in theme_vendors.VENDORS.values()
            for fb in vdata["fallbacks"]
        })
        appfilter_xml = (
            '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
            '  <item component="ComponentInfo{com.demo.app/com.demo.app.Main}" drawable="toast_self"/>\n'
            '</resources>\n'
        )
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            apk_path = tmp_path / "v81_parity.apk"
            with ZipFile(apk_path, "w") as z:
                z.writestr("assets/appfilter.xml", appfilter_xml.encode("utf-8"))
                z.writestr("assets/aliases.tsv", b"")
                for key in set(fallback_ids) | {"toast_self"}:
                    z.writestr(f"res/drawable-nodpi-v4/{key}.png", png_off_buf.getvalue())
                for rel, raw in assets.items():
                    z.writestr(f"assets/{rel}", raw)
            classes_dir = tmp_path / "classes"
            classes_dir.mkdir()
            driver = tmp_path / "JavaV81Parity.java"
            driver.write_text(
                '''import iconkit.ThemeArchive;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
public class JavaV81Parity {
    public static void main(String[] args) throws Exception {
        File apkFile = new File(args[0]);
        File outDir = new File(args[1]);
        ThemeArchive.Format fmt = ThemeArchive.Format.ITZ;
        Map<String, String> base = new LinkedHashMap<>();
        base.put("com.demo.app", "toast_self");
        try (ZipFile z = new ZipFile(apkFile)) {
            LinkedHashMap<String, String> exp = ThemeArchive.expandAliases(fmt, base);
            File out = new File(outDir, "java_v81.itz");
            ThemeArchive.Renderer renderer = new ThemeArchive.Renderer() {
                @Override public void icon(String key, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(fmt.canvas(), fmt.canvas(), BufferedImage.TYPE_INT_ARGB), "png", os);
                }
                @Override public void preview(int off, int cols, int rows, int w, int h, boolean png, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB), png ? "png" : "jpg", os);
                }
                @Override public boolean hasFullThemeAsset(String relPath) { return z.getEntry("assets/" + relPath) != null; }
                @Override public byte[] readFullThemeMeta() throws IOException {
                    try (InputStream is = z.getInputStream(z.getEntry("assets/theme/theme.json"))) { return is.readAllBytes(); }
                }
                @Override public byte[] readFullThemeAssetBytes(String relPath) throws IOException {
                    ZipEntry e = z.getEntry("assets/" + relPath);
                    if (e == null) return null;
                    try (InputStream is = z.getInputStream(e)) { return is.readAllBytes(); }
                }
                @Override public void themeImage(String relPath, int w, int h, boolean png, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB), png ? "png" : "jpg", os);
                }
                @Override public void renderFullPreview(String kind, int w, int h, boolean png, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB), png ? "png" : "jpg", os);
                }
            };
            try (OutputStream os = new FileOutputStream(out)) {
                ThemeArchive.write(os, fmt, "V81Parity", "V81Parity", "Brhiza", "1.0.0", ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION, exp, renderer, outDir, null, false, true);
            }
        }
    }
}
''',
                encoding="utf-8",
            )
            subprocess.run(
                ["javac", "--release", "11", "-encoding", "UTF-8", "-d", classes_dir,
                 *(ROOT / "framework/src/iconkit").glob("*.java"), driver],
                check=True,
            )
            py_out = tmp_path / "py_v81.itz"
            subprocess.run(
                [sys.executable, str(ROOT / "framework/export_themes.py"),
                 str(apk_path), str(py_out),
                 "--title", "V81Parity", "--version", "1.0.0", "--author", "Brhiza", "--full-theme"],
                check=True, capture_output=True,
            )
            subprocess.run(["java", "-ea", "-cp", str(classes_dir), "JavaV81Parity", str(apk_path), str(tmp_path)], check=True)
            java_out = tmp_path / "java_v81.itz"
            py_rep = audit_themes.audit_theme(py_out, fmt="itz")
            java_rep = audit_themes.audit_theme(java_out, fmt="itz")
            self.assertTrue(py_rep["ok"], f"py v81: {py_rep['errors']}")
            self.assertTrue(java_rep["ok"], f"java v81: {java_rep['errors']}")
            with ZipFile(py_out) as pz, ZipFile(java_out) as jz:
                for mod in ("com.vivo.systemuiplugin", "com.android.systemui"):
                    with ZipFile(BytesIO(pz.read(mod))) as pm, ZipFile(BytesIO(jz.read(mod))) as jm:
                        self.assertEqual(set(pm.namelist()), set(jm.namelist()), f"v9 entry mismatch in {mod}")
                        for fn in pm.namelist():
                            if mod == "com.vivo.systemuiplugin":
                                self.assertFalse(
                                    fn.startswith(("vivo_super_qs_", "vivo_quick_settings_", "vivo_qs_focus_mode_", "qs_control_center_music_icon_")),
                                    f"v9 forbidden plugin entry: {fn}",
                                )
                            elif mod == "com.android.systemui":
                                self.assertFalse(fn.startswith("vivo_qs_focus_mode_"), f"v9 forbidden sysui entry: {fn}")
                            if fn.endswith(".xml"):
                                self.assertEqual(pm.read(fn), jm.read(fn), f"v9 xml mismatch in {mod}/{fn}")
                            elif fn.endswith((".png", ".webp")):
                                if mod == "com.vivo.systemuiplugin" or (
                                    not fn.endswith(".9.png")
                                    and not fn.startswith((
                                        "vivo_battery_", "vivo_save_mode_battery_",
                                        "vivo_wifi_", "vivo_double_wifi_", "vivo_deputy_wifi_",
                                        "vivo_triple_wifi_", "vivo_unavailable_wifi_", "vivo_vowifi_",
                                        "vivo_signal_", "vivo_stat_sys_", "vivo_alarm_", "vivo_bluetooth_",
                                        "vivo_vpn_", "vivo_headset_", "vivo_hd_", "vivo_volte",
                                        "stat_sys_",
                                    ))
                                ):
                                    self.assertEqual(pm.read(fn), jm.read(fn), f"v9 byte mismatch in {mod}/{fn}")
                                else:
                                    # Procedurally rendered PNGs differ in zlib compression level between Pillow/zlib and Java Deflater.
                                    with Image.open(BytesIO(pm.read(fn))) as pi, Image.open(BytesIO(jm.read(fn))) as ji:
                                        self.assertEqual(pi.size, ji.size, f"v9 size mismatch in {mod}/{fn}")
                                        if fn.endswith(".png") and not fn.endswith(".9.png"):
                                            self.assertEqual(
                                                pi.convert("RGBA").tobytes(),
                                                ji.convert("RGBA").tobytes(),
                                                f"v12.3 pixel mismatch in {mod}/{fn}",
                                            )

    def test_v12_2_accent_dark_python_java_parity(self):
        mac_meta = (
            '{"schemaVersion":1,"style":"mac84","displayName":"Mac84",'
            '"palette":{"accent":"#000000","accentSecondary":"#555555","accentPressed":"#222222",'
            '"accentDark":"#FFFFFF","accentPressedDark":"#CCCCCC",'
            '"surfaceLight":"#FFFFFF","surfaceDark":"#000000",'
            '"surfaceCardLight":"#FFFFFF","surfaceCardDark":"#000000",'
            '"textPrimaryLight":"#000000","textPrimaryDark":"#FFFFFF",'
            '"textSecondaryLight":"#000000","textSecondaryDark":"#FFFFFF",'
            '"qsActiveBg":"#000000","qsIconActive":"#FFFFFF",'
            '"mmsBubbleOut":"#000000","mmsBubbleOutText":"#FFFFFF"}}'
        ).encode("utf-8")
        wall_buf = BytesIO()
        Image.new("RGB", (320, 640), (255, 255, 255)).save(wall_buf, "WEBP", quality=80)
        land_buf = BytesIO()
        Image.new("RGB", (640, 400), (255, 255, 255)).save(land_buf, "WEBP", quality=80)
        png_buf = BytesIO()
        Image.new("RGBA", (32, 32), (0, 0, 0, 255)).save(png_buf, "PNG")
        assets = {
            "theme/theme.json": mac_meta,
            "theme/wallpaper_home_light.webp": wall_buf.getvalue(),
            "theme/wallpaper_home_dark.webp": wall_buf.getvalue(),
            "theme/wallpaper_lock.webp": wall_buf.getvalue(),
            "theme/wallpaper_land.webp": land_buf.getvalue(),
        }
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            apk_path = tmp_path / "mac84_parity.apk"
            with ZipFile(apk_path, "w") as z:
                z.writestr(
                    "assets/appfilter.xml",
                    b'<resources><item component="ComponentInfo{com.demo.app/com.demo.app.Main}" drawable="toast_self"/></resources>',
                )
                z.writestr("assets/aliases.tsv", b"")
                z.writestr("res/drawable-nodpi-v4/toast_self.png", png_buf.getvalue())
                for rel, raw in assets.items():
                    z.writestr(f"assets/{rel}", raw)
            classes_dir = tmp_path / "classes"
            classes_dir.mkdir()
            driver = tmp_path / "JavaMac84Parity.java"
            driver.write_text(
                '''import iconkit.ThemeArchive;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
public class JavaMac84Parity {
    public static void main(String[] args) throws Exception {
        File apkFile = new File(args[0]);
        File outDir = new File(args[1]);
        ThemeArchive.Format fmt = ThemeArchive.Format.valueOf(args[2]);
        Map<String, String> base = new LinkedHashMap<>();
        base.put("com.demo.app", "toast_self");
        try (ZipFile z = new ZipFile(apkFile)) {
            LinkedHashMap<String, String> exp = ThemeArchive.expandAliases(fmt, base);
            File out = new File(outDir, "java_mac84_" + args[2].toLowerCase(Locale.ROOT) + "." + args[3]);
            ThemeArchive.Renderer renderer = new ThemeArchive.Renderer() {
                @Override public void icon(String key, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(fmt.canvas(), fmt.canvas(), BufferedImage.TYPE_INT_ARGB), "png", os);
                }
                @Override public void preview(int off, int cols, int rows, int w, int h, boolean png, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB), png ? "png" : "jpg", os);
                }
                @Override public boolean hasFullThemeAsset(String relPath) { return z.getEntry("assets/" + relPath) != null; }
                @Override public byte[] readFullThemeMeta() throws IOException {
                    try (InputStream is = z.getInputStream(z.getEntry("assets/theme/theme.json"))) { return is.readAllBytes(); }
                }
                @Override public byte[] readFullThemeAssetBytes(String relPath) throws IOException {
                    ZipEntry e = z.getEntry("assets/" + relPath);
                    if (e == null) return null;
                    try (InputStream is = z.getInputStream(e)) { return is.readAllBytes(); }
                }
                @Override public void themeImage(String relPath, int w, int h, boolean png, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB), png ? "png" : "jpg", os);
                }
                @Override public void renderFullPreview(String kind, int w, int h, boolean png, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB), png ? "png" : "jpg", os);
                }
            };
            try (OutputStream os = new FileOutputStream(out)) {
                ThemeArchive.write(os, fmt, "Mac84", "Mac84", "Brhiza", "1.0.0", ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION, exp, renderer, outDir, null, false, true);
            }
        }
    }
}
''',
                encoding="utf-8",
            )
            subprocess.run(
                ["javac", "--release", "11", "-encoding", "UTF-8", "-d", classes_dir,
                 *(ROOT / "framework/src/iconkit").glob("*.java"), driver],
                check=True,
            )
            for py_fmt, java_fmt, check_mods in (
                ("itz", "ITZ", ("vivo", "com.vivo.systemuiplugin", "com.vivo.timerwidget", "com.vivo.devicepower", "com.android.mms")),
                ("mtz", "MTZ", ("com.android.settings", "com.android.systemui", "miui.systemui.plugin", "com.miui.notes", "com.android.calendar")),
                ("hnt", "HNT", ("framework-res-hnext", "com.hihonor.contacts", "com.hihonor.mms", "com.hihonor.calendar", "com.hihonor.assistant")),
            ):
                py_out = tmp_path / f"py_mac84.{py_fmt}"
                subprocess.run(
                    [sys.executable, str(ROOT / "framework/export_themes.py"),
                     str(apk_path), str(py_out),
                     "--title", "Mac84", "--version", "1.0.0", "--author", "Brhiza", "--full-theme"],
                    check=True, capture_output=True,
                )
                subprocess.run(["java", "-ea", "-cp", str(classes_dir), "JavaMac84Parity", str(apk_path), str(tmp_path), java_fmt, py_fmt], check=True)
                java_out = tmp_path / f"java_mac84_{java_fmt.lower()}.{py_fmt}"
                self.assertTrue(audit_themes.audit_theme(py_out, fmt=py_fmt)["ok"])
                self.assertTrue(audit_themes.audit_theme(java_out, fmt=py_fmt)["ok"])
                with ZipFile(py_out) as pz, ZipFile(java_out) as jz:
                    for mod in check_mods:
                        with ZipFile(BytesIO(pz.read(mod))) as pm, ZipFile(BytesIO(jz.read(mod))) as jm:
                            for xn in pm.namelist():
                                if xn.endswith(".xml"):
                                    self.assertEqual(pm.read(xn), jm.read(xn), f"mac84 xml mismatch {py_fmt}:{mod}/{xn}")

    def test_v12_3_statusbar_pixel_parity_all_families(self):
        sys.path.insert(0, str(ROOT / "framework"))
        import theme_statusbar as tsb

        styles = ("toast", "sugar", "dotmatrix", "braun", "blackgold", "line", "origami", "sketch")
        with tempfile.TemporaryDirectory() as td:
            tmp_path = Path(td)
            classes_dir = tmp_path / "classes"
            classes_dir.mkdir()
            driver = tmp_path / "JavaSbParity.java"
            driver.write_text(
                r'''
import iconkit.ThemeStatusBar;
import java.nio.file.Files;
import java.nio.file.Path;

public class JavaSbParity {
    public static void main(String[] args) throws Exception {
        Path out = Path.of(args[0]);
        for (int i = 1; i < args.length; i++) {
            String st = args[i];
            Files.write(out.resolve(st + "_bat_charge.png"),
                ThemeStatusBar.renderBattery(13, false, "charge", st, "#FF261E18"));
            Files.write(out.resolve(st + "_bat_flash.png"),
                ThemeStatusBar.renderBattery(16, true, "flash", st, "#FF261E18"));
            Files.write(out.resolve(st + "_bat_pin_chg.png"),
                ThemeStatusBar.renderBattery(10, false, "percent_in_charge", st, "#FF261E18"));
            Files.write(out.resolve(st + "_wifi3.png"),
                ThemeStatusBar.renderWifi(3, st, false, false, false, 42, 30));
            Files.write(out.resolve(st + "_wifi_dbl.png"),
                ThemeStatusBar.renderWifi(2, st, false, true, false, 42, 30));
            Files.write(out.resolve(st + "_sig4.png"),
                ThemeStatusBar.renderSignal(3, st, false, 4, false, 36, 30));
            Files.write(out.resolve(st + "_sig5.png"),
                ThemeStatusBar.renderSignal(4, st, false, 5, false, 36, 30));
            Files.write(out.resolve(st + "_alarm.png"),
                ThemeStatusBar.renderCompanion("alarm", st, false, 30, 30));
            Files.write(out.resolve(st + "_bt_conn.png"),
                ThemeStatusBar.renderCompanion("bt_connected", st, false, 18, 30));
            Files.write(out.resolve(st + "_hd.png"),
                ThemeStatusBar.renderCompanion("hd", st, false, 30, 30));
        }
    }
}
''',
                encoding="utf-8",
            )
            # Compile with package access helper or move JavaSbParity into package iconkit
            driver.write_text(
                "package iconkit;\n" + driver.read_text(encoding="utf-8").replace("import iconkit.ThemeStatusBar;\n", ""),
                encoding="utf-8",
            )
            subprocess.run(
                ["javac", "--release", "11", "-encoding", "UTF-8", "-d", classes_dir,
                 *(ROOT / "framework/src/iconkit").glob("*.java"), driver],
                check=True,
            )
            subprocess.run(["java", "-ea", "-cp", str(classes_dir), "iconkit.JavaSbParity", str(tmp_path), *styles], check=True)
            for st in styles:
                checks = (
                    (f"{st}_bat_charge.png", tsb.render_battery(13, False, "charge", st, "#FF261E18")),
                    (f"{st}_bat_flash.png", tsb.render_battery(16, True, "flash", st, "#FF261E18")),
                    (f"{st}_bat_pin_chg.png", tsb.render_battery(10, False, "percent_in_charge", st, "#FF261E18")),
                    (f"{st}_wifi3.png", tsb.render_wifi(3, st, dark=False, double_wifi=False, unavailable=False)),
                    (f"{st}_wifi_dbl.png", tsb.render_wifi(2, st, dark=False, double_wifi=True, unavailable=False)),
                    (f"{st}_sig4.png", tsb.render_signal(3, st, dark=False, total_bars=4)),
                    (f"{st}_sig5.png", tsb.render_signal(4, st, dark=False, total_bars=5)),
                    (f"{st}_alarm.png", tsb.render_companion("alarm", st, dark=False, w=30)),
                    (f"{st}_bt_conn.png", tsb.render_companion("bt_connected", st, dark=False, w=18)),
                    (f"{st}_hd.png", tsb.render_companion("hd", st, dark=False, w=30)),
                )
                for fn, py_png in checks:
                    java_png = (tmp_path / fn).read_bytes()
                    with Image.open(BytesIO(py_png)) as pi, Image.open(BytesIO(java_png)) as ji:
                        self.assertEqual(pi.size, ji.size, f"size mismatch {fn}")
                        self.assertEqual(pi.convert("RGBA").tobytes(), ji.convert("RGBA").tobytes(), f"pixel mismatch {fn}")

    def test_v12_5_new_assets_python_java_parity(self):
        """Ensure all 15 v12.5 assets stay 1:1 wired across Python & Java for all 5 vendors."""
        theme_meta = (
            '{"schemaVersion":1,"style":"toast","displayName":"吐司拟物主题",'
            '"palette":{"accent":"#C86432","qsActiveBg":"#C86432","folderBgLight":"#CCFAF3E8",'
            '"surfaceCardLight":"#FFF8F0","surfaceCardDark":"#26211D"},'
            '"lockscreen":{"clockColor":"#FFF8EE","dateColor":"#E8D9C5","unlockHint":"上滑解锁","styleVariant":"skeuo"},'
            '"launcher":{"folderCornerRadius":22,"indicatorActive":"#C86432"}}'
        ).encode("utf-8")
        wall_buf = BytesIO()
        Image.new("RGB", (320, 640), (242, 232, 218)).save(wall_buf, "WEBP", quality=80)
        wall_webp = wall_buf.getvalue()
        land_buf = BytesIO()
        Image.new("RGB", (640, 400), (238, 226, 210)).save(land_buf, "WEBP", quality=80)
        land_webp = land_buf.getvalue()
        rgba_cache: dict[tuple[int, int, str], bytes] = {}

        def solid(w: int, h: int, mode: str = "RGBA") -> bytes:
            key = (w, h, mode)
            if key not in rgba_cache:
                buf = BytesIO()
                col = (200, 100, 50) if mode == "RGB" else (200, 100, 50, 220)
                Image.new(mode, (w, h), col).save(buf, "PNG")
                rgba_cache[key] = buf.getvalue()
            return rgba_cache[key]

        new_assets = {
            "theme/widget_weather_card.png": solid(480, 240),
            "theme/widget_music_card.png": solid(480, 240),
            "theme/widget_calendar_card.png": solid(480, 240),
            "theme/incall_avatar_bg.png": solid(240, 240),
            "theme/incall_answer.png": solid(144, 144),
            "theme/incall_decline.png": solid(144, 144),
            "theme/calc_key_num.png": solid(144, 144),
            "theme/calc_key_op.png": solid(144, 144),
            "theme/calc_key_eq.png": solid(144, 144),
            "theme/notes_paper_bg.png": solid(360, 360, "RGB"),
            "theme/notes_fab_add.png": solid(128, 128),
            "theme/recorder_disc.png": solid(256, 256),
            "theme/recorder_btn_rec.png": solid(144, 144),
            "theme/media_player_bg.png": solid(540, 240),
            "theme/volume_panel_bg.png": solid(200, 420),
        }
        extra_assets = {
            "theme/clock_dial_day.png": solid(420, 420),
            "theme/clock_dial_night.png": solid(420, 420),
            "theme/clock_hand_hour.png": solid(420, 420),
            "theme/clock_hand_minute.png": solid(420, 420),
            "theme/clock_hand_second.png": solid(420, 420),
            "theme/lock_unlock_indicator_white.png": solid(160, 48),
            "theme/lock_unlock_indicator_dark.png": solid(160, 48),
            "theme/lock_pin_key_bg.png": solid(144, 144),
            "theme/lock_pin_dot_empty.png": solid(44, 44),
            "theme/lock_pin_dot_filled.png": solid(44, 44),
            "theme/dialog_close_light.png": solid(72, 72),
            "theme/dialog_close_dark.png": solid(72, 72),
            "theme/switch_track_on.png": solid(150, 90),
            "theme/check_on.png": solid(72, 72),
        }
        fallback_ids = sorted({
            fb["drawable"]
            for vdata in theme_vendors.VENDORS.values()
            for fb in vdata["fallbacks"]
        })
        required_slots = {
            "itz": {
                "com.vivo.widgetweather": ("widget_weather_card.png",),
                "com.vivo.musicwidgetmix": ("widget_music_card.png",),
                "com.vivo.widget.timemanager": ("widget_calendar_card.png",),
                "com.vivo.widget.calendar": ("widget_calendar_card.png",),
                "com.bbk.calendar": ("widget_calendar_card.png",),
                "com.android.bbkcalculator": ("calc_key_num.png", "calc_key_op.png", "calc_key_eq.png"),
                "com.vivo.notes": ("notes_paper_bg.png", "notes_fab_add.png"),
                "com.android.notes": ("notes_paper_bg.png", "notes_fab_add.png"),
                "com.vivo.soundrecorder": ("recorder_disc.png", "recorder_btn_rec.png"),
                "com.android.bbksoundrecorder": ("recorder_disc.png", "recorder_btn_rec.png"),
                "com.android.incallui": ("incall_avatar_bg.png", "incall_answer.png", "incall_decline.png"),
                "com.android.systemui": ("media_player_bg.png", "volume_panel_bg.png"),
                "com.vivo.systemuiplugin": ("media_player_bg.png", "volume_panel_bg.png"),
            },
            "mtz": {
                "miui.systemui.plugin": ("res/drawable-xxhdpi/qs_media_player_bg.png", "nightmode/res/drawable-xxhdpi/miui_volume_panel_bg.png"),
                "com.android.systemui": ("res/drawable-xxhdpi/media_player_bg.png", "res/drawable-xxhdpi/volume_panel_bg.png", "res/drawable-xxhdpi/keyguard_pin_key_bg.png"),
                "com.android.incallui": ("res/drawable-xxhdpi/incall_avatar_bg.png", "res/drawable-xxhdpi/incall_btn_answer.png", "res/drawable-xxhdpi/incall_btn_decline.png"),
                "com.miui.calculator": ("res/drawable-xxhdpi/calc_key_num.png", "res/drawable-xxhdpi/calc_key_op.png", "res/drawable-xxhdpi/calc_key_eq.png"),
                "com.miui.notes": ("res/drawable-xxhdpi/notes_paper_bg.png", "nightmode/res/drawable-xxhdpi/notes_paper_bg.png", "res/drawable-xxhdpi/notes_fab_add.png"),
                "com.miui.weather2": ("res/drawable-xxhdpi/widget_weather_card.png",),
                "com.android.calendar": ("res/drawable-xxhdpi/widget_calendar_card.png",),
                "lockscreen": ("advance/widget_music_card.png", "advance/clock_dial_night.png"),
                "clock_2x4": ("advance/widget_calendar_card.png", "advance/clock_dial_night.png"),
            },
            "hwt": {
                "framework-res-hwext": ("res/drawable-xxhdpi/dialog_full_emui.9.png", "res/drawable-xxhdpi/switch_track_on_emui.png"),
                "com.android.systemui": ("res/drawable-xxhdpi/media_player_bg.png", "res/drawable-xxhdpi/volume_panel_bg.png"),
                "com.android.incallui": ("res/drawable-xxhdpi/incall_avatar_bg.png", "res/drawable-xxhdpi/incall_answer_btn.png", "res/drawable-xxhdpi/incall_decline_btn.png"),
                "com.huawei.phone.recorder": ("res/drawable-xxhdpi/recorder_disc.png", "res/drawable-xxhdpi/recorder_btn_rec.png"),
            },
            "hnt": {
                "com.android.systemui": ("res/drawable-xxhdpi/media_player_bg.png", "res/drawable-xxhdpi/volume_panel_bg.png", "res/drawable-xxhdpi/keyguard_pin_key_bg.png"),
                "com.hihonor.calendar": ("res/drawable-xxhdpi/widget_calendar_card.png",),
                "com.hihonor.notepad": ("res/drawable-xxhdpi/notes_paper_bg.png", "res/drawable-xxhdpi/notes_fab_add.png"),
                "com.hihonor.phone.recorder": ("res/drawable-xxhdpi/recorder_disc.png", "res/drawable-xxhdpi/recorder_btn_rec.png"),
                "com.android.incallui": ("res/drawable-xxhdpi/incall_avatar_bg.png", "res/drawable-xxhdpi/incall_answer_btn.png", "res/drawable-xxhdpi/incall_decline_btn.png"),
                "com.hihonor.assistant": ("res/drawable-xxhdpi/widget_weather_card.png", "res/drawable-xxhdpi/widget_music_card.png", "res/drawable-xxhdpi/widget_calendar_card.png"),
            },
            "theme": {
                "assets": ("res/drawable-xxhdpi/coui_card_background.9.png", "res/drawable-xxhdpi/coui_switch_track_on.png"),
                "com.android.systemui": ("res/drawable-xxhdpi/systemui_media_player_bg.png", "res/drawable-xxhdpi/systemui_volume_panel_bg.png"),
                "com.android.incallui": ("res/drawable-xxhdpi/incall_avatar_bg.png", "res/drawable-xxhdpi/incall_answer_btn.png", "res/drawable-xxhdpi/incall_decline_btn.png"),
                "com.coloros.calculator": ("res/drawable-xxhdpi/calc_key_num.png", "res/drawable-xxhdpi/calc_key_op.png", "res/drawable-xxhdpi/calc_key_eq.png"),
                "com.coloros.calendar": ("res/drawable-xxhdpi/widget_calendar_card.png",),
                "com.coloros.note": ("res/drawable-xxhdpi/notes_paper_bg.png", "res/drawable-xxhdpi/notes_fab_add.png"),
                "com.coloros.weather2": ("res/drawable-xxhdpi/widget_weather_card.png",),
                "lockscreen": (
                    "advance/lock_unlock_indicator_white.png",
                    "advance/19x9/manifest.xml", "advance/20x9/manifest.xml", "advance/11x5/manifest.xml",
                    "advance/2x1/manifest.xml", "advance/7x3/manifest.xml", "advance/13x6/manifest.xml",
                    "advance/67x30/manifest.xml", "advance/301x135/manifest.xml",
                    "advance/403x180/manifest.xml", "advance/693x310/manifest.xml",
                ),
            },
        }
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            apk_path = tmp_path / "v12_5_parity.apk"
            with ZipFile(apk_path, "w") as z:
                z.writestr("assets/appfilter.xml", b'<resources><item component="ComponentInfo{com.demo.app/com.demo.app.Main}" drawable="toast_self"/></resources>')
                z.writestr("assets/aliases.tsv", b"")
                icon_png = solid(96, 96)
                for key in set(fallback_ids) | {"toast_self"}:
                    z.writestr(f"res/drawable-nodpi-v4/{key}.png", icon_png)
                z.writestr("assets/theme/theme.json", theme_meta)
                for wn in ("wallpaper_home_light.webp", "wallpaper_home_dark.webp", "wallpaper_lock.webp"):
                    z.writestr(f"assets/theme/{wn}", wall_webp)
                z.writestr("assets/theme/wallpaper_land.webp", land_webp)
                for rel, raw in {**new_assets, **extra_assets}.items():
                    z.writestr(f"assets/{rel}", raw)
            classes_dir = tmp_path / "classes"
            classes_dir.mkdir()
            driver = tmp_path / "JavaV125Parity.java"
            driver.write_text(
                '''import iconkit.ThemeArchive;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
public class JavaV125Parity {
    public static void main(String[] args) throws Exception {
        File apkFile = new File(args[0]);
        File outDir = new File(args[1]);
        ThemeArchive.Format fmt = ThemeArchive.Format.valueOf(args[2]);
        Map<String, String> base = new LinkedHashMap<>();
        base.put("com.demo.app", "toast_self");
        try (ZipFile z = new ZipFile(apkFile)) {
            Set<String> avail = new HashSet<>();
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                String n = en.nextElement().getName();
                if (n.startsWith("res/drawable-nodpi-v4/") && n.endsWith(".png")) {
                    avail.add(n.substring("res/drawable-nodpi-v4/".length(), n.length() - 4));
                }
            }
            LinkedHashMap<String, String> supp = ThemeArchive.supplementSystemSlots(
                fmt, base, id -> avail.contains(id) ? id : null, null);
            LinkedHashMap<String, String> exp = ThemeArchive.expandAliases(fmt, supp);
            File out = new File(outDir, "java_v125_" + args[2].toLowerCase(Locale.ROOT) + "." + fmt.suffix);
            ThemeArchive.Renderer renderer = new ThemeArchive.Renderer() {
                @Override public void icon(String key, OutputStream os) throws IOException {
                    int sz = fmt.canvas();
                    ImageIO.write(new BufferedImage(sz, sz, BufferedImage.TYPE_INT_ARGB), "png", os);
                }
                @Override public void preview(int off, int cols, int rows, int w, int h, boolean png, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB), png ? "png" : "jpg", os);
                }
                @Override public boolean hasFullThemeAsset(String relPath) {
                    return z.getEntry("assets/" + relPath) != null;
                }
                @Override public byte[] readFullThemeMeta() throws IOException {
                    try (InputStream is = z.getInputStream(z.getEntry("assets/theme/theme.json"))) { return is.readAllBytes(); }
                }
                @Override public byte[] readFullThemeAssetBytes(String relPath) throws IOException {
                    ZipEntry e = z.getEntry("assets/" + relPath);
                    if (e == null) return null;
                    try (InputStream is = z.getInputStream(e)) { return is.readAllBytes(); }
                }
                @Override public void themeImage(String relPath, int w, int h, boolean png, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB), png ? "png" : "jpg", os);
                }
                @Override public void renderFullPreview(String kind, int w, int h, boolean png, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB), png ? "png" : "jpg", os);
                }
            };
            try (OutputStream os = new FileOutputStream(out)) {
                ThemeArchive.write(os, fmt, "V125Parity", "V125Parity", "Brhiza", "1.12.5", ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION, exp, renderer, outDir, null, false, true);
            }
        }
    }
}
''',
                encoding="utf-8",
            )
            subprocess.run(
                ["javac", "--release", "17", "-encoding", "UTF-8", "-d", classes_dir,
                 *(ROOT / "framework/src/iconkit").glob("*.java"), driver],
                check=True,
            )
            for py_fmt, java_fmt in (("itz", "ITZ"), ("hwt", "HWT"), ("hnt", "HNT"), ("mtz", "MTZ"), ("theme", "COLOR")):
                py_out = tmp_path / f"py_v125.{py_fmt}"
                subprocess.run(
                    [sys.executable, str(ROOT / "framework/export_themes.py"),
                     str(apk_path), str(py_out),
                     "--title", "V125Parity", "--version", "1.12.5", "--author", "Brhiza", "--full-theme"],
                    check=True, capture_output=True,
                )
                subprocess.run(
                    ["java", "-ea", "-cp", str(classes_dir), "JavaV125Parity",
                     str(apk_path), str(tmp_path), java_fmt],
                    check=True,
                )
                java_out = tmp_path / f"java_v125_{java_fmt.lower()}.{py_fmt}"
                py_rep = audit_themes.audit_theme(py_out, fmt=py_fmt)
                java_rep = audit_themes.audit_theme(java_out, fmt=py_fmt)
                self.assertTrue(py_rep["ok"], f"py v12.5 {py_fmt}: {py_rep['errors']}")
                self.assertEqual(py_rep["warnings"], [], f"py v12.5 {py_fmt} warnings: {py_rep['warnings']}")
                self.assertTrue(java_rep["ok"], f"java v12.5 {java_fmt}: {java_rep['errors']}")
                self.assertEqual(java_rep["warnings"], [], f"java v12.5 {java_fmt} warnings: {java_rep['warnings']}")
                with ZipFile(py_out) as pz, ZipFile(java_out) as jz:
                    self.assertEqual(set(pz.namelist()), set(jz.namelist()), f"outer mismatch {py_fmt}")
                    for mod, reqs in required_slots[py_fmt].items():
                        with ZipFile(BytesIO(pz.read(mod))) as pm, ZipFile(BytesIO(jz.read(mod))) as jm:
                            p_names, j_names = set(pm.namelist()), set(jm.namelist())
                            self.assertEqual(p_names, j_names, f"nested mismatch {py_fmt}:{mod}")
                            for rf in reqs:
                                self.assertIn(rf, p_names, f"missing {py_fmt}:{mod}/{rf}")
                            for xml_name in p_names:
                                if xml_name.endswith(".xml"):
                                    self.assertEqual(pm.read(xml_name), jm.read(xml_name), f"xml mismatch {py_fmt}:{mod}/{xml_name}")
                    if py_fmt == "hnt":
                        with ZipFile(BytesIO(pz.read("com.android.systemui.status"))) as sz:
                            self.assertEqual(sum(1 for n in sz.namelist() if not n.endswith("/")), 37)
                    elif py_fmt == "mtz":
                        with ZipFile(BytesIO(pz.read("com.android.contacts"))) as cz:
                            self.assertIn(b'name="default_theme">true<', cz.read("theme_values.xml"))

    def test_v12_6_advanced_modules_parity(self):
        """Ensure v12.6 advanced modules, STORED bootanimation, dial guards, and AOD/FP stay 1:1."""
        from zipfile import ZIP_STORED
        theme_meta = (
            '{"schemaVersion":1,"style":"toast","displayName":"吐司拟物主题",'
            '"palette":{"accent":"#C86432","qsActiveBg":"#C86432","folderBgLight":"#CCFAF3E8",'
            '"surfaceCardLight":"#FFF8F0","surfaceCardDark":"#26211D"},'
            '"lockscreen":{"clockColor":"#FFF8EE","dateColor":"#E8D9C5","unlockHint":"上滑解锁","styleVariant":"skeuo"},'
            '"launcher":{"folderCornerRadius":22,"indicatorActive":"#C86432"}}'
        ).encode("utf-8")
        wall_buf = BytesIO()
        Image.new("RGB", (320, 640), (242, 232, 218)).save(wall_buf, "WEBP", quality=80)
        wall_webp = wall_buf.getvalue()
        land_buf = BytesIO()
        Image.new("RGB", (640, 400), (238, 226, 210)).save(land_buf, "WEBP", quality=80)
        land_webp = land_buf.getvalue()
        png_cache: dict[tuple[int, int], bytes] = {}

        def rgba(w: int, h: int) -> bytes:
            key = (w, h)
            if key not in png_cache:
                buf = BytesIO()
                Image.new("RGBA", (w, h), (200, 100, 50, 220)).save(buf, "PNG")
                png_cache[key] = buf.getvalue()
            return png_cache[key]

        dial_keys = ("0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "star", "pound")
        v126_assets = {
            **{f"theme/dial_num_{k}.png": rgba(120, 120) for k in dial_keys},
            **{f"theme/dial_num_dark_{k}.png": rgba(120, 120) for k in dial_keys},
            "theme/aod_emblem.png": rgba(240, 240),
            "theme/fp_icon.png": rgba(144, 144),
            "theme/fp_ring.png": rgba(216, 216),
            "theme/compass_dial.png": rgba(360, 360),
            "theme/compass_needle.png": rgba(360, 360),
            "theme/music_disc.png": rgba(256, 256),
            "theme/browser_bar_bg.png": rgba(480, 96),
            "theme/boot_emblem.png": rgba(288, 288),
        }
        fallback_ids = sorted({
            fb["drawable"]
            for vdata in theme_vendors.VENDORS.values()
            for fb in vdata["fallbacks"]
        })
        check_mods = {
            "itz": (
                "com.vivo.compass", "com.android.dialer", "com.android.contacts",
                "com.android.bbkmusic", "com.vivo.dream.music", "com.vivo.browser",
                "com.android.systemui", "lockscreen",
            ),
            "mtz": (
                "aod", "clock_1x2", "com.android.soundrecorder", "com.miui.player",
                "com.android.browser", "com.miui.compass", "com.miui.packageinstaller",
                "com.android.contacts", "lockscreen",
            ),
            "hwt": (
                "com.huawei.deskclock", "com.huawei.calendar", "com.huawei.notepad",
                "com.huawei.filemanager", "com.huawei.calculator", "com.huawei.photos",
                "com.android.contacts", "com.android.systemui",
            ),
            "hnt": (
                "com.hihonor.calculator", "com.hihonor.weather", "com.hihonor.browser",
                "com.hihonor.music", "com.hihonor.contacts", "com.android.systemui",
            ),
            "theme": (
                "com.coloros.soundrecorder", "com.heytap.music", "com.heytap.browser",
                "com.coloros.compass2", "com.android.contacts", "com.android.systemui",
                "lockscreen",
            ),
        }
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            classes_dir = tmp_path / "classes"
            classes_dir.mkdir()
            driver = tmp_path / "JavaV126Parity.java"
            driver.write_text(
                '''import iconkit.ThemeArchive;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
public class JavaV126Parity {
    public static void main(String[] args) throws Exception {
        File apkFile = new File(args[0]);
        File outDir = new File(args[1]);
        ThemeArchive.Format fmt = ThemeArchive.Format.valueOf(args[2]);
        Map<String, String> base = new LinkedHashMap<>();
        base.put("com.demo.app", "toast_self");
        try (ZipFile z = new ZipFile(apkFile)) {
            Set<String> avail = new HashSet<>();
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                String n = en.nextElement().getName();
                if (n.startsWith("res/drawable-nodpi-v4/") && n.endsWith(".png")) {
                    avail.add(n.substring("res/drawable-nodpi-v4/".length(), n.length() - 4));
                }
            }
            LinkedHashMap<String, String> supp = ThemeArchive.supplementSystemSlots(
                fmt, base, id -> avail.contains(id) ? id : null, null);
            LinkedHashMap<String, String> exp = ThemeArchive.expandAliases(fmt, supp);
            File out = new File(outDir, args[3]);
            ThemeArchive.Renderer renderer = new ThemeArchive.Renderer() {
                @Override public void icon(String key, OutputStream os) throws IOException {
                    int sz = fmt.canvas();
                    ImageIO.write(new BufferedImage(sz, sz, BufferedImage.TYPE_INT_ARGB), "png", os);
                }
                @Override public void preview(int off, int cols, int rows, int w, int h, boolean png, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB), png ? "png" : "jpg", os);
                }
                @Override public boolean hasFullThemeAsset(String relPath) {
                    return z.getEntry("assets/" + relPath) != null;
                }
                @Override public byte[] readFullThemeMeta() throws IOException {
                    try (InputStream is = z.getInputStream(z.getEntry("assets/theme/theme.json"))) { return is.readAllBytes(); }
                }
                @Override public byte[] readFullThemeAssetBytes(String relPath) throws IOException {
                    ZipEntry e = z.getEntry("assets/" + relPath);
                    if (e == null) return null;
                    try (InputStream is = z.getInputStream(e)) { return is.readAllBytes(); }
                }
                @Override public void themeImage(String relPath, int w, int h, boolean png, OutputStream os) throws IOException {
                    ZipEntry e = z.getEntry("assets/" + relPath);
                    if (e != null && png) {
                        try (InputStream is = z.getInputStream(e)) { os.write(is.readAllBytes()); return; }
                    }
                    ImageIO.write(new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB), png ? "png" : "jpg", os);
                }
                @Override public void renderFullPreview(String kind, int w, int h, boolean png, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB), png ? "png" : "jpg", os);
                }
            };
            try (OutputStream os = new FileOutputStream(out)) {
                ThemeArchive.write(os, fmt, "V126Parity", "V126Parity", "Brhiza", "1.12.6", ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION, exp, renderer, outDir, null, false, true);
            }
        }
    }
}
''',
                encoding="utf-8",
            )
            subprocess.run(
                ["javac", "--release", "17", "-encoding", "UTF-8", "-d", classes_dir,
                 *(ROOT / "framework/src/iconkit").glob("*.java"), driver],
                check=True,
            )
            for variant in ("partial", "full"):
                apk_path = tmp_path / f"v126_{variant}.apk"
                with ZipFile(apk_path, "w") as z:
                    z.writestr("assets/appfilter.xml", b'<resources><item component="ComponentInfo{com.demo.app/com.demo.app.Main}" drawable="toast_self"/></resources>')
                    z.writestr("assets/aliases.tsv", b"")
                    icon_png = rgba(96, 96)
                    for key in set(fallback_ids) | {"toast_self"}:
                        z.writestr(f"res/drawable-nodpi-v4/{key}.png", icon_png)
                    z.writestr("assets/theme/theme.json", theme_meta)
                    for wn in ("wallpaper_home_light.webp", "wallpaper_home_dark.webp", "wallpaper_lock.webp"):
                        z.writestr(f"assets/theme/{wn}", wall_webp)
                    z.writestr("assets/theme/wallpaper_land.webp", land_webp)
                    for rel, raw in v126_assets.items():
                        if variant == "partial" and rel in (
                            "theme/dial_num_star.png",
                            "theme/dial_num_dark_pound.png",
                            "theme/aod_emblem.png",
                            "theme/boot_emblem.png",
                        ):
                            continue
                        z.writestr(f"assets/{rel}", raw)
                for py_fmt, java_fmt in (("itz", "ITZ"), ("hwt", "HWT"), ("hnt", "HNT"), ("mtz", "MTZ"), ("theme", "COLOR")):
                    py_out = tmp_path / f"py_{variant}.{py_fmt}"
                    java_name = f"java_{variant}.{py_fmt}"
                    java_out = tmp_path / java_name
                    subprocess.run(
                        [sys.executable, str(ROOT / "framework/export_themes.py"),
                         str(apk_path), str(py_out),
                         "--title", "V126Parity", "--version", "1.12.6", "--author", "Brhiza", "--full-theme"],
                        check=True, capture_output=True,
                    )
                    subprocess.run(
                        ["java", "-ea", "-cp", str(classes_dir), "JavaV126Parity",
                         str(apk_path), str(tmp_path), java_fmt, java_name],
                        check=True,
                    )
                    py_rep = audit_themes.audit_theme(py_out, fmt=py_fmt)
                    java_rep = audit_themes.audit_theme(java_out, fmt=py_fmt)
                    self.assertTrue(py_rep["ok"], f"py v12.6 {variant}/{py_fmt}: {py_rep['errors']}")
                    self.assertEqual(py_rep["warnings"], [])
                    self.assertTrue(java_rep["ok"], f"java v12.6 {variant}/{java_fmt}: {java_rep['errors']}")
                    self.assertEqual(java_rep["warnings"], [])
                    with ZipFile(py_out) as pz, ZipFile(java_out) as jz:
                        self.assertEqual(set(pz.namelist()), set(jz.namelist()), f"outer mismatch {variant}/{py_fmt}")
                        for mod in check_mods[py_fmt]:
                            if mod not in pz.namelist():
                                continue
                            with ZipFile(BytesIO(pz.read(mod))) as pm, ZipFile(BytesIO(jz.read(mod))) as jm:
                                p_names, j_names = set(pm.namelist()), set(jm.namelist())
                                self.assertEqual(p_names, j_names, f"nested mismatch {variant}/{py_fmt}:{mod}")
                                for xml_name in p_names:
                                    if xml_name.endswith(".xml"):
                                        self.assertEqual(pm.read(xml_name), jm.read(xml_name), f"xml mismatch {variant}/{py_fmt}:{mod}/{xml_name}")
                        if py_fmt == "mtz":
                            with ZipFile(BytesIO(pz.read("com.android.contacts"))) as cz:
                                tv_day = cz.read("theme_values.xml")
                                tv_night = cz.read("nightmode/theme_values.xml")
                                want_def = b"true" if variant == "partial" else b"false"
                                self.assertIn(b'name="default_theme">' + want_def + b"<", tv_day)
                                self.assertIn(b'name="default_theme">' + want_def + b"<", tv_night)
                            if variant == "partial":
                                self.assertNotIn("aod", pz.namelist())
                                self.assertNotIn("boots/bootanimation.zip", pz.namelist())
                            else:
                                self.assertIn("aod", pz.namelist())
                                self.assertIn("boots/bootanimation.zip", pz.namelist())
                                with ZipFile(BytesIO(pz.read("boots/bootanimation.zip"))) as bz:
                                    self.assertTrue(all(i.compress_type == ZIP_STORED for i in bz.infolist()))
                                with ZipFile(BytesIO(jz.read("boots/bootanimation.zip"))) as bz:
                                    self.assertTrue(all(i.compress_type == ZIP_STORED for i in bz.infolist()))
                        elif py_fmt == "hnt":
                            with ZipFile(BytesIO(pz.read("com.android.systemui.status"))) as sz:
                                self.assertEqual(sum(1 for n in sz.namelist() if not n.endswith("/")), 37)
                        elif py_fmt == "theme":
                            with ZipFile(BytesIO(pz.read("com.android.systemui"))) as sz:
                                cxml = sz.read("assets/colors.xml")
                                self.assertIn(b'name="status_bar_qs_icon_bg_drawable_global_theme">false<', cxml)
                                self.assertIn(b'name="status_bar_qs_icon_tint_color">true<', cxml)
                                self.assertIn(b'name="aod_clock_global_theme">false<', cxml)
                                self.assertIn(b'name="keyguard_clock_global_theme_enable">false<', cxml)
                                self.assertNotIn(b"keyguard_fp_global_theme_enable", cxml)

    def test_xiaomi_v17_statusbar_fulltheme_and_magisk_parity(self):
        """Ensure Xiaomi HyperOS 3-4 (v17) 166-icon statusbar, full-theme modules & Magisk scripts are 1:1 Python <-> Java."""
        sys.path.insert(0, str(ROOT / "framework"))
        import theme_statusbar as tsb

        styles = ("toast", "sugar", "dotmatrix", "braun", "blackgold")
        theme_meta = (
            '{"schemaVersion":1,"style":"toast","displayName":"吐司拟物主题",'
            '"palette":{"accent":"#C86432","qsActiveBg":"#C86432","folderBgLight":"#CCFAF3E8",'
            '"surfaceCardLight":"#FFF8F0","surfaceCardDark":"#26211D"},'
            '"lockscreen":{"clockColor":"#FFF8EE","dateColor":"#E8D9C5","unlockHint":"上滑解锁","styleVariant":"skeuo"},'
            '"launcher":{"folderCornerRadius":22,"indicatorActive":"#C86432"}}'
        ).encode("utf-8")
        wall_buf = BytesIO()
        Image.new("RGB", (320, 640), (242, 232, 218)).save(wall_buf, "WEBP", quality=80)
        wall_webp = wall_buf.getvalue()
        land_buf = BytesIO()
        Image.new("RGB", (640, 400), (238, 226, 210)).save(land_buf, "WEBP", quality=80)
        land_webp = land_buf.getvalue()

        def solid(w: int, h: int, col=(200, 100, 50, 220)) -> bytes:
            buf = BytesIO()
            Image.new("RGBA", (w, h), col).save(buf, "PNG")
            return buf.getvalue()

        fallback_ids = sorted({
            fb["drawable"]
            for vdata in theme_vendors.VENDORS.values()
            for fb in vdata["fallbacks"]
        })

        with tempfile.TemporaryDirectory() as td:
            tmp_path = Path(td)
            classes_dir = tmp_path / "classes"
            classes_dir.mkdir()
            apk_path = tmp_path / "xiaomi_v17.apk"
            with ZipFile(apk_path, "w") as z:
                z.writestr("assets/appfilter.xml", b'<resources><item component="ComponentInfo{com.demo.app/com.demo.app.Main}" drawable="toast_self"/></resources>')
                z.writestr("assets/aliases.tsv", b"")
                icon_png = solid(96, 96)
                for key in set(fallback_ids) | {"toast_self"}:
                    z.writestr(f"res/drawable-nodpi-v4/{key}.png", icon_png)
                z.writestr("assets/theme/theme.json", theme_meta)
                for wn in ("wallpaper_home_light.webp", "wallpaper_home_dark.webp", "wallpaper_lock.webp"):
                    z.writestr(f"assets/theme/{wn}", wall_webp)
                z.writestr("assets/theme/wallpaper_land.webp", land_webp)
                z.writestr("assets/theme/indicator_active.png", solid(32, 32))
                z.writestr("assets/theme/indicator_inactive.png", solid(32, 32, (160, 150, 140, 180)))
                z.writestr("assets/theme/aod_emblem.png", solid(240, 240))
                for k in ("0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "star", "pound"):
                    z.writestr(f"assets/theme/dial_num_{k}.png", solid(120, 120))
                    z.writestr(f"assets/theme/dial_num_dark_{k}.png", solid(120, 120, (240, 230, 220, 255)))

            driver = tmp_path / "JavaXiaomiV17Parity.java"
            driver.write_text(
                '''package iconkit;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;

public class JavaXiaomiV17Parity {
    public static void main(String[] args) throws Exception {
        File apkFile = new File(args[0]);
        Path outDir = Path.of(args[1]);
        // 1. Dump Xiaomi 166 statusbar icons for each requested style
        for (int i = 2; i < args.length; i++) {
            String st = args[i];
            ThemeArchive.FullThemeMeta meta = ThemeArchive.FullThemeMeta.parse(
                ("{\\\"style\\\":\\\"" + st + "\\\",\\\"palette\\\":{\\\"accent\\\":\\\"#C86432\\\"}}").getBytes());
            LinkedHashMap<String, byte[]> sb = ThemeStatusBar.renderXiaomiStatusBarIcons(meta);
            Path sd = outDir.resolve("sb_" + st);
            Files.createDirectories(sd);
            for (Map.Entry<String, byte[]> e : sb.entrySet()) {
                Files.write(sd.resolve(e.getKey()), e.getValue());
            }
        }
        // 2. Export uiVersion=17 full-theme MTZ and Magisk zip
        Map<String, String> base = new LinkedHashMap<>();
        base.put("com.demo.app", "toast_self");
        try (ZipFile z = new ZipFile(apkFile)) {
            Set<String> avail = new HashSet<>();
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                String n = en.nextElement().getName();
                if (n.startsWith("res/drawable-nodpi-v4/") && n.endsWith(".png")) {
                    avail.add(n.substring("res/drawable-nodpi-v4/".length(), n.length() - 4));
                }
            }
            ThemeArchive.Renderer renderer = new ThemeArchive.Renderer() {
                @Override public void icon(String key, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(224, 224, BufferedImage.TYPE_INT_ARGB), "png", os);
                }
                @Override public void preview(int off, int cols, int rows, int w, int h, boolean png, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB), png ? "png" : "jpg", os);
                }
                @Override public boolean hasFullThemeAsset(String relPath) { return z.getEntry("assets/" + relPath) != null; }
                @Override public byte[] readFullThemeMeta() throws IOException {
                    try (InputStream is = z.getInputStream(z.getEntry("assets/theme/theme.json"))) { return is.readAllBytes(); }
                }
                @Override public byte[] readFullThemeAssetBytes(String relPath) throws IOException {
                    ZipEntry e = z.getEntry("assets/" + relPath);
                    if (e == null) return null;
                    try (InputStream is = z.getInputStream(e)) { return is.readAllBytes(); }
                }
                @Override public void themeImage(String relPath, int w, int h, boolean png, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB), png ? "png" : "jpg", os);
                }
                @Override public void renderFullPreview(String kind, int w, int h, boolean png, OutputStream os) throws IOException {
                    ImageIO.write(new BufferedImage(w, h, png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB), png ? "png" : "jpg", os);
                }
            };
            LinkedHashMap<String, String> mtzExp = ThemeArchive.expandAliases(
                ThemeArchive.Format.MTZ,
                ThemeArchive.supplementSystemSlots(ThemeArchive.Format.MTZ, base, id -> avail.contains(id) ? id : null, null));
            try (OutputStream os = new FileOutputStream(outDir.resolve("java_h4.mtz").toFile())) {
                ThemeArchive.write(os, ThemeArchive.Format.MTZ, "H4Parity", "H4Parity", "Brhiza", "1.17.0",
                    "16000", mtzExp, renderer, outDir.toFile(), null, false, true, false, false, true, 17);
            }
            LinkedHashMap<String, String> magExp = ThemeArchive.expandAliases(
                ThemeArchive.Format.MAGISK,
                ThemeArchive.supplementSystemSlots(ThemeArchive.Format.MAGISK, base, id -> avail.contains(id) ? id : null, null));
            try (OutputStream os = new FileOutputStream(outDir.resolve("java_h4_magisk.zip").toFile())) {
                ThemeArchive.write(os, ThemeArchive.Format.MAGISK, "HyperParity", "HyperParity", "Brhiza", "1.17.0",
                    "16000", magExp, renderer, outDir.toFile(), null, false, false, false, false, true, 17);
            }
        }
    }
}
''',
                encoding="utf-8",
            )
            subprocess.run(
                ["javac", "--release", "11", "-encoding", "UTF-8", "-d", classes_dir,
                 *(ROOT / "framework/src/iconkit").glob("*.java"), driver],
                check=True,
            )
            subprocess.run(
                ["java", "-ea", "-cp", str(classes_dir), "iconkit.JavaXiaomiV17Parity",
                 str(apk_path), str(tmp_path), *styles],
                check=True,
            )

            # 1. Verify pixel-exact parity of all 166 Xiaomi statusbar PNGs across 5 styles (830 PNGs)
            for st in styles:
                py_sb = tsb.render_xiaomi_statusbar_icons({"style": st, "palette": {"accent": "#C86432"}})
                j_dir = tmp_path / f"sb_{st}"
                j_names = sorted(p.name for p in j_dir.glob("*.png"))
                self.assertEqual(len(py_sb), 166)
                self.assertEqual(j_names, sorted(py_sb.keys()), f"xiaomi sb keys mismatch for {st}")
                for fn, py_png in py_sb.items():
                    with Image.open(BytesIO(py_png)) as pi, Image.open(j_dir / fn) as ji:
                        self.assertEqual(pi.size, ji.size, f"sb size mismatch {st}/{fn}")
                        self.assertEqual(pi.convert("RGBA").tobytes(), ji.convert("RGBA").tobytes(), f"sb pixel mismatch {st}/{fn}")

            # 2. Export Python uiVersion=17 full-theme MTZ & Magisk zip, compare against Java
            py_mtz = tmp_path / "py_h4.mtz"
            py_mag = tmp_path / "py_h4_magisk.zip"
            subprocess.run(
                [sys.executable, str(ROOT / "framework/export_themes.py"),
                 str(apk_path), str(py_mtz),
                 "--title", "H4Parity", "--version", "1.17.0", "--author", "Brhiza",
                 "--ui", "17", "--full-theme"],
                check=True, capture_output=True,
            )
            subprocess.run(
                [sys.executable, str(ROOT / "framework/export_themes.py"),
                 str(apk_path), str(py_mag),
                 "--title", "HyperParity", "--version", "1.17.0", "--author", "Brhiza",
                 "--magisk", "--ui", "17"],
                check=True, capture_output=True,
            )
            java_mtz = tmp_path / "java_h4.mtz"
            java_mag = tmp_path / "java_h4_magisk.zip"
            for label, p, fmt in (("py_mtz", py_mtz, "mtz"), ("java_mtz", java_mtz, "mtz"),
                                  ("py_mag", py_mag, "magisk"), ("java_mag", java_mag, "magisk")):
                rep = audit_themes.audit_theme(p, fmt=fmt)
                self.assertTrue(rep["ok"], f"{label} errors: {rep['errors']}")
                self.assertEqual(rep["warnings"], [], f"{label} warnings: {rep['warnings']}")

            with ZipFile(py_mtz) as pz, ZipFile(java_mtz) as jz:
                self.assertEqual(set(pz.namelist()), set(jz.namelist()))
                py_desc = [(e.tag, (e.text or "").strip()) for e in ET.fromstring(pz.read("description.xml"))]
                ja_desc = [(e.tag, (e.text or "").strip()) for e in ET.fromstring(jz.read("description.xml"))]
                self.assertEqual(py_desc, ja_desc)
                desc_map = dict(py_desc)
                self.assertEqual(desc_map.get("uiVersion"), "17")
                self.assertEqual(desc_map.get("miuiAdapterVersion"), "3.3")
                self.assertEqual(desc_map.get("resourceType"), "theme")
                for mod in ("com.miui.fliphome", "com.android.contacts", "miui.systemui.plugin",
                            "com.android.systemui", "com.miui.home", "com.android.mms",
                            "com.android.settings", "framework-res", "framework-miui-res", "lockscreen", "aod"):
                    with ZipFile(BytesIO(pz.read(mod))) as pm, ZipFile(BytesIO(jz.read(mod))) as jm:
                        self.assertEqual(set(pm.namelist()), set(jm.namelist()), f"file set mismatch in {mod}")
                        for fn in pm.namelist():
                            if fn.endswith(".xml"):
                                self.assertEqual(pm.read(fn), jm.read(fn), f"xml mismatch in {mod}/{fn}")
                # Procedural PNG pixel parity spot-checks on newly added v17 assets
                for mod, fn in (
                    ("com.miui.fliphome", "res/drawable-xxhdpi/fliphome_card_bg.9.png"),
                    ("com.android.contacts", "res/drawable-xxhdpi/dialer_btn_call_bg.png"),
                    ("com.android.contacts", "res/drawable-xxhdpi/sim1_new.png"),
                    ("com.android.contacts", "nightmode/res/drawable-xxhdpi/sim2_new.png"),
                    ("miui.systemui.plugin", "res/drawable-xxhdpi/qs_background_restricted.png"),
                    ("miui.systemui.plugin", "res/drawable-xxhdpi/ic_qs_tile_mark_add.png"),
                    ("com.android.systemui", "res/drawable-xxhdpi/notification_dismiss_normal_bg.png"),
                    ("com.android.systemui", "res/drawable-xxhdpi/hollow_battery_meter_normal_tint.png"),
                ):
                    with ZipFile(BytesIO(pz.read(mod))) as pm, ZipFile(BytesIO(jz.read(mod))) as jm:
                        with Image.open(BytesIO(pm.read(fn))) as pi, Image.open(BytesIO(jm.read(fn))) as ji:
                            self.assertEqual(pi.size, ji.size, f"size mismatch {mod}/{fn}")
                            self.assertEqual(pi.convert("RGBA").tobytes(), ji.convert("RGBA").tobytes(), f"pixel mismatch {mod}/{fn}")

            with ZipFile(py_mag) as pz, ZipFile(java_mag) as jz:
                for script in ("customize.sh", "post-fs-data.sh", "service.sh", "uninstall.sh"):
                    self.assertEqual(pz.read(script), jz.read(script), f"Magisk script mismatch: {script}")

    def test_round2_all_vendors_statusbar_and_fulltheme_parity(self):
        """Ensure Round 2 ColorOS 17 / HarmonyOS 5-6 / MagicOS 10-11 / OriginOS 7 statusbar & clone flags are 1:1 Python <-> Java."""
        sys.path.insert(0, str(ROOT / "framework"))
        import theme_statusbar as tsb
        import theme_full as tf

        styles = ("toast", "sugar", "dotmatrix", "braun", "blackgold")
        with tempfile.TemporaryDirectory() as td:
            tmp_path = Path(td)
            classes_dir = tmp_path / "classes"
            classes_dir.mkdir()
            driver = tmp_path / "JavaRound2Parity.java"
            driver.write_text(
                '''package iconkit;
import java.nio.file.*;
import java.util.*;

public class JavaRound2Parity {
    public static void main(String[] args) throws Exception {
        Path out = Path.of(args[0]);
        Map<String, byte[]> flags = ThemeFullPack.vivoCloneFlagFiles(null);
        for (Map.Entry<String, byte[]> e : flags.entrySet()) {
            Path p = out.resolve("clone").resolve(e.getKey());
            Files.createDirectories(p.getParent());
            Files.write(p, e.getValue());
        }
        for (int i = 1; i < args.length; i++) {
            String st = args[i];
            ThemeArchive.FullThemeMeta meta = ThemeArchive.FullThemeMeta.parse(
                ("{\\\"style\\\":\\\"" + st + "\\\",\\\"palette\\\":{\\\"accent\\\":\\\"#C86432\\\"}}").getBytes());
            Path sd = out.resolve(st);
            Files.createDirectories(sd);
            LinkedHashMap<String, byte[]> gen = ThemeStatusBar.renderGenericStatusBarIcons(meta);
            Files.write(sd.resolve("gen_loc.png"), gen.get("stat_sys_location.png"));
            LinkedHashMap<String, byte[]> hn = ThemeStatusBar.renderHonorStatusBarIcons(meta);
            for (int w = 0; w <= 4; w++) {
                Files.write(sd.resolve("hn_wifi7_" + w + ".png"), hn.get("res/drawable-xxhdpi/stat_sys_wifi7_signal_" + w + ".png"));
            }
            LinkedHashMap<String, byte[]> vivo = ThemeStatusBar.renderVivoStatusBarIcons(meta);
            for (String k : new String[]{"vivo_deputy_wifi_signal_3.png", "vivo_triple_wifi_signal_3.png",
                    "vivo_unavailable_wifi_signal.png", "vivo_vowifi_white.png"}) {
                Files.write(sd.resolve(k), vivo.get(k));
            }
        }
    }
}
''',
                encoding="utf-8",
            )
            subprocess.run(
                ["javac", "--release", "11", "-encoding", "UTF-8", "-d", classes_dir,
                 *(ROOT / "framework/src/iconkit").glob("*.java"), driver],
                check=True,
            )
            subprocess.run(
                ["java", "-ea", "-cp", str(classes_dir), "iconkit.JavaRound2Parity", str(tmp_path), *styles],
                check=True,
            )
            # 1. vivo 4-canvas clone flags pixel parity
            py_flags = tf.vivo_clone_flag_files(None)
            self.assertEqual(len(py_flags), 4)
            for rel, py_b in py_flags.items():
                j_b = (tmp_path / "clone" / rel).read_bytes()
                with Image.open(BytesIO(py_b)) as pi, Image.open(BytesIO(j_b)) as ji:
                    self.assertEqual(pi.size, ji.size, f"clone size mismatch {rel}")
                    self.assertEqual(pi.convert("RGBA").tobytes(), ji.convert("RGBA").tobytes(), f"clone pixel mismatch {rel}")

            # 2. ColorOS location + Honor Wi-Fi 7 + vivo OS7 Wi-Fi/VoWiFi pixel parity across 5 styles
            for st in styles:
                meta = {"style": st, "palette": {"accent": "#C86432"}}
                sd = tmp_path / st
                py_gen = tsb.render_generic_statusbar_icons(meta)
                py_hn = tsb.render_honor_statusbar_icons(meta)
                py_vivo = tsb.render_vivo_statusbar_icons(meta)
                pairs = [
                    ("gen_loc.png", py_gen["stat_sys_location.png"]),
                    *[(f"hn_wifi7_{w}.png", py_hn[f"res/drawable-xxhdpi/stat_sys_wifi7_signal_{w}.png"]) for w in range(5)],
                    *[(k, py_vivo[k]) for k in ("vivo_deputy_wifi_signal_3.png", "vivo_triple_wifi_signal_3.png",
                                                "vivo_unavailable_wifi_signal.png", "vivo_vowifi_white.png")],
                ]
                for fn, py_b in pairs:
                    with Image.open(BytesIO(py_b)) as pi, Image.open(sd / fn) as ji:
                        self.assertEqual(pi.size, ji.size, f"r2 sb size mismatch {st}/{fn}")
                        self.assertEqual(pi.convert("RGBA").tobytes(), ji.convert("RGBA").tobytes(), f"r2 sb pixel mismatch {st}/{fn}")


if __name__ == "__main__":
    unittest.main()
