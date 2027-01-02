from io import BytesIO
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile, ZipInfo

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
if str(ROOT / "tools") not in sys.path:
    sys.path.insert(0, str(ROOT / "tools"))

from audit_themes import audit_theme

EXPORT_SCRIPT = ROOT / "framework" / "export_themes.py"


def _make_png(color, size=192) -> bytes:
    img = Image.new("RGBA", (size, size), color)
    buf = BytesIO()
    img.save(buf, "PNG")
    return buf.getvalue()


def _make_webp(color, size=192) -> bytes:
    img = Image.new("RGBA", (size, size), color)
    buf = BytesIO()
    img.save(buf, "WEBP", lossless=True)
    return buf.getvalue()


def _build_synthetic_apk(apk_path: Path):
    appfilter = """<?xml version="1.0" encoding="utf-8"?>
<resources>
  <item component="ComponentInfo{com.xiaomi.market/com.xiaomi.market.MarketActivity}" drawable="market_alias" />
  <item component="ComponentInfo{com.miui.weather2/com.miui.weather2.ActivityWeatherMain}" drawable="weather" />
  <item component="ComponentInfo{com.miui.gallery/com.miui.gallery.activity.HomePageActivity}" drawable="gallery" />
  <item component="ComponentInfo{com.miui.calculator/com.miui.calculator.cal.CalculatorActivity}" drawable="calc" />
  <item component="ComponentInfo{com.miui.supermarket/com.miui.supermarket.Custom}" drawable="explicit_supermarket" />
  <item component="ComponentInfo{com.synology.DSfile/com.synology.DSfile.Main}" drawable="dsfile_a" />
  <item component="ComponentInfo{com.synology.dsfile/com.synology.dsfile.Main}" drawable="dsfile_b" />
  <item component="ComponentInfo{com.demo.multi/com.demo.multi.DialerActivity}" drawable="dialer" />
  <item component="ComponentInfo{com.demo.multi/com.demo.multi.ContactsActivity}" drawable="contacts" />
  <item component="ComponentInfo{com.android.contacts/com.android.contacts.activities.TwelveKeyDialer}" drawable="icon55084832" />
  <item component="ComponentInfo{com.android.contacts/com.android.contacts.activities.DialtactsActivity}" drawable="icon55084832" />
  <item component="ComponentInfo{com.android.contacts/com.android.contacts.activities.PeopleActivity}" drawable="icon051c2cc1" />
  <item component="ComponentInfo{com.huawei.contacts/com.android.contacts.activities.DialtactsActivity}" drawable="icon55084832" />
  <item component="ComponentInfo{com.huawei.contacts/com.android.contacts.activities.PeopleActivity}" drawable="icon051c2cc1" />
  <item component="ComponentInfo{com.hihonor.contacts/com.android.contacts.activities.DialtactsActivity}" drawable="icon55084832" />
  <item component="ComponentInfo{com.hihonor.contacts/com.android.contacts.activities.PeopleActivity}" drawable="icon051c2cc1" />
  <item component="ComponentInfo{com.android.dialer/com.android.dialer.DialtactsActivity}" drawable="icon55084832" />
  <item component="ComponentInfo{com.android.dialer/com.android.contacts.activities.PeopleActivity}" drawable="icon051c2cc1" />
  <item component="ComponentInfo{com.huawei.browser/com.huawei.browser.Main}" drawable="browser" />
  <item component="ComponentInfo{com.android.browser/com.android.browser.Main}" drawable="browser" />
  <item component="ComponentInfo{com.android.bbkcalculator/com.android.bbkcalculator.Main}" drawable="calc" />
  <item component="ComponentInfo{com.heytap.themestore/com.heytap.themestore.Main}" drawable="icon9f79cdd9" />
  <item component="ComponentInfo{com.coloros.soundrecorder/oppo.multimedia.soundrecorder.RecorderActivity}" drawable="iconf77dd4e4" />
  <item component="ComponentInfo{com.coloros.soundrecorder/oplus.multimedia.soundrecorder.filebrowser.BrowseFile}" drawable="icon2cdf3b19" />
  <item component="ComponentInfo{com.miui.fm/com.miui.fm.Main}" drawable="fm" />
  <item component="ComponentInfo{com.huawei.fans/com.huawei.fans.Main}" drawable="fans" />
  <item component="ComponentInfo{com.oplus.games/com.oplus.games.Main}" drawable="games" />
</resources>
"""
    aliases = "market_alias\tmarket\n"
    drawables = {
        "market": _make_png((255, 110, 40, 255)),
        "weather": _make_webp((60, 150, 240, 255)),
        "gallery": _make_png((80, 200, 120, 255)),
        "calc": _make_png((50, 50, 50, 255)),
        "explicit_supermarket": _make_png((180, 30, 30, 255)),
        "dsfile_a": _make_png((20, 120, 200, 255)),
        "dsfile_b": _make_png((20, 120, 200, 255)),
        "dialer": _make_png((30, 180, 90, 255)),
        "contacts": _make_png((230, 160, 40, 255)),
        "browser": _make_png((15, 130, 240, 255)),
        "icon8ac90cfc": _make_png((90, 90, 180, 255)),
        "icon9f79cdd9": _make_png((240, 90, 120, 255)),
        "iconf77dd4e4": _make_png((200, 60, 60, 255)),
        "icon2cdf3b19": _make_png((200, 80, 80, 255)),
        "icon051c2cc1": _make_png((230, 160, 40, 255)),
        "icon55084832": _make_png((30, 180, 90, 255)),
        "icon891a20f7": _make_png((70, 160, 245, 255)),
        "toast_app_market": _make_png((50, 190, 140, 255)),
        "fm": _make_png((245, 130, 50, 255)),
        "fans": _make_png((220, 40, 60, 255)),
        "games": _make_png((110, 80, 230, 255)),
    }
    with ZipFile(apk_path, "w", compression=ZIP_DEFLATED) as zf:
        zf.writestr("assets/appfilter.xml", appfilter.encode("utf-8"))
        zf.writestr("assets/aliases.tsv", aliases.encode("utf-8"))
        for key, raw in drawables.items():
            ext = ".webp" if key == "weather" else ".png"
            zf.writestr(f"res/drawable-nodpi-v4/{key}{ext}", raw)


def _rewrite_zip(src: Path, dst: Path, mutate):
    with ZipFile(src, "r") as zin, ZipFile(dst, "w") as zout:
        entries = [(info, zin.read(info.filename)) for info in zin.infolist()]
        updated = mutate(entries)
        for info, data in updated:
            zi = ZipInfo(info.filename, date_time=info.date_time)
            zi.create_system = info.create_system
            zi.compress_type = info.compress_type
            zi.external_attr = info.external_attr
            zi.flag_bits = info.flag_bits
            zout.writestr(zi, data)


class ThemeExportAndAuditTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls._tmp = tempfile.TemporaryDirectory()
        cls.root = Path(cls._tmp.name)
        cls.apk = cls.root / "synthetic.apk"
        _build_synthetic_apk(cls.apk)
        cls.outputs = {}
        cases = [
            ("itz", "toast_240.itz", []),
            ("itz_compat", "toast_192.itz", ["--vivo-compat"]),
            ("mtz", "toast_custom.mtz", []),
            ("hwt", "toast_custom.hwt", []),
            ("hnt", "toast_custom.hnt", []),
            ("theme", "toast_custom.theme", []),
            ("magisk", "toast_magisk.zip", ["--magisk"]),
            ("magisk_vivo", "toast_vivo_magisk.zip", ["--magisk", "--vivo-style"]),
        ]
        for key, filename, extra in cases:
            out = cls.root / filename
            subprocess.run(
                [sys.executable, str(EXPORT_SCRIPT), str(cls.apk), str(out),
                 "--title", "吐司测试", "--author", "Brhiza", "--version", "1.9.8", *extra],
                check=True,
                capture_output=True,
                text=True,
            )
            cls.outputs[key] = out

    @classmethod
    def tearDownClass(cls):
        cls._tmp.cleanup()

    def test_all_eight_exports_pass_strict_audit(self):
        for key, path in self.outputs.items():
            report = audit_theme(path)
            self.assertTrue(report["ok"], f"{key} 存在错误：{report['errors']}")
            self.assertEqual(report["warnings"], [], f"{key} 存在提示：{report['warnings']}")

    def test_dimensions_and_vendor_specifics(self):
        # ITZ 240 near-full canvas (>=2px safe margin) + vivo aliases + dialer package fallback
        with ZipFile(self.outputs["itz"]) as zf:
            names = set(zf.namelist())
            self.assertIn("icons/com.bbk.calculator.png", names)
            self.assertIn("icons/com.android.dialer.BBKTwelveKeyDialer.png", names)
            self.assertIn("launcher/xxxhdpi/iconsize.xml", names)
            self.assertIn(b"<originostheme>1</originostheme>", zf.read("launcher/iconsize.xml"))
            self.assertIn(b"<iconsneedredraw>0</iconsneedredraw>", zf.read("launcher/iconsize.xml"))
            self.assertIn(b"<iconsneedredraw>0</iconsneedredraw>", zf.read("launcher/xxxhdpi/iconsize.xml"))
            self.assertIn(b"<shape>0</shape>", zf.read("launcher/xxxhdpi/iconsize.xml"))
            with Image.open(BytesIO(zf.read("icons/com.android.dialer.png"))) as im:
                self.assertEqual(im.getpixel((120, 120)), (30, 180, 90, 255))
            with Image.open(BytesIO(zf.read("icons/com.miui.gallery.png"))) as im:
                self.assertEqual(im.size, (240, 240))
                bbox = im.split()[3].getbbox()
                self.assertTrue(bbox[0] >= 14 and bbox[1] >= 14 and bbox[2] <= 226 and bbox[3] <= 226)
                self.assertGreaterEqual(bbox[2] - bbox[0], 208)

        # ITZ compat 192
        with ZipFile(self.outputs["itz_compat"]) as zf:
            with Image.open(BytesIO(zf.read("icons/com.miui.gallery.png"))) as im:
                self.assertEqual(im.size, (192, 192))

        # MTZ 256 + Activity rescue + HyperOS aliases + lock toggle + theme store fallback + com.miui.home
        with ZipFile(self.outputs["mtz"]) as zf:
            self.assertEqual(len(zf.read("com.miui.home")), 22)
            with ZipFile(BytesIO(zf.read("icons"))) as icons:
                names = set(icons.namelist())
                self.assertIn("res/drawable-xxhdpi/com.miui.weather.png", names)
                self.assertIn("res/drawable-xxhdpi/com.android.gallery.png", names)
                self.assertIn("res/drawable-xxhdpi/com.android.calculator2.png", names)
                self.assertIn("res/drawable-xxhdpi/com.android.phone.png", names)
                self.assertIn("res/drawable-xxhdpi/com.android.providers.contacts.png", names)
                self.assertIn("res/drawable-xxhdpi/com.android.providers.contacts.CallLogProvider.png", names)
                self.assertIn("res/drawable-xxhdpi/status_bar_toggle_lock.png", names)
                self.assertIn("res/drawable-xxhdpi/status_bar_toggle_lock_on.png", names)
                self.assertIn("res/drawable-xxhdpi/com.android.thememanager.png", names)
                self.assertIn("res/drawable-xxhdpi/com.miui.themestore.png", names)
                self.assertIn("res/drawable-xxhdpi/com.miui.fmradio.png", names)
                self.assertIn("res/drawable-xxhdpi/com.miui.browser.png", names)
                self.assertIn("res/drawable-xxhdpi/com.miui.cloudservice.png", names)
                tc = icons.read("transform_config.xml")
                self.assertIn(b"ConfigIconMask", tc)
                self.assertNotIn(b"<PointsMapping>", tc)
                self.assertNotIn(b"OverridedIrregularContentWidth", tc)
                self.assertNotIn(b"OverridedIrregularContentHeight", tc)
                self.assertIn("res/drawable-xxhdpi/com.miui.micloudsync.png", names)
                self.assertIn("res/drawable-xxhdpi/com.demo.multi.DialerActivity.png", names)
                self.assertIn("res/drawable-xxhdpi/com.demo.multi.ContactsActivity.png", names)
                # Explicit com.miui.supermarket must not be overwritten by com.xiaomi.market alias
                self.assertEqual(
                    Image.open(BytesIO(icons.read("res/drawable-xxhdpi/com.miui.supermarket.png"))).getpixel((96, 96)),
                    (180, 30, 30, 255),
                )
                with Image.open(BytesIO(icons.read("res/drawable-xxhdpi/com.miui.weather.png"))) as im:
                    self.assertEqual(im.size, (224, 224))

        # HWT & HNT 2160x2160 home wallpaper, tablet/landscape previews, clean unlock XML & split vendor aliases
        with ZipFile(self.outputs["hwt"]) as zf:
            with Image.open(BytesIO(zf.read("wallpaper/home_wallpaper_0.jpg"))) as im:
                self.assertEqual(im.size, (2160, 2160))
            self.assertEqual(ET.fromstring(zf.read("unlock/theme.xml")).tag, "HWTheme")
            self.assertNotIn(b"clockColor", zf.read("unlock/theme.xml"))
            hwt_desc = ET.fromstring(zf.read("description.xml"))
            self.assertEqual(hwt_desc.findtext("screen"), "FHD")
            self.assertEqual(hwt_desc.findtext("formatType"), "2")
            self.assertIsNone(hwt_desc.find("briefInfo"))
            self.assertIn("preview/preview_widget_1.jpg", zf.namelist())
            self.assertIn("preview-tablet/cover_land.jpg", zf.namelist())
            self.assertIn("preview-tablet/preview_land_unlock_0.jpg", zf.namelist())
            self.assertIn("preview-tablet/preview_land_widget_0.jpg", zf.namelist())
            with ZipFile(BytesIO(zf.read("icons"))) as icons:
                inames = set(icons.namelist())
                self.assertIn("icon_stack_largefolder_background.png", inames)
                self.assertIn("com.huawei.contacts.png", inames)
                self.assertNotIn("com.hihonor.android.browser.png", inames)
                self.assertNotIn("com.honor.club.png", inames)
        with ZipFile(self.outputs["hnt"]) as zf:
            self.assertNotIn(b"<screen>", zf.read("description.xml"))
            self.assertEqual(ET.fromstring(zf.read("unlock/theme.xml")).tag, "HnTheme")
            self.assertNotIn(b"clockColor", zf.read("unlock/theme.xml"))
            with ZipFile(BytesIO(zf.read("icons"))) as icons:
                inames = set(icons.namelist())
                self.assertIn("com.hihonor.contacts.png", inames)
                self.assertIn("com.hihonor.android.browser.png", inames)
                self.assertIn("com.hihonor.hncloud.png", inames)
                self.assertIn("com.honor.club.png", inames)

        # ColorOS allApps.xml rescues system multi-icon packages, aliases & shares duplicate PNGs
        with ZipFile(self.outputs["theme"]) as zf:
            with ZipFile(BytesIO(zf.read("icons"))) as icons:
                idx = ET.fromstring(icons.read("allApps.xml"))
                pngs = {n for n in icons.namelist() if n.startswith("res/drawable-xxhdpi/") and n.endswith(".png")}
                self.assertGreater(len(idx), len(pngs))
                self.assertEqual({"res/drawable-xxhdpi/" + el.attrib["name"] for el in idx}, pngs)
                pkgs = {el.attrib["package"] for el in idx}
                for req in ("com.android.contacts", "com.android.dialer", "com.android.phone", "com.coloros.soundrecorder", "com.nearme.themespace", "com.coloros.gamespaceui", "com.oneplus.market"):
                    self.assertIn(req, pkgs)

        # Magisk default 224 with HyperOS aliases & service.sh; vivo-style 240 without HyperOS aliases or transform_config.xml
        with ZipFile(self.outputs["magisk"]) as zf:
            self.assertIn("service.sh", zf.namelist())
            self.assertNotIn(b"/data/user/0", zf.read("post-fs-data.sh"))
            self.assertIn(b"com.xiaomi.market", zf.read("service.sh"))
            self.assertIn(b"/mi_ext/product/media/theme/default", zf.read("customize.sh"))
            self.assertIn(b"ro.mi.os.version.name", zf.read("customize.sh"))
            self.assertIn(b"fancy_icons/", zf.read("customize.sh"))
            self.assertIn(b"seed_missing", zf.read("post-fs-data.sh"))
            with ZipFile(BytesIO(zf.read("icons"))) as icons:
                names = set(icons.namelist())
                self.assertIn("res/drawable-xxhdpi/com.android.gallery.png", names)
                with Image.open(BytesIO(icons.read("res/drawable-xxhdpi/com.android.gallery.png"))) as im:
                    self.assertEqual(im.size, (224, 224))
        with ZipFile(self.outputs["magisk_vivo"]) as zf:
            with ZipFile(BytesIO(zf.read("icons"))) as icons:
                names = set(icons.namelist())
                self.assertNotIn("transform_config.xml", names)
                self.assertNotIn("res/drawable-xxhdpi/com.android.gallery.png", names)
                with Image.open(BytesIO(icons.read("res/drawable-xxhdpi/com.miui.gallery.png"))) as im:
                    self.assertEqual(im.size, (240, 240))

    def test_audit_catches_real_vendor_defects(self):
        # 1. Fake <VivoTheme> root (like OriginIcon)
        bad_root = self.root / "bad_root.itz"
        _rewrite_zip(
            self.outputs["itz"],
            bad_root,
            lambda entries: [(i, b"<VivoTheme><title>x</title></VivoTheme>" if i.filename == "description.xml" else d)
                             for i, d in entries],
        )
        rep = audit_theme(bad_root)
        self.assertFalse(rep["ok"])
        self.assertTrue(any("VivoTheme" in e for e in rep["errors"]))

        # 2. ITZ containing fonts/
        bad_font = self.root / "bad_font.itz"
        def add_font(entries):
            di = ZipInfo("fonts/")
            di.create_system = 0
            di.external_attr = 0x10
            fi = ZipInfo("fonts/demo.ttf")
            fi.create_system = 0
            fi.external_attr = 0x20
            return [*entries, (di, b""), (fi, b"font")]
        _rewrite_zip(self.outputs["itz"], bad_font, add_font)
        self.assertTrue(any("fonts/" in e for e in audit_theme(bad_font)["errors"]))

        # 3. ITZ containing binary npTc .9.png
        bad_nine = self.root / "bad_nine.itz"
        def add_nine(entries):
            fi = ZipInfo("launcher/demo.9.png")
            fi.create_system = 0
            fi.external_attr = 0x20
            return [*entries, (fi, b"\x89PNG\r\n\x1a\nxxxxnpTcxxxx")]
        _rewrite_zip(self.outputs["itz"], bad_nine, add_nine)
        self.assertTrue(any("npTc" in e for e in audit_theme(bad_nine)["errors"]))

        # 4. ColorOS ghost picture module in packageInfo
        bad_color = self.root / "bad_color.theme"
        _rewrite_zip(
            self.outputs["theme"],
            bad_color,
            lambda entries: [
                (i, d.replace(b'<package name="wallpaper" version="001" />',
                              b'<package name="wallpaper" version="001" /><package name="picture" version="001" />')
                 if i.filename == "themeInfo.xml" else d)
                for i, d in entries
            ],
        )
        rep = audit_theme(bad_color)
        self.assertFalse(rep["ok"])
        self.assertTrue(any("picture" in e for e in rep["errors"]))

        # 5. HWT filename containing hyphen -> warning
        bad_name = self.root / "toast-custom.hwt"
        bad_name.write_bytes(self.outputs["hwt"].read_bytes())
        rep = audit_theme(bad_name)
        self.assertTrue(any("连字符" in w for w in rep["warnings"]))

        # 6. ZIP entry carrying Data Descriptor flag (bit 3) — patch header bytes directly
        # because Python's ZipFile.writestr() strips flag_bits bit 3 on write.
        bad_dd = self.root / "bad_dd.itz"
        raw = bytearray(self.outputs["itz"].read_bytes())
        lfh = raw.find(b"PK\x03\x04")
        cdh = raw.find(b"PK\x01\x02")
        self.assertGreaterEqual(lfh, 0)
        self.assertGreaterEqual(cdh, 0)
        raw[lfh + 6] |= 0x08
        raw[cdh + 8] |= 0x08
        bad_dd.write_bytes(raw)
        self.assertTrue(any("Data Descriptor" in e for e in audit_theme(bad_dd)["errors"]))

        # 7. MTZ missing com.miui.home and missing HyperOS alias
        bad_mtz = self.root / "bad.mtz"
        def break_mtz(entries):
            out = []
            for i, d in entries:
                if i.filename == "com.miui.home":
                    continue
                if i.filename == "icons":
                    buf = BytesIO()
                    with ZipFile(BytesIO(d)) as zin, ZipFile(buf, "w") as zout:
                        for ii in zin.infolist():
                            if ii.filename == "res/drawable-xxhdpi/com.miui.weather.png":
                                continue
                            zi = ZipInfo(ii.filename, date_time=ii.date_time)
                            zi.create_system = ii.create_system
                            zi.compress_type = ii.compress_type
                            zi.external_attr = ii.external_attr
                            zi.flag_bits = ii.flag_bits
                            zout.writestr(zi, zin.read(ii.filename))
                    d = buf.getvalue()
                out.append((i, d))
            return out
        _rewrite_zip(self.outputs["mtz"], bad_mtz, break_mtz)
        rep = audit_theme(bad_mtz)
        self.assertFalse(rep["ok"])
        self.assertTrue(any("com.miui.home" in e for e in rep["errors"]))
        self.assertTrue(any("HyperOS" in w for w in rep["warnings"]))

        # 8. HNT missing Honor browser alias -> warning, wrong unlock root -> error
        bad_hnt = self.root / "bad_alias.hnt"
        def break_hnt(entries):
            out = []
            for i, d in entries:
                if i.filename == "unlock/theme.xml":
                    d = b'<?xml version="1.0" encoding="utf-8"?><HWTheme><item style="magazine"/></HWTheme>'
                if i.filename == "icons":
                    buf = BytesIO()
                    with ZipFile(BytesIO(d)) as zin, ZipFile(buf, "w") as zout:
                        for ii in zin.infolist():
                            if ii.filename == "com.hihonor.android.browser.png":
                                continue
                            zi = ZipInfo(ii.filename, date_time=ii.date_time)
                            zi.create_system = ii.create_system
                            zi.compress_type = ii.compress_type
                            zi.external_attr = ii.external_attr
                            zi.flag_bits = ii.flag_bits
                            zout.writestr(zi, zin.read(ii.filename))
                    d = buf.getvalue()
                out.append((i, d))
            return out
        _rewrite_zip(self.outputs["hnt"], bad_hnt, break_hnt)
        rep = audit_theme(bad_hnt)
        self.assertTrue(any("荣耀" in w for w in rep["warnings"]))
        self.assertTrue(any("HnTheme" in e for e in rep["errors"]))

        # 9. Magisk missing service.sh & post-fs-data.sh touching /data/user/0 -> errors
        bad_magisk = self.root / "bad_magisk.zip"
        _rewrite_zip(
            self.outputs["magisk"],
            bad_magisk,
            lambda entries: [
                (i, d + b"\nrm -rf /data/user/0/com.xiaomi.market/*\n" if i.filename == "post-fs-data.sh" else d)
                for i, d in entries
                if i.filename != "service.sh"
            ],
        )
        m_errs = audit_theme(bad_magisk)["errors"]
        self.assertTrue(any("service.sh" in e for e in m_errs))
        self.assertTrue(any("/data/user/0" in e for e in m_errs))

    def test_itz_prioritizes_vendor_system_keys_under_cap(self):
        out = self.root / "truncated.itz"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(self.apk), str(out),
             "--title", "吐司截断测试", "--author", "Brhiza", "--version", "1.9.8", "--max-icons", "12"],
            check=True,
            capture_output=True,
            text=True,
        )
        with ZipFile(out) as zf:
            names = {n for n in zf.namelist() if n.startswith("icons/") and n.endswith(".png")}
            self.assertEqual(len(names), 12)
            for req in (
                "icons/com.android.bbkcalculator.png",
                "icons/com.bbk.calculator.png",
                "icons/com.android.dialer.png",
                "icons/com.android.dialer.BBKTwelveKeyDialer.png",
            ):
                self.assertIn(req, names)
            for cut in ("icons/com.demo.multi.ContactsActivity.png", "icons/com.miui.gallery.png", "icons/com.coloros.soundrecorder.png"):
                self.assertNotIn(cut, names)

    def test_dynamic_icons_modes_and_audit_defects(self):
        # 1. 31-day calendar sprite APK (mirrors existing toast/sugar/voxel)
        sprite_apk = self.root / "sprite.apk"
        with ZipFile(self.apk, "r") as src, ZipFile(sprite_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                dst.writestr(item, src.read(item.filename))
            for day in range(1, 32):
                dst.writestr(f"res/drawable-nodpi-v4/calendar_d{day}.png", _make_png((day * 7 % 255, 100, 180, 255)))

        for fmt_name in ("mtz", "hnt", "theme", "itz"):
            out = self.root / f"sprite_dyn.{fmt_name}"
            subprocess.run(
                [sys.executable, str(EXPORT_SCRIPT), str(sprite_apk), str(out),
                 "--title", "SpriteDyn", "--author", "Brhiza", "--version", "1.0.0", "--dynamic-icons"],
                check=True, capture_output=True, text=True,
            )
            rep = audit_theme(out)
            self.assertTrue(rep["ok"], f"{fmt_name} sprite errors: {rep['errors']}")
            self.assertEqual(rep["warnings"], [], f"{fmt_name} sprite warnings: {rep['warnings']}")
            self.assertEqual(rep["metrics"]["dynamic_icons"], 2 if fmt_name in ("mtz", "hnt") else 1)
            if fmt_name == "hnt":
                with ZipFile(out) as zf:
                    self.assertNotIn("com.hihonor.android.launcher", zf.namelist())
                    with ZipFile(BytesIO(zf.read("icons"))) as inner:
                        self.assertIn("dynamic_icons/com.android.calendar/calendar31.png", inner.namelist())
                        self.assertNotIn("dynamic_icons/com.android.calendar/ic_calendar_background.png", inner.namelist())
            elif fmt_name == "itz":
                with ZipFile(out) as zf:
                    self.assertIn("icons/dynamic_icon/com.bbk.calendar/1.png", zf.namelist())
                    self.assertIn("icons/dynamic_icon/com.bbk.calendar/31.png", zf.namelist())
                    self.assertIn(b"<dateimage>true</dateimage>", zf.read("icons/dynamic_icon/com.bbk.calendar/manifest.xml"))
                    self.assertIn(b"<calendartweek>false</calendartweek>", zf.read("icons/dynamic_icon/com.bbk.calendar/manifest.xml"))
                    self.assertIn(b"<weektextsize>0</weektextsize>", zf.read("icons/dynamic_icon/com.bbk.calendar/manifest.xml"))
                    self.assertIn(b"<weektopoffset>-300</weektopoffset>", zf.read("icons/dynamic_icon/com.bbk.calendar/manifest.xml"))
                    self.assertIn(b"<calendardate>true</calendardate>", zf.read("icons/dynamic_icon/com.bbk.calendar/manifest.xml"))

        # 2. Full dynamic assets APK (calendar_bg + digits + clock + weather + meta.json)
        # Use an asymmetric clock_hour PNG so we can verify exact 180° rotation for OriginOS.
        asym = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
        for x in range(28, 36):
            for y in range(4, 24):
                asym.putpixel((x, y), (255, 0, 0, 255))
        asym_buf = BytesIO()
        asym.save(asym_buf, "PNG")
        asym_png = asym_buf.getvalue()

        full_apk = self.root / "full_dyn.apk"
        with ZipFile(self.apk, "r") as src, ZipFile(full_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                payload = src.read(item.filename)
                if item.filename == "assets/appfilter.xml":
                    payload = payload.decode("utf-8").replace(
                        "</resources>",
                        '  <item component="ComponentInfo{com.vivo.weather/com.vivo.weather.Main}" drawable="weather" />\n</resources>',
                    ).encode("utf-8")
                dst.writestr(item, payload)
            for name in (
                "calendar_bg.png", "calendar_bg_dark.png",
                "clock_bg.png", "clock_dial.png", "clock_hour.png", "clock_minute.png", "clock_second.png",
                "weather_bg.png", "weather_sunny.png", "weather_cloudy.png", "weather_overcast.png",
                "weather_fog.png", "weather_rain.png", "weather_thunder.png", "weather_snow.png",
                *(f"calendar_digit_{d}.png" for d in range(10)),
            ):
                payload = asym_png if name == "clock_hour.png" else _make_png((120, 160, 220, 255))
                dst.writestr(f"assets/dynamic/{name}", payload)
            dst.writestr("assets/dynamic/meta.json", b'{"calendarDateColor":"#112233","weatherTextColor":"#FAFAFA"}')

        expected_groups = {"mtz": 6, "hwt": 4, "hnt": 5, "itz": 3, "theme": 2, "magisk": 6}
        for fmt_name, exp in expected_groups.items():
            out_name = "full_dyn_magisk.zip" if fmt_name == "magisk" else f"full_dyn.{fmt_name}"
            out = self.root / out_name
            extra = ["--magisk"] if fmt_name == "magisk" else []
            subprocess.run(
                [sys.executable, str(EXPORT_SCRIPT), str(full_apk), str(out),
                 "--title", "FullDyn", "--author", "Brhiza", "--version", "1.0.0", "--dynamic-icons", *extra],
                check=True, capture_output=True, text=True,
            )
            rep = audit_theme(out)
            self.assertTrue(rep["ok"], f"{fmt_name} full dyn errors: {rep['errors']}")
            self.assertEqual(rep["warnings"], [], f"{fmt_name} full dyn warnings: {rep['warnings']}")
            self.assertEqual(rep["metrics"]["dynamic_icons"], exp, f"{fmt_name} dynamic_icons count mismatch")
            if fmt_name == "itz":
                with ZipFile(out) as zf:
                    with Image.open(BytesIO(zf.read("icons/dynamic_icon/com.android.BBKClock/clock_hour.png"))) as im:
                        # Source red bar was at top (y=4..24); after 180° rotation inside 240px/dyn_inset=3, bottom should be red and top transparent.
                        self.assertEqual(im.getpixel((120, 195))[3], 255)
                        self.assertEqual(im.getpixel((120, 45))[3], 0)
                    clk_manifest = zf.read("icons/dynamic_icon/com.android.BBKClock/manifest.xml")
                    self.assertIn(b"<enableClock>true</enableClock>", clk_manifest)
                    self.assertIn(b"<enableSecond>true</enableSecond>", clk_manifest)
                    self.assertIn(b"<hourleftoffset>-120</hourleftoffset>", clk_manifest)
                    self.assertIn(b"<minleftoffset>-120</minleftoffset>", clk_manifest)
                    self.assertIn(b"<centerleftoffset>-120</centerleftoffset>", clk_manifest)
                    self.assertIn("icons/dynamic_icon/com.android.BBKClock/clock_dial_update.png", zf.namelist())
                    self.assertIn("icons/dynamic_icon/com.android.BBKClock/clock_dial_0.png", zf.namelist())
                    self.assertIn("icons/dynamic_icon/com.android.BBKClock/clock_dial_1.png", zf.namelist())
                    self.assertIn("icons/dynamic_icon/com.android.BBKClock/clock_dial_2x2_0.png", zf.namelist())
                    self.assertIn("icons/dynamic_icon/com.android.BBKClock/clock_hour_2x2.png", zf.namelist())
                    self.assertIn("icons/dynamic_icon/com.android.BBKClock/clock_minute_2x2.png", zf.namelist())
                    self.assertIn("icons/dynamic_icon/com.android.BBKClock/clock_dial_center_2x2.png", zf.namelist())
                    self.assertIn("icons/dynamic_icon/com.android.BBKClock/dark/clock_dial_2x2_0.png", zf.namelist())
                    self.assertIn("icons/dynamic_icon/com.android.BBKClock/dark/clock_minute_2x2.png", zf.namelist())
                    self.assertIn("icons/dynamic_icon/com.bbk.calendar/calendar_bg_update.png", zf.namelist())
                    self.assertIn("icons/dynamic_icon/com.bbk.calendar/calendar_bg_0.png", zf.namelist())
                    self.assertIn("icons/dynamic_icon/com.bbk.calendar/calendar_bg_1.png", zf.namelist())
                    self.assertIn("icons/dynamic_icon/com.bbk.calendar/calendar_bg_1x1_0.png", zf.namelist())
                    self.assertIn("icons/dynamic_icon/com.bbk.calendar/dark/calendar_bg_1x1_0.png", zf.namelist())
                    w_manifest = zf.read("icons/dynamic_icon/com.vivo.weather/manifest.xml")
                    self.assertIn(b"<weatherEnabled>true</weatherEnabled>", w_manifest)
                    self.assertIn(b"<version>3</version>", w_manifest)
                    self.assertNotIn(b"<enableWeather>", w_manifest)
                    self.assertIn(b"<degreetextcolor>16777215</degreetextcolor>", w_manifest)
                    self.assertIn(b"<temperatureleftoffset>-23</temperatureleftoffset>", w_manifest)
                    self.assertIn(b"<temperaturetopoffset>-48</temperaturetopoffset>", w_manifest)
                    self.assertIn(b"<temperatureleftoffset_46>-21</temperatureleftoffset_46>", w_manifest)
                    self.assertIn(b"<temperaturetopoffset_46>-50</temperaturetopoffset_46>", w_manifest)
                    self.assertIn(b"<tempnumtextsize>54</tempnumtextsize>", w_manifest)
                    self.assertIn(b"<tempoctextsize>30</tempoctextsize>", w_manifest)
                    self.assertIn(b"<tempocfontweight>280</tempocfontweight>", w_manifest)
                    self.assertIn(b"<tempnumtextsize_46>55</tempnumtextsize_46>", w_manifest)
                    self.assertIn(b"<tempoctextsize_46>33</tempoctextsize_46>", w_manifest)
                    for fn in (
                        "dynamic_weather_sun.png", "dynamic_weather_cloudy.png", "dynamic_weather_overcast.png",
                        "dynamic_weather_fog.png", "dynamic_weather_haze.png", "dynamic_weather_rain.png",
                        "dynamic_weather_thunder.png", "dynamic_weather_snow.png",
                        "dynamic_weather_sun_1x1.png", "dynamic_weather_snow_1x1.png",
                        "dark/dynamic_weather_sun_1x1.png", "dark/dynamic_weather_snow_1x1.png",
                        "dynamic_weather_bg.png", "dynamic_weather_degree.png", "dynamic_weather_minus.png",
                    ):
                        self.assertIn(f"icons/dynamic_icon/com.vivo.weather/{fn}", zf.namelist())
                    self.assertIn("icons/com.vivo.weather.WeatherMain.png", zf.namelist())

        # Default-ON check and explicit --no-dynamic-icons check
        default_on = self.root / "default_on_dyn.itz"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(full_apk), str(default_on),
             "--title", "DefaultOn", "--author", "Brhiza", "--version", "1.0.0"],
            check=True, capture_output=True, text=True,
        )
        self.assertEqual(audit_theme(default_on)["metrics"]["dynamic_icons"], 3)
        forced_off = self.root / "forced_off_dyn.itz"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(full_apk), str(forced_off),
             "--title", "ForcedOff", "--author", "Brhiza", "--version", "1.0.0", "--no-dynamic-icons"],
            check=True, capture_output=True, text=True,
        )
        self.assertEqual(audit_theme(forced_off)["metrics"]["dynamic_icons"], 0)

        # Verify Vivo weather sprites stay clean without a centered dark capsule covering the icon artwork.
        sketch_apk = self.root / "sketch_weather.apk"
        with ZipFile(self.apk, "r") as src, ZipFile(sketch_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                dst.writestr(item, src.read(item.filename))
            for name in (
                "weather_bg.png", "weather_sunny.png", "weather_cloudy.png", "weather_overcast.png",
                "weather_fog.png", "weather_rain.png", "weather_thunder.png", "weather_snow.png",
            ):
                dst.writestr(f"assets/dynamic/{name}", _make_png((250, 212, 48, 255)))
            dst.writestr(
                "assets/dynamic/meta.json",
                b'{"weatherTextColor":"#FF2C2623","weatherPillFill":"#F7FDF8EE","weatherPillBorder":"#FF2C2623","weatherPillBorderWidth":2,"weatherPillRadius":18}',
            )
        sketch_out = self.root / "sketch_weather.itz"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(sketch_apk), str(sketch_out),
             "--title", "SketchWeather", "--author", "Brhiza", "--version", "1.0.0", "--dynamic-icons"],
            check=True, capture_output=True, text=True,
        )
        self.assertTrue(audit_theme(sketch_out)["ok"])
        with ZipFile(sketch_out) as zf:
            with Image.open(BytesIO(zf.read("icons/dynamic_icon/com.vivo.weather/dynamic_weather_cloudy.png"))) as im:
                r, g, b, a = im.getpixel((im.width // 2, int(im.height * 0.475)))
                lum = 0.2126 * r + 0.7152 * g + 0.0722 * b
                self.assertGreater(lum, 180.0, f"Vivo 动态天气不应再叠加居中黑框：rgb=({r},{g},{b}), lum={lum}")
                self.assertGreaterEqual(a, 240)
                tlr, tlg, tlb, _ = im.getpixel((int(im.width * 0.18), int(im.height * 0.18)))
                tl_lum = 0.2126 * tlr + 0.7152 * tlg + 0.0722 * tlb
                self.assertLess(tl_lum, lum, f"亮底天气左上角须轻度柔暗提升白字可读性：tl={tl_lum}, center={lum}")
            with Image.open(BytesIO(zf.read("icons/dynamic_icon/com.vivo.weather/dynamic_weather_bg.png"))) as bg_im:
                br, bg, bb, _ = bg_im.getpixel((bg_im.width // 2, int(bg_im.height * 0.475)))
                self.assertGreater(0.2126 * br + 0.7152 * bg + 0.0722 * bb, 180.0, "dynamic_weather_bg.png 应保持纯底图")

        # Verify OS7 calendar adaptation & vivo_legacy_1x1_hands=False -> <enableClock>false</enableClock>.
        import theme_dynamic as td
        red_cal = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
        for y in range(2, 62):
            for x in range(2, 62):
                red_cal.putpixel((x, y), (195, 55, 50, 255) if y < 21 else (248, 248, 250, 255))
        cal_buf = BytesIO()
        red_cal.save(cal_buf, "PNG")
        cal_bytes = cal_buf.getvalue()
        cal_light = Image.open(BytesIO(td._adapt_os7_calendar_bg_png(cal_bytes, False))).convert("RGBA")
        cal_dark = Image.open(BytesIO(td._adapt_os7_calendar_bg_png(cal_bytes, True))).convert("RGBA")
        wl_r, wl_g, wl_b, _ = cal_light.getpixel((32, 14))
        self.assertGreaterEqual(0.2126 * wl_r + 0.7152 * wl_g + 0.0722 * wl_b, 175.0)
        self.assertGreater(wl_r, wl_g + 50)
        self.assertGreater(wl_r, wl_b + 50)
        self.assertEqual(cal_light.getpixel((0, 0))[3], 0)
        dw_r, dw_g, dw_b, _ = cal_dark.getpixel((32, 14))
        dd_r, dd_g, dd_b, _ = cal_dark.getpixel((32, 36))
        self.assertLessEqual(0.2126 * dw_r + 0.7152 * dw_g + 0.0722 * dw_b, 95.0)
        self.assertLessEqual(0.2126 * dd_r + 0.7152 * dd_g + 0.0722 * dd_b, 95.0)

        os7_dyn_apk = self.root / "os7_clk.apk"
        with ZipFile(self.apk, "r") as src, ZipFile(os7_dyn_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                dst.writestr(item, src.read(item.filename))
            dst.writestr("assets/dynamic/calendar_bg.png", cal_bytes)
            for name in ("clock_dial.png", "clock_hour.png", "clock_minute.png", "clock_second.png", "weather_sunny.png"):
                dst.writestr(f"assets/dynamic/{name}", _make_png((120, 160, 220, 255)))
        class _MemOuter:
            def __init__(self):
                self.files = {}
            def put_bytes(self, name, data, deflate=False):
                self.files[name] = data
                return True
        mem_outer = _MemOuter()
        with ZipFile(os7_dyn_apk, "r") as az:
            td.write_vivo_dynamic(az, mem_outer, 240, 2, vivo_legacy_1x1_hands=False)
        self.assertIn(b"<enableClock>false</enableClock>", mem_outer.files["icons/dynamic_icon/com.android.BBKClock/manifest.xml"])
        self.assertIn(b"<weatherEnabled>false</weatherEnabled>", mem_outer.files["icons/dynamic_icon/com.vivo.weather/manifest.xml"])
        self.assertEqual(
            mem_outer.files["icons/dynamic_icon/com.bbk.calendar/calendar_bg.png"],
            mem_outer.files["icons/dynamic_icon/com.bbk.calendar/calendar_bg_0.png"],
        )
        self.assertNotEqual(
            mem_outer.files["icons/dynamic_icon/com.bbk.calendar/calendar_bg.png"],
            mem_outer.files["icons/dynamic_icon/com.bbk.calendar/calendar_bg_1x1_0.png"],
        )

        # Verify vendor-specific calendar_bg_vivo / calendar_bg_vivo_dark bypass _adapt_os7_calendar_bg_png.
        vivo_cal_apk = self.root / "vivo_native_cal.apk"
        vivo_light_src = _make_png((250, 248, 242, 255))
        vivo_dark_src = _make_png((28, 30, 36, 255))
        with ZipFile(self.apk, "r") as src, ZipFile(vivo_cal_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                dst.writestr(item, src.read(item.filename))
            dst.writestr("assets/dynamic/calendar_bg.png", cal_bytes)
            dst.writestr("assets/dynamic/calendar_bg_vivo.png", vivo_light_src)
            dst.writestr("assets/dynamic/calendar_bg_vivo_dark.png", vivo_dark_src)
        mem_vivo = _MemOuter()
        with ZipFile(vivo_cal_apk, "r") as az:
            td.write_vivo_dynamic(az, mem_vivo, 240, 2, vivo_legacy_1x1_hands=False)
        self.assertEqual(
            mem_vivo.files["icons/dynamic_icon/com.bbk.calendar/calendar_bg_1x1_0.png"],
            td._fill_os7_calendar_full_bleed(td._render_asset_png(ZipFile(vivo_cal_apk), "dynamic/calendar_bg_vivo.png", 240, 3)),
        )
        self.assertEqual(
            mem_vivo.files["icons/dynamic_icon/com.bbk.calendar/dark/calendar_bg_1x1_0.png"],
            td._fill_os7_calendar_full_bleed(td._render_asset_png(ZipFile(vivo_cal_apk), "dynamic/calendar_bg_vivo_dark.png", 240, 3)),
        )
        with Image.open(BytesIO(mem_vivo.files["icons/dynamic_icon/com.bbk.calendar/calendar_bg_1x1_0.png"])) as cal_im:
            cal_rgba = cal_im.convert("RGBA")
            self.assertEqual(cal_rgba.size, (240, 240))
            self.assertEqual(cal_rgba.getpixel((0, 0))[3], 255)
            self.assertEqual(cal_rgba.getpixel((239, 239))[3], 255)
        with ZipFile(self.outputs["itz"]) as zf:
            self.assertIn("launcher/icon_mask.png", zf.namelist())
            with Image.open(BytesIO(zf.read("launcher/icon_mask.png"))) as mask_im:
                m_bb = mask_im.convert("RGBA").split()[3].getbbox()
                self.assertEqual(mask_im.size, (168, 168))
                self.assertGreaterEqual(m_bb[2] - m_bb[0], 136)
        self.assertNotEqual(
            mem_vivo.files["icons/dynamic_icon/com.bbk.calendar/calendar_bg.png"],
            mem_vivo.files["icons/dynamic_icon/com.bbk.calendar/calendar_bg_1x1_0.png"],
        )

        # Verify weatherBgTransparent=true writes transparent dynamic_weather_bg.png and icon-only ITZ honors folderCornerRadius.
        trans_apk = self.root / "trans_weather_radius.apk"
        with ZipFile(self.apk, "r") as src, ZipFile(trans_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                dst.writestr(item, src.read(item.filename))
            for name in (
                "weather_bg.png", "weather_sunny.png", "weather_cloudy.png", "weather_overcast.png",
                "weather_fog.png", "weather_rain.png", "weather_thunder.png", "weather_snow.png",
            ):
                dst.writestr(f"assets/dynamic/{name}", _make_png((240, 200, 120, 255)))
            dst.writestr("assets/dynamic/meta.json", b'{"weatherBgTransparent":true,"weatherTextColor":"#FFFFFFFF"}')
            dst.writestr("assets/theme/theme.json", b'{"launcher":{"folderCornerRadius":4}}')
        trans_out = self.root / "trans_weather_radius.itz"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(trans_apk), str(trans_out),
             "--title", "TransWeather", "--author", "Brhiza", "--version", "1.0.0", "--dynamic-icons"],
            check=True, capture_output=True, text=True,
        )
        with ZipFile(trans_out) as zf:
            self.assertIn(b"<defaultvariableiconradius>14</defaultvariableiconradius>", zf.read("launcher/iconsize.xml"))
            self.assertIn(b"<defaultvariableiconradius>20</defaultvariableiconradius>", zf.read("launcher/xxxhdpi/iconsize.xml"))
            with Image.open(BytesIO(zf.read("icons/dynamic_icon/com.vivo.weather/dynamic_weather_bg.png"))) as bg_im:
                self.assertEqual(bg_im.convert("RGBA").getchannel("A").getextrema(), (0, 0), "weatherBgTransparent=true 应输出全透明底图")

        # 3. Audit negative cases for dynamic icons
        # 3a. Empty dynamic_icons/ directory in HNT
        bad_empty = self.root / "bad_empty_dyn.hnt"
        def add_empty_dyn(entries):
            out = []
            for i, d in entries:
                if i.filename == "icons":
                    buf = BytesIO()
                    with ZipFile(BytesIO(d)) as zin, ZipFile(buf, "w") as zout:
                        for ii in zin.infolist():
                            zi = ZipInfo(ii.filename, date_time=ii.date_time)
                            zi.create_system = ii.create_system
                            zi.compress_type = ii.compress_type
                            zi.external_attr = ii.external_attr
                            zi.flag_bits = ii.flag_bits
                            zout.writestr(zi, zin.read(ii.filename))
                        di = ZipInfo("dynamic_icons/")
                        di.create_system = 0
                        di.external_attr = 0x10
                        zout.writestr(di, b"")
                    d = buf.getvalue()
                out.append((i, d))
            return out
        _rewrite_zip(self.outputs["hnt"], bad_empty, add_empty_dyn)
        self.assertTrue(any("空的动态图标目录" in e for e in audit_theme(bad_empty)["errors"]))

        # 3b. MTZ UseDynamicIcon=false while fancy_icons/ exists
        bad_flag = self.root / "bad_flag.mtz"
        def break_flag(entries):
            out = []
            for i, d in entries:
                if i.filename == "icons":
                    buf = BytesIO()
                    with ZipFile(BytesIO(d)) as zin, ZipFile(buf, "w") as zout:
                        for ii in zin.infolist():
                            data = zin.read(ii.filename)
                            if ii.filename == "transform_config.xml":
                                data = data.replace(b'UseDynamicIcon" value="true"', b'UseDynamicIcon" value="false"')
                            zi = ZipInfo(ii.filename, date_time=ii.date_time)
                            zi.create_system = ii.create_system
                            zi.compress_type = ii.compress_type
                            zi.external_attr = ii.external_attr
                            zi.flag_bits = ii.flag_bits
                            zout.writestr(zi, data)
                    d = buf.getvalue()
                out.append((i, d))
            return out
        _rewrite_zip(self.root / "full_dyn.mtz", bad_flag, break_flag)
        self.assertTrue(any("UseDynamicIcon" in e for e in audit_theme(bad_flag)["errors"]))

        # 3c. Broken manifest.xml inside fancy_icons/ & missing com.xiaomi.calendar
        bad_manifest = self.root / "bad_manifest.mtz"
        def break_manifest(entries):
            out = []
            for i, d in entries:
                if i.filename == "icons":
                    buf = BytesIO()
                    with ZipFile(BytesIO(d)) as zin, ZipFile(buf, "w") as zout:
                        for ii in zin.infolist():
                            if ii.filename.startswith("fancy_icons/com.xiaomi.calendar/"):
                                continue
                            data = zin.read(ii.filename)
                            if ii.filename == "fancy_icons/com.android.calendar/manifest.xml":
                                data = b"<WrongRoot/>"
                            zi = ZipInfo(ii.filename, date_time=ii.date_time)
                            zi.create_system = ii.create_system
                            zi.compress_type = ii.compress_type
                            zi.external_attr = ii.external_attr
                            zi.flag_bits = ii.flag_bits
                            zout.writestr(zi, data)
                    d = buf.getvalue()
                out.append((i, d))
            return out
        _rewrite_zip(self.root / "full_dyn.mtz", bad_manifest, break_manifest)
        bm_errs = audit_theme(bad_manifest)["errors"]
        self.assertTrue(any("manifest.xml" in e for e in bm_errs))
        self.assertTrue(any("com.xiaomi.calendar" in e for e in bm_errs))

        # 3d. ITZ dynamic_icon missing manifest.xml
        bad_itz_dyn = self.root / "bad_itz_dyn.itz"
        _rewrite_zip(
            self.root / "full_dyn.itz",
            bad_itz_dyn,
            lambda entries: [(i, d) for i, d in entries if i.filename != "icons/dynamic_icon/com.android.BBKClock/manifest.xml"],
        )
        self.assertTrue(any("manifest.xml" in e for e in audit_theme(bad_itz_dyn)["errors"]))

        # 3e. ITZ com.vivo.weather deprecated <enableWeather> & missing dynamic_weather_degree.png
        bad_itz_weather = self.root / "bad_itz_weather.itz"
        def poison_weather(entries):
            out_entries = []
            for i, d in entries:
                if i.filename == "icons/dynamic_icon/com.vivo.weather/dynamic_weather_degree.png":
                    continue
                if i.filename == "icons/dynamic_icon/com.vivo.weather/manifest.xml":
                    d = b'<ICON Version="3"><enableWeather>true</enableWeather></ICON>'
                out_entries.append((i, d))
            return out_entries
        _rewrite_zip(self.root / "full_dyn.itz", bad_itz_weather, poison_weather)
        w_errs = audit_theme(bad_itz_weather)["errors"]
        self.assertTrue(any("weatherEnabled" in e for e in w_errs))
        self.assertTrue(any("version" in e for e in w_errs))
        self.assertTrue(any("enableWeather" in e for e in w_errs))
        self.assertTrue(any("dynamic_weather_degree.png" in e for e in w_errs))

        # 3f. HyperOS (uiVersion=15) MTZ with legacy PointsMapping / 54dp must fail audit; legacy uiVersion=14 passes
        legacy_mtz = self.root / "legacy_miui14.mtz"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(self.apk), str(legacy_mtz),
             "--title", "吐司测试", "--author", "Brhiza", "--version", "1.9.8", "--ui", "14"],
            check=True,
            capture_output=True,
            text=True,
        )
        with ZipFile(legacy_mtz) as zf:
            desc = ET.fromstring(zf.read("description.xml"))
            self.assertEqual(desc.findtext("uiVersion"), "14")
            self.assertEqual(desc.findtext("miuiAdapterVersion"), "2.0")
            with ZipFile(BytesIO(zf.read("icons"))) as icons:
                ltc = icons.read("transform_config.xml")
                self.assertIn(b"<PointsMapping>", ltc)
                self.assertIn(b"54dp", ltc)
        legacy_report = audit_theme(legacy_mtz)
        self.assertTrue(legacy_report["ok"], f"MIUI 14 MTZ 体检应通过：{legacy_report['errors']}")

        bad_hyperos_tc = self.root / "bad_hyperos_tc.mtz"
        def poison_hyperos_tc(entries):
            out = []
            for i, d in entries:
                if i.filename == "icons":
                    buf = BytesIO()
                    with ZipFile(BytesIO(d)) as zin, ZipFile(buf, "w") as zout:
                        for ii in zin.infolist():
                            data = zin.read(ii.filename)
                            if ii.filename == "transform_config.xml":
                                data = data.replace(
                                    b"</IconTransform>",
                                    b'  <PointsMapping/>\n  <OverridedIrregularContentWidth value="54dp"/>\n</IconTransform>',
                                )
                            zi = ZipInfo(ii.filename, date_time=ii.date_time)
                            zi.create_system = ii.create_system
                            zi.compress_type = ii.compress_type
                            zi.external_attr = ii.external_attr
                            zi.flag_bits = ii.flag_bits
                            zout.writestr(zi, data)
                    d = buf.getvalue()
                out.append((i, d))
            return out
        _rewrite_zip(self.outputs["mtz"], bad_hyperos_tc, poison_hyperos_tc)
        tc_errs = audit_theme(bad_hyperos_tc)["errors"]
        self.assertTrue(any("PointsMapping" in e for e in tc_errs), f"应拦截澎湃 OS 老版 PointsMapping：{tc_errs}")

        bad_missing_mask = self.root / "bad_missing_mask.mtz"
        def drop_mask(entries):
            out = []
            for i, d in entries:
                if i.filename == "icons":
                    buf = BytesIO()
                    with ZipFile(BytesIO(d)) as zin, ZipFile(buf, "w") as zout:
                        for ii in zin.infolist():
                            data = zin.read(ii.filename)
                            if ii.filename == "transform_config.xml":
                                data = b'<?xml version="1.0" encoding="UTF-8"?>\n<IconTransform><Config name="UseDynamicIcon" value="false"/></IconTransform>\n'
                            zi = ZipInfo(ii.filename, date_time=ii.date_time)
                            zi.create_system = ii.create_system
                            zi.compress_type = ii.compress_type
                            zi.external_attr = ii.external_attr
                            zi.flag_bits = ii.flag_bits
                            zout.writestr(zi, data)
                    d = buf.getvalue()
                out.append((i, d))
            return out
        _rewrite_zip(self.outputs["mtz"], bad_missing_mask, drop_mask)
        mask_errs = audit_theme(bad_missing_mask)["errors"]
        self.assertTrue(any("ConfigIconMask" in e for e in mask_errs), f"应拦截缺少 ConfigIconMask：{mask_errs}")

    def test_stage_apk_dynamic_resources(self):
        sys.path.insert(0, str(ROOT / "framework"))
        import theme_dynamic

        dyn_src = self.root / "apk_dyn_src"
        dyn_src.mkdir()
        for name in (
            "calendar_bg.png", "clock_bg.png", "clock_dial.png", "clock_hour.png", "clock_minute.png",
            "clock_second.png", "weather_sunny.png", "weather_rain.png",
            "weather_night_clear.png", "weather_night_cloudy.png",
        ):
            (dyn_src / name).write_bytes(_make_png((90, 150, 230, 255), size=128))
        (dyn_src / "meta.json").write_text(
            '{"calendarDateColor":"#112233","weatherTextColor":"#2C2623","weatherPillFill":"#F7FDF8EE"}',
            encoding="utf-8",
        )

        res_dir = self.root / "apk_res_stage"
        (res_dir / "raw").mkdir(parents=True)
        keep_qr = res_dir / "raw/reward_qr.png"
        keep_qr.write_bytes(b"KEEP_QR")

        count = theme_dynamic.stage_apk_dynamic_resources(dyn_src, res_dir)
        self.assertEqual(count, 3)
        self.assertEqual(keep_qr.read_bytes(), b"KEEP_QR")
        for xml_name in ("calendar.xml", "clock.xml", "weather.xml"):
            xml_path = res_dir / "raw" / xml_name
            self.assertTrue(xml_path.is_file())
            ET.fromstring(xml_path.read_bytes())
        cal_xml = (res_dir / "raw/calendar.xml").read_text(encoding="utf-8")
        clk_xml = (res_dir / "raw/clock.xml").read_text(encoding="utf-8")
        w_xml = (res_dir / "raw/weather.xml").read_text(encoding="utf-8")
        self.assertIn("#FF112233", cal_xml)
        self.assertIn('key="second_hand"', clk_xml)
        self.assertIn('res="ic_dynamic_clock_second_hand"', clk_xml)
        self.assertIn('alignX="center" alignY="center" offsetX="0dp"', w_xml)
        self.assertIn("#FFFFFFFF", w_xml)
        self.assertIn('value="1020" res="ic_dynamic_weather_night_clear"', w_xml)
        self.assertIn('value="1021" res="ic_dynamic_weather_night_cloudy"', w_xml)
        self.assertIn('res="ic_dynamic_weather_rain"', w_xml)
        self.assertIn('res="ic_dynamic_weather_sunny"', w_xml)
        for stem in (
            "ic_dynamic_calendar", "ic_dynamic_clock_background", "ic_dynamic_clock_hour_hand",
            "ic_dynamic_clock_minute_hand", "ic_dynamic_clock_second_hand",
            "ic_dynamic_weather_sunny", "ic_dynamic_weather_rain",
            "ic_dynamic_weather_night_clear", "ic_dynamic_weather_night_cloudy",
        ):
            p = res_dir / "drawable-xxhdpi" / f"{stem}.png"
            self.assertTrue(p.is_file())
            with Image.open(p) as im:
                self.assertEqual(im.size, (192, 192))
        self.assertFalse((res_dir / "drawable-nodpi").exists())

    def test_styled_font_and_weather_pill_export(self):
        font_path = Path(__file__).resolve().parents[2] / "tusi-icons-studio/studio/dynamic_fonts/silkscreen-bold-digits.ttf"
        if not font_path.is_file():
            self.skipTest("缺少私有工作室测试字体 silkscreen-bold-digits.ttf")
        font_bytes = font_path.read_bytes()
        styled_apk = self.root / "styled_dyn.apk"
        with ZipFile(self.apk, "r") as src, ZipFile(styled_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                dst.writestr(item, src.read(item.filename))
            # Include old 31-day sprites to verify calendarUseBg=true overrides them.
            for day in range(1, 32):
                dst.writestr(f"res/drawable-nodpi-v4/calendar_d{day}.png", _make_png((200, 0, 0, 255)))
            for name in (
                "calendar_bg.png", "calendar_bg_dark.png",
                "clock_dial.png", "clock_hour.png", "clock_minute.png", "clock_second.png",
                "weather_bg.png", "weather_sunny.png", "weather_cloudy.png", "weather_overcast.png",
                "weather_fog.png", "weather_rain.png", "weather_thunder.png", "weather_snow.png",
            ):
                dst.writestr(f"assets/dynamic/{name}", _make_png((235, 240, 248, 255)))
            dst.writestr("assets/dynamic/digits.ttf", font_bytes)
            dst.writestr(
                "assets/dynamic/meta.json",
                (
                    '{"calendarUseBg":true,"calendarAntiAlias":false,"calendarDateColor":"#252328",'
                    '"calendarDateY":0.59,"calendarDateSize":0.30,'
                    '"weatherTextColor":"#252328","weatherPillFill":"#FFFFFEF9",'
                    '"weatherPillBorder":"#252328","weatherPillBorderWidth":2,"weatherPillRadius":0}'
                ).encode("utf-8"),
            )

        for fmt_name, exp in (("mtz", 6), ("hwt", 4), ("hnt", 5), ("itz", 3), ("theme", 2)):
            out = self.root / f"styled_dyn.{fmt_name}"
            subprocess.run(
                [sys.executable, str(EXPORT_SCRIPT), str(styled_apk), str(out),
                 "--title", "Styled", "--author", "Brhiza", "--version", "1.0.0", "--dynamic-icons"],
                check=True, capture_output=True, text=True,
            )
            rep = audit_theme(out)
            self.assertTrue(rep["ok"], f"{fmt_name} styled errors: {rep['errors']}")
            self.assertEqual(rep["metrics"]["dynamic_icons"], exp)
            with ZipFile(out) as zf:
                if fmt_name == "mtz":
                    with ZipFile(BytesIO(zf.read("icons"))) as inner:
                        self.assertEqual(inner.read("fancy_icons/com.miui.weather2/digits.ttf"), font_bytes)
                        xml = inner.read("fancy_icons/com.miui.weather2/manifest.xml").decode("utf-8")
                        self.assertIn('fontPath="digits.ttf"', xml)
                        self.assertIn('content://weather/actualWeatherData/4', xml)
                        self.assertIn('content://weather/actualWeatherData/1', xml)
                        self.assertIn('content://weather/weather', xml)
                        self.assertIn('type="string" column="temperature"', xml)
                        self.assertNotIn('type="int" column="temperature"', xml)
                        self.assertIn('textExp="@weather_temp_clean+\'°\'"', xml)
                        self.assertIn('visibility="#has_weather_temp"', xml)
                        self.assertIn("<Rectangle ", xml)
                        self.assertIn('cornerRadius="0,0"', xml)
                        self.assertIn('fillColor="#FFFFFEF9"', xml)
                        cal25 = Image.open(BytesIO(inner.read("fancy_icons/com.android.calendar/calendar_d_25.png")))
                        self.assertNotEqual(cal25.getpixel((91, 91))[:3], (200, 0, 0))
                elif fmt_name == "hwt":
                    self.assertNotIn("com.huawei.android.launcher", zf.namelist())
                elif fmt_name == "hnt":
                    self.assertNotIn("com.hihonor.android.launcher", zf.namelist())
                elif fmt_name == "itz":
                    cal_manifest = zf.read("icons/dynamic_icon/com.bbk.calendar/manifest.xml")
                    self.assertIn(b"<dateimage>true</dateimage>", cal_manifest)
                    self.assertIn(b"<weektextsize>0</weektextsize>", cal_manifest)
                    self.assertIn(b"<weektopoffset>-300</weektopoffset>", cal_manifest)
                    self.assertIn(b"<calendardate>true</calendardate>", cal_manifest)
                    for rel in (
                        "calendar_bg.png", "calendar_bg_update.png", "calendar_bg_0.png", "calendar_bg_1.png",
                        "calendar_bg_1x1_0.png", "calendar_bg_1x1_1.png",
                        "dark/calendar_bg_1x1_0.png", "dark/calendar_bg_1x1_1.png",
                    ):
                        self.assertIn(f"icons/dynamic_icon/com.bbk.calendar/{rel}", zf.namelist())
                    # Verify calendar_bg.png stays blank (differs from baked-number 1.png).
                    self.assertNotEqual(
                        zf.read("icons/dynamic_icon/com.bbk.calendar/calendar_bg.png"),
                        zf.read("icons/dynamic_icon/com.bbk.calendar/1.png"),
                    )

    def test_full_theme_export_all_vendors_and_audit_negatives(self):
        theme_meta = (
            '{"schemaVersion":1,"style":"toast","displayName":"吐司拟物主题",'
            '"palette":{"accent":"#C86432","qsActiveBg":"#C86432","folderBgLight":"#CCFAF3E8"},'
            '"lockscreen":{"clockColor":"#FFF8EE","dateColor":"#E8D9C5","unlockHint":"上滑解锁","styleVariant":"skeuo"},'
            '"launcher":{"folderCornerRadius":22,"indicatorActive":"#C86432"}}'
        ).encode("utf-8")
        full_apk = self.root / "full_theme.apk"
        wall_buf = BytesIO()
        Image.new("RGB", (320, 640), (242, 232, 218)).save(wall_buf, "WEBP", quality=80)
        wall_webp = wall_buf.getvalue()
        land_buf = BytesIO()
        Image.new("RGB", (640, 400), (238, 226, 210)).save(land_buf, "WEBP", quality=80)
        land_webp = land_buf.getvalue()
        ui_png = _make_png((200, 100, 50, 220), size=96)
        with ZipFile(self.apk, "r") as src, ZipFile(full_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                dst.writestr(item, src.read(item.filename))
            dst.writestr("assets/theme/theme.json", theme_meta)
            dst.writestr("assets/theme/wallpaper_home_light.webp", wall_webp)
            dst.writestr("assets/theme/wallpaper_home_dark.webp", wall_webp)
            dst.writestr("assets/theme/wallpaper_lock.webp", wall_webp)
            dst.writestr("assets/theme/wallpaper_land.webp", land_webp)
            for name in (
                "folder_bg.png", "folder_bg_dark.png", "indicator_active.png", "indicator_inactive.png",
                "qs_tile_on.png", "qs_tile_off.png", "qs_tile_off_dark.png", "status_battery_frame.png",
                "lock_clock_frame.png", "lock_badge.png", "dial_btn.png", "dial_btn_dark.png", "dial_call.png",
                "mms_bubble_out.png", "mms_bubble_in.png",
                *(f"status_wifi_{i}.png" for i in range(5)),
                *(f"status_signal_{i}.png" for i in range(5)),
            ):
                dst.writestr(f"assets/theme/{name}", ui_png)
            for kind in ("wifi", "bt", "display", "sound", "battery", "storage", "security", "about"):
                dst.writestr(f"assets/theme/settings/{kind}.png", ui_png)
            for name in (
                "calendar_bg.png", "clock_dial.png", "clock_hour.png", "clock_minute.png",
                "weather_bg.png", "weather_sunny.png", "weather_cloudy.png", "weather_overcast.png",
                "weather_fog.png", "weather_rain.png", "weather_thunder.png", "weather_snow.png",
            ):
                dst.writestr(f"assets/dynamic/{name}", ui_png)
            dst.writestr("assets/dynamic/meta.json", b'{"calendarDateColor":"#262320","calendarWeekdayColor":"#D93829"}')

        for fmt_name, exp_min in (("itz", 43), ("hwt", 9), ("hnt", 22), ("mtz", 22), ("theme", 18)):
            out = self.root / f"toast_full_test.{fmt_name}"
            subprocess.run(
                [sys.executable, str(EXPORT_SCRIPT), str(full_apk), str(out),
                 "--title", "吐司完整测试", "--author", "Brhiza", "--version", "1.12.9",
                 "--full-theme", "--dynamic-icons"],
                check=True, capture_output=True, text=True,
            )
            rep = audit_theme(out)
            self.assertTrue(rep["ok"], f"{fmt_name} full errors: {rep['errors']}")
            self.assertEqual(rep["warnings"], [], f"{fmt_name} full warnings: {rep['warnings']}")
            self.assertGreaterEqual(rep["metrics"]["full_theme_modules"], exp_min, f"{fmt_name} modules low")
            if fmt_name == "itz":
                self.assertEqual(rep["metrics"]["binary_nptc"], 0)
                self.assertEqual(rep["metrics"]["sw360dp_nptc"], 0)
                with ZipFile(out) as zf:
                    names = set(zf.namelist())
                    self.assertIn(b"<iconsneedredraw>0</iconsneedredraw>", zf.read("launcher/iconsize.xml"))
                    self.assertIn(b"<iconsneedredraw>0</iconsneedredraw>", zf.read("launcher/xxxhdpi/iconsize.xml"))
                    self.assertIn(b"<shape>0</shape>", zf.read("launcher/xxxhdpi/iconsize.xml"))
                    from framework.theme_full import _vivo_iconsize_xml
                    fw_xml = _vivo_iconsize_xml(
                        {"style": "fangwu", "folderCornerRadius": 22, "folderBgLight": "#CCFAF3E8", "folderTextLight": "#FF2B241E"},
                        True,
                    )
                    self.assertIn(b"<iconsneedredraw>0</iconsneedredraw>", fw_xml)
                    self.assertIn(b"<shape>0</shape>", fw_xml)
                    ios6_xml = _vivo_iconsize_xml(
                        {"style": "ios6", "folderCornerRadius": 20, "folderBgLight": "#D9E1E9F4", "folderTextLight": "#FF152236"},
                        True,
                    )
                    self.assertIn(b"<iconsneedredraw>0</iconsneedredraw>", ios6_xml)
                    self.assertIn(b"<shape>0</shape>", ios6_xml)
                    for req in ("lockscreen", "vivo", "com.android.systemui", "com.vivo.systemuiplugin", "com.bbk.launcher2",
                                "com.android.settings", "com.android.dialer", "com.android.contacts",
                                "com.android.incallui", "com.android.mms", "com.android.filemanager",
                                "com.vivo.notes", "com.android.notes", "com.vivo.gallery", "com.vivo.browser",
                                "com.android.bbkmusic", "com.bbk.calendar", "com.vivo.soundrecorder",
                                "com.android.bbksoundrecorder", "com.iqoo.secure", "com.vivo.imanager",
                                "com.vivo.musicwidgetmix", "com.vivo.widgetweather",
                                "com.vivo.doubletimezoneclock", "com.vivo.widget.timemanager",
                                "com.vivo.widget.gallery", "com.vivo.originui.aar", "com.vivo.originui", "originui",
                                "com.vivo.wallet", "com.android.bbkcalculator", "com.vivo.weather",
                                "com.android.packageinstaller", "launcher/app_group_info.xml", "framework-res"):
                        self.assertIn(req, names)
                    with ZipFile(BytesIO(zf.read("lockscreen"))) as lsz:
                        self.assertEqual([n for n in lsz.namelist() if not n.endswith("/")], ["lockscreen.itz"])
                        self.assertEqual(lsz.getinfo("lockscreen.itz").compress_type, ZIP_DEFLATED)
                        with ZipFile(BytesIO(lsz.read("lockscreen.itz"))) as li:
                            self.assertIn("lockscreen/1720772889149.zip", li.namelist())
                            self.assertIn("preview/preview_lockscreen_0.jpg", li.namelist())
                            self.assertIn("preview/preview_lockscreen_1.jpg", li.namelist())
                            dxml = li.read("description.xml").decode("utf-8")
                            self.assertIn("<![CDATA[-12]]>", dxml)
                            self.assertIn("<![CDATA[1720772889149]]>", dxml)
                            self.assertEqual(li.getinfo("lockscreen/1720772889149.zip").compress_type, ZIP_DEFLATED)
                            with ZipFile(BytesIO(li.read("lockscreen/1720772889149.zip"))) as lin:
                                vxml = lin.read("manifest.xml").decode("utf-8")
                                self.assertIn("clock_mode", vxml)
                                self.assertIn("max(#screen_height,2400)", vxml)
                                self.assertIn('cornerRadius="3,3"', vxml)
                                self.assertIn("正在充电", vxml)
                                self.assertIn("min(max(#battery_level,0),100)*4.8", vxml)
                                self.assertNotIn("#FFD4A259", vxml)
                                self.assertNotIn("#FFE8C280", vxml)
                    with ZipFile(BytesIO(zf.read("com.android.systemui"))) as sz:
                        self.assertIn(b"<vivo_theme_values>", sz.read("theme_values.xml"))
                        self.assertIn("vivo_battery_20_19_color.png", sz.namelist())
                        self.assertIn("vivo_battery_charge_20_00_white.png", sz.namelist())
                    with ZipFile(BytesIO(zf.read("vivo"))) as vz:
                        vxml_all = vz.read("theme_values.xml")
                        self.assertIn(b"originui_dialog_background", vxml_all)
                        self.assertIn(b"originui_button_fill_color_rom13_0", vxml_all)
                    with ZipFile(BytesIO(zf.read("com.android.bbksoundrecorder"))) as rz:
                        rxml = rz.read("theme_values.xml")
                        self.assertNotIn(b'name="window_background"', rxml)
                        self.assertIn(b'name="white_window_background_color"', rxml)
                        self.assertIn(b'name="os4_main_color"', rxml)
                    with ZipFile(BytesIO(zf.read("com.android.dialer"))) as dlz:
                        self.assertNotIn(b'name="theme_fab_bg_color"', dlz.read("theme_values.xml"))
                # Verify OS 4/5 dual-track compatibility mode also passes audit.
                out45 = self.root / "toast_full_os45.itz"
                subprocess.run(
                    [sys.executable, str(EXPORT_SCRIPT), str(full_apk), str(out45),
                     "--title", "吐司OS45测试", "--author", "Brhiza", "--version", "1.12.9",
                     "--full-theme", "--dynamic-icons", "--vivo-os", "os4-5"],
                    check=True, capture_output=True, text=True,
                )
                rep45 = audit_theme(out45)
                self.assertTrue(rep45["ok"], f"os4-5 errors: {rep45['errors']}")
                self.assertEqual(rep45["metrics"]["binary_nptc"], 0)
                self.assertGreater(rep45["metrics"]["sw360dp_nptc"], 0)
            if fmt_name == "hnt":
                with ZipFile(out) as zf:
                    for req in (
                        "com.hihonor.contacts", "com.hihonor.mms", "com.android.incallui",
                        "com.hihonor.filemanager", "com.hihonor.deskclock", "com.hihonor.calendar",
                        "com.hihonor.notepad", "com.android.systemui.notification",
                        "com.android.phone", "com.android.server.telecom", "com.hihonor.phone.recorder",
                        "com.hihonor.photos", "com.hihonor.systemmanager", "com.hihonor.phoneservice",
                        "com.hihonor.health", "com.hihonor.magichome", "com.hihonor.parentcontrol",
                        "com.hihonor.assistant", "com.android.systemui.status",
                    ):
                        self.assertIn(req, zf.namelist())
                    self.assertIn(b'dynamicPath="lockscreen"', zf.read("unlock/theme.xml"))
                    self.assertIn(b"clock_mode", zf.read("unlock/lockscreen/manifest.xml"))
                    self.assertIn(b"#battery_level", zf.read("unlock/lockscreen/manifest.xml"))
                    self.assertNotIn("com.android.settings", zf.namelist())
                    self.assertEqual(ET.fromstring(zf.read("unlock/theme.xml")).tag, "HnTheme")
                    self.assertNotIn("unlock/lock_clock_frame.png", zf.namelist())
                    with ZipFile(BytesIO(zf.read("com.hihonor.notepad"))) as npz:
                        self.assertEqual(len(ET.fromstring(npz.read("theme.xml")).findall("color")), 15)
                    with ZipFile(BytesIO(zf.read("com.android.systemui.notification"))) as nfz:
                        self.assertIn(b"hnnotification_center_theme_color", nfz.read("theme.xml"))
                    with ZipFile(BytesIO(zf.read("com.hihonor.android.launcher"))) as lz:
                        self.assertIn(b"calendar_dynamic_date", lz.read("theme.xml"))
                        self.assertEqual(ET.fromstring(lz.read("theme.xml")).tag, "resources")
                    with ZipFile(BytesIO(zf.read("com.android.systemui.status"))) as st_mod:
                        st_names = set(st_mod.namelist())
                        self.assertIn("theme.xml", st_names)
                        self.assertIn("night/theme.xml", st_names)
                        self.assertIn("res/drawable-xxhdpi/stat_sys_wifi_signal_4.png", st_names)
                        self.assertIn("res/drawable-xxhdpi/ic_statusbar_battery_supercharge.png", st_names)
                        with Image.open(BytesIO(st_mod.read("res/drawable-xxhdpi/stat_sys_wifi_signal_4.png"))) as wi:
                            self.assertEqual(wi.size, (42, 30))
                        with Image.open(BytesIO(st_mod.read("res/drawable-xxhdpi/ic_statusbar_battery.png"))) as bi:
                            self.assertEqual(bi.size, (42, 30))
                    with ZipFile(BytesIO(zf.read("com.android.systemui"))) as stz:
                        self.assertIn("res/drawable-night-xxhdpi/volume_popup.9.png", stz.namelist())
            if fmt_name == "hwt":
                with ZipFile(out) as zf:
                    for req in (
                        "framework-res-hwext", "com.huawei.android.launcher", "com.android.contacts",
                        "com.android.mms", "com.android.incallui", "com.android.phone",
                        "com.android.server.telecom", "com.huawei.phone.recorder",
                    ):
                        self.assertIn(req, zf.namelist())
                    self.assertNotIn("com.huawei.contacts", zf.namelist())
                    self.assertNotIn("com.android.settings", zf.namelist())
                    self.assertEqual(ET.fromstring(zf.read("unlock/theme.xml")).tag, "HWTheme")
                    self.assertIn(b'dynamicPath="lockscreen"', zf.read("unlock/theme.xml"))
                    self.assertIn(b"clock_mode", zf.read("unlock/lockscreen/manifest.xml"))
                    self.assertNotIn("unlock/lock_clock_frame.png", zf.namelist())
            if fmt_name == "mtz":
                with ZipFile(out) as zf:
                    for req in (
                        "miui.systemui.plugin", "com.miui.securitycenter", "framework-res",
                        "framework-miui-res", "clock_2x4", "clock_2x2", "com.android.deskclock",
                        "com.miui.calculator", "com.android.calendar", "com.miui.notes",
                        "com.miui.weather2", "com.android.fileexplorer", "com.android.thememanager",
                        "com.miui.gallery", "com.miui.powerkeeper",
                    ):
                        self.assertIn(req, zf.namelist())
                    with Image.open(BytesIO(zf.read("wallpaper/default_wallpaper.jpg"))) as im:
                        self.assertEqual(im.size, (1440, 3200))
                    with ZipFile(BytesIO(zf.read("lockscreen"))) as lsz:
                        mlxml = lsz.read("advance/manifest.xml")
                        self.assertIn(b"#screen_height", mlxml)
                        self.assertIn(b"clock_mode", mlxml)
                        self.assertIn(b"#battery_level", mlxml)
                    with ZipFile(BytesIO(zf.read("clock_2x4"))) as csz:
                        self.assertIn(b"widget_mode", csz.read("advance/manifest.xml"))
                    with ZipFile(BytesIO(zf.read("clock_2x2"))) as csz2:
                        self.assertIn(b"widget_mode", csz2.read("advance/manifest.xml"))
                    with ZipFile(BytesIO(zf.read("com.android.systemui"))) as sz:
                        self.assertIn(b'template="LightTemplate"', sz.read("theme_values.xml"))
                        self.assertIn("nightmode/res/drawable-xxhdpi/notification_heads_up_transparent_bg.9.png", sz.namelist())
                    with ZipFile(BytesIO(zf.read("com.android.contacts"))) as cz:
                        cnames = set(cz.namelist())
                        self.assertIn("res/drawable-xxhdpi/dialer_btn_call_sim1_bg.9.png", cnames)
                        self.assertIn("res/drawable-xxhdpi/dialer_btn_call_sim2_bg.9.png", cnames)
                        self.assertIn("res/drawable-xxhdpi/dialer_background_new.9.png", cnames)
                        self.assertIn(b"miuix_navigator_default_color_mode", cz.read("theme_values.xml"))
                    with ZipFile(BytesIO(zf.read("miui.systemui.plugin"))) as pz:
                        pnames = set(pz.namelist())
                        self.assertIn("res/drawable-xxhdpi/qs_card_background_enabled.9.png", pnames)
                        self.assertIn("res/drawable-xxhdpi/qs_mini_card_background_enabled.9.png", pnames)
                        self.assertIn("res/drawable-xxhdpi/tf_panel_background.9.png", pnames)
                    with ZipFile(BytesIO(zf.read("com.android.mms"))) as mz:
                        mxml = mz.read("theme_values.xml")
                        self.assertIn(b"recent_recipient_text_bg_color", mxml)
                        self.assertIn(b"miuix_navigator_default_color_mode", mxml)
            if fmt_name == "theme":
                with ZipFile(out) as zf:
                    for req in (
                        "assets", "com.android.launcher", "com.android.incallui", "com.coloros.alarmclock",
                        "com.coloros.calculator", "com.coloros.calendar", "com.coloros.filemanager",
                        "com.coloros.note", "com.coloros.weather2", "com.coloros.phonemanager",
                        "com.coloros.gallery3d", "com.oplus.battery", "com.oplus.notificationmanager",
                    ):
                        self.assertIn(req, zf.namelist())
                    self.assertNotIn("com.oppo.launcher", zf.namelist())
                    self.assertNotIn("framework-res", zf.namelist())
                    with ZipFile(BytesIO(zf.read("lockscreen"))) as lsz:
                        for rm in ("advance/manifest.xml", "advance/19x9/manifest.xml", "advance/20x9/manifest.xml", "advance/11x5/manifest.xml"):
                            self.assertIn(rm, lsz.namelist())
                            rxml = lsz.read(rm)
                            self.assertIn(b"clock_mode", rxml)
                            self.assertIn(b"#battery_level", rxml)
                    with Image.open(BytesIO(zf.read("picture/res/drawable-xxhdpi/preview_menu.png"))) as im:
                        self.assertEqual(im.size, (1080, 2400))

        # Audit negative: broken XML inside nested module ZIP.
        bad_mod = self.root / "bad_mod.mtz"
        def break_mod(entries):
            out = []
            for i, d in entries:
                if i.filename == "com.android.systemui":
                    buf = BytesIO()
                    with ZipFile(BytesIO(d)) as zin, ZipFile(buf, "w") as zout:
                        for ii in zin.infolist():
                            payload = b"<broken" if ii.filename == "theme_values.xml" else zin.read(ii.filename)
                            zi = ZipInfo(ii.filename, date_time=ii.date_time)
                            zi.create_system = ii.create_system
                            zi.compress_type = ii.compress_type
                            zi.external_attr = ii.external_attr
                            zi.flag_bits = ii.flag_bits
                            zout.writestr(zi, payload)
                    d = buf.getvalue()
                out.append((i, d))
            return out
        _rewrite_zip(self.root / "toast_full_test.mtz", bad_mod, break_mod)
        self.assertFalse(audit_theme(bad_mod)["ok"])

        # Audit negative: uncompiled .9.png (missing npTc) inside non-ITZ nested module ZIP.
        bad_nptc = self.root / "bad_nptc.hwt"
        def add_uncompiled_nine(entries):
            out = []
            for i, d in entries:
                if i.filename == "com.android.systemui":
                    buf = BytesIO()
                    with ZipFile(BytesIO(d)) as zin, ZipFile(buf, "w") as zout:
                        for ii in zin.infolist():
                            zi = ZipInfo(ii.filename, date_time=ii.date_time)
                            zi.create_system = ii.create_system
                            zi.compress_type = ii.compress_type
                            zi.external_attr = ii.external_attr
                            zi.flag_bits = ii.flag_bits
                            zout.writestr(zi, zin.read(ii.filename))
                        fi = ZipInfo("res/drawable-xxhdpi/uncompiled.9.png")
                        fi.create_system = 0
                        fi.external_attr = 0x20
                        zout.writestr(fi, b"\x89PNG\r\n\x1a\nxxxxIEND")
                    d = buf.getvalue()
                out.append((i, d))
            return out
        _rewrite_zip(self.root / "toast_full_test.hwt", bad_nptc, add_uncompiled_nine)
        self.assertTrue(any("npTc" in e for e in audit_theme(bad_nptc)["errors"]))

        # Audit negative: ColorOS missing declared package in packageInfo.
        bad_pkg = self.root / "bad_pkg.theme"
        _rewrite_zip(
            self.root / "toast_full_test.theme",
            bad_pkg,
            lambda entries: [
                (i, d.replace(b'<package name="com.coloros.alarmclock" version="002" />', b"") if i.filename == "themeInfo.xml" else d)
                for i, d in entries
            ],
        )
        self.assertTrue(any("com.coloros.alarmclock" in e for e in audit_theme(bad_pkg)["errors"]))

        # Audit negative: MTZ boots/bootanimation.zip with DEFLATED entry must be rejected.
        bad_boot = self.root / "bad_boot.mtz"
        boot_buf = BytesIO()
        with ZipFile(boot_buf, "w") as bz:
            di = ZipInfo("desc.txt")
            di.create_system = 0
            di.external_attr = 0x20
            bz.writestr(di, b"240 240 24\np 1 0 part0\n", compress_type=ZIP_DEFLATED)
            pdir = ZipInfo("part0/")
            pdir.create_system = 0
            pdir.external_attr = 0x10
            bz.writestr(pdir, b"", compress_type=ZIP_STORED)
            fi = ZipInfo("part0/0000.png")
            fi.create_system = 0
            fi.external_attr = 0x20
            bz.writestr(fi, _make_png((0, 0, 0, 255), 32), compress_type=ZIP_STORED)
        def inject_bad_boot(entries):
            bdir = ZipInfo("boots/")
            bdir.create_system = 0
            bdir.external_attr = 0x10
            bzi = ZipInfo("boots/bootanimation.zip")
            bzi.create_system = 0
            bzi.external_attr = 0x20
            bzi.compress_type = ZIP_STORED
            return [*entries, (bdir, b""), (bzi, boot_buf.getvalue())]
        _rewrite_zip(self.root / "toast_full_test.mtz", bad_boot, inject_bad_boot)
        self.assertTrue(any("ZIP_STORED" in e for e in audit_theme(bad_boot)["errors"]))

    def test_installed_packages_filter_keeps_only_installed_and_aliases(self):
        ext_apk = self.root / "installed_filter.apk"
        with ZipFile(self.apk, "r") as src, ZipFile(ext_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                if item.filename == "assets/appfilter.xml":
                    xml_txt = src.read(item.filename).decode("utf-8").replace(
                        "</resources>",
                        '  <item component="ComponentInfo{com.ss.android.ugc.aweme/com.ss.android.ugc.aweme.main.MainActivity}" drawable="market" />\n'
                        '  <item component="ComponentInfo{com.xingin.xhs/com.xingin.xhs.index.v2.IndexActivityV2}" drawable="gallery" />\n'
                        '  <item component="ComponentInfo{com.demo.gamea/com.unity3d.player.UnityPlayerActivity}" drawable="market" />\n'
                        '  <item component="ComponentInfo{com.demo.gameb/com.unity3d.player.UnityPlayerActivity}" drawable="gallery" />\n'
                        '  <item component="ComponentInfo{com.uninstalled.filler/com.uninstalled.filler.Main}" drawable="calc" />\n'
                        "</resources>",
                    )
                    dst.writestr(item, xml_txt.encode("utf-8"))
                else:
                    dst.writestr(item, src.read(item.filename))
        pkg_file = self.root / "installed.txt"
        pkg_file.write_text(
            "package:com.ss.android.ugc.aweme\n"
            "package:com.xingin.xhs\n"
            "package:com.demo.gamea\n"
            "package:com.demo.gameb\n"
            "package:com.android.bbkcalculator\n",
            encoding="utf-8",
        )
        out = self.root / "installed_only.itz"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(ext_apk), str(out),
             "--title", "仅本机测试", "--author", "Brhiza", "--version", "1.12.9",
             "--installed-packages", str(pkg_file)],
            check=True, capture_output=True, text=True,
        )
        rep = audit_theme(out)
        self.assertTrue(rep["ok"], f"installed_only errors: {rep['errors']}")
        self.assertEqual(rep["warnings"], [], f"installed_only warnings: {rep['warnings']}")
        with ZipFile(out) as zf:
            icons = {n for n in zf.namelist() if n.startswith("icons/") and n.endswith(".png")}
            self.assertIn("icons/com.ss.android.ugc.aweme.png", icons)
            self.assertNotIn("icons/com.ss.android.ugc.aweme.main.MainActivity.png", icons)
            self.assertIn("icons/com.xingin.xhs.png", icons)
            self.assertNotIn("icons/com.xingin.xhs.index.v2.IndexActivityV2.png", icons)
            self.assertIn("icons/com.demo.gamea.png", icons)
            self.assertIn("icons/com.demo.gameb.png", icons)
            self.assertNotIn("icons/com.unity3d.player.UnityPlayerActivity.png", icons)
            self.assertIn("icons/com.android.bbkcalculator.png", icons)
            self.assertIn("icons/com.bbk.calculator.png", icons)
            self.assertNotIn("icons/com.uninstalled.filler.png", icons)
            self.assertNotIn("icons/com.miui.gallery.png", icons)
            self.assertNotIn("icons/com.huawei.browser.png", icons)

    def test_v9_no_cc_switch_overrides_and_battery_20_colors(self):
        webp_anim = _make_webp((200, 90, 40, 255), size=48)
        png_off = _make_png((74, 63, 53, 255), size=48)
        png_vol = _make_png((10, 20, 30, 255), size=48)
        png_music_bg = _make_png((245, 232, 215, 255), size=48)
        png_footer_vol = _make_png((235, 222, 205, 255), size=48)
        png_power = _make_png((200, 100, 50, 255), size=48)
        theme_meta = (
            '{"schemaVersion":1,"style":"toast","displayName":"吐司拟物主题",'
            '"palette":{"accent":"#C86432","qsActiveBg":"#C86432","folderBgLight":"#CCFAF3E8"},'
            '"lockscreen":{"clockColor":"#FFF8EE","dateColor":"#E8D9C5","unlockHint":"上滑解锁","styleVariant":"skeuo"},'
            '"launcher":{"folderCornerRadius":22,"indicatorActive":"#C86432"}}'
        ).encode("utf-8")
        wall_buf = BytesIO()
        Image.new("RGB", (320, 640), (242, 232, 218)).save(wall_buf, "WEBP", quality=80)
        land_buf = BytesIO()
        Image.new("RGB", (640, 400), (238, 226, 210)).save(land_buf, "WEBP", quality=80)
        v9_apk = self.root / "v9_full.apk"
        with ZipFile(self.apk, "r") as src, ZipFile(v9_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                dst.writestr(item, src.read(item.filename))
            dst.writestr("assets/theme/theme.json", theme_meta)
            dst.writestr("assets/theme/wallpaper_home_light.webp", wall_buf.getvalue())
            dst.writestr("assets/theme/wallpaper_home_dark.webp", wall_buf.getvalue())
            dst.writestr("assets/theme/wallpaper_lock.webp", wall_buf.getvalue())
            dst.writestr("assets/theme/wallpaper_land.webp", land_buf.getvalue())
            # Legacy qs/cc/focus files must be completely ignored by v9.0 engine.
            dst.writestr("assets/theme/qs/qs_wifi_on.webp", webp_anim)
            dst.writestr("assets/theme/qs/qs_wifi_off.png", png_off)
            dst.writestr("assets/theme/qs/qs_monster_off.png", png_off)
            dst.writestr("assets/theme/focus/sleep_on.webp", webp_anim)
            dst.writestr("assets/theme/focus/sleep_off.png", png_off)
            dst.writestr("assets/theme/cc/cc_setting.png", png_off)
            dst.writestr("assets/theme/cc/cc_music_play.png", png_off)
            dst.writestr("assets/theme/cc/cc_volume_speaker.png", png_off)
            dst.writestr("assets/theme/cc/cc_focus_guide.png", png_off)
            # Kept v9.0 assets
            dst.writestr("assets/theme/qs_music_tile_bg.png", png_music_bg)
            dst.writestr("assets/theme/footer_volume_bg.png", png_footer_vol)
            dst.writestr("assets/theme/vol/vol_media_light.png", png_vol)
            dst.writestr("assets/theme/vol/vol_media_mute_light.png", png_vol)
            for pk in ("reboot", "shutdown", "sos", "update"):
                dst.writestr(f"assets/theme/power/{pk}.png", png_power)

        out = self.root / "toast_v9.itz"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(v9_apk), str(out),
             "--title", "V90测试", "--author", "Brhiza", "--version", "1.12.9", "--full-theme"],
            check=True, capture_output=True, text=True,
        )
        rep = audit_theme(out)
        self.assertTrue(rep["ok"], f"v9 errors: {rep['errors']}")
        self.assertEqual(rep["warnings"], [], f"v9 warnings: {rep['warnings']}")
        forbidden_prefixes = (
            "vivo_super_qs_", "vivo_quick_settings_", "vivo_qs_focus_mode_", "qs_control_center_music_icon_",
        )
        with ZipFile(out) as zf:
            with ZipFile(BytesIO(zf.read("com.vivo.systemuiplugin"))) as pz:
                for fn in pz.namelist():
                    self.assertFalse(fn.startswith(forbidden_prefixes), f"forbidden plugin entry: {fn}")
                self.assertEqual(pz.read("control_center_music_qs_tile_bg.png"), png_music_bg)
                self.assertEqual(pz.read("vivo_footer_volume_bg.png"), png_footer_vol)
                self.assertEqual(pz.read("vivo_volume_ic_audio_vol.png"), png_vol)
                for pw_fn in ("vivo_reboot_image.png", "vivo_shutdown_image.png", "vivo_shutdown_sos_button.png", "vivo_shutdown_dialog_update.png"):
                    self.assertEqual(pz.read(pw_fn), png_power)
                tv_xml = pz.read("theme_values.xml").decode("utf-8")
                self.assertIn("vivo_qs_battery_default_color", tv_xml)
                self.assertIn("vivo_qs_battery_click_color", tv_xml)
                self.assertIn("vivo_qs_battery_black_thme_fill_color", tv_xml)
                self.assertIn("vivo_qs_battery_spring_thme_fill_active_color", tv_xml)
                self.assertIn('name="vivo_qs_battery_default_theme_fill_color">#FF8C4E2B</color>', tv_xml)
            with ZipFile(BytesIO(zf.read("com.android.systemui"))) as sz:
                self.assertEqual(sz.read("vivo_volume_ic_audio_vol.png"), png_vol)
                for fn in sz.namelist():
                    self.assertFalse(fn.startswith("vivo_qs_focus_mode_"), f"forbidden sysui entry: {fn}")

        # Audit negative: injecting any forbidden CC switch/focus/music-btn override or dropping a battery key must fail.
        bad_v9 = self.root / "bad_v9_cc.itz"
        def poison_v9(entries):
            out_entries = []
            for i, d in entries:
                if i.filename == "com.vivo.systemuiplugin":
                    buf = BytesIO()
                    with ZipFile(BytesIO(d)) as zin, ZipFile(buf, "w") as zout:
                        for ii in zin.infolist():
                            payload = zin.read(ii.filename)
                            if ii.filename == "theme_values.xml":
                                payload = payload.replace(b"vivo_qs_battery_default_color", b"removed_key")
                            zi = ZipInfo(ii.filename, date_time=ii.date_time)
                            zi.create_system = ii.create_system
                            zi.compress_type = ii.compress_type
                            zi.external_attr = ii.external_attr
                            zi.flag_bits = ii.flag_bits
                            zout.writestr(zi, payload)
                        for bad_fn, bad_payload in (
                            ("vivo_super_qs_wifi_on.png", png_off),
                            ("vivo_super_qs_bt_on.webp", webp_anim),
                            ("vivo_quick_settings_fm_guide_active.png", png_off),
                            ("vivo_qs_focus_mode_sleep_on.png", png_off),
                            ("qs_control_center_music_icon_play.png", png_off),
                        ):
                            zi = ZipInfo(bad_fn)
                            zi.create_system = 0
                            zi.external_attr = 0x20
                            zout.writestr(zi, bad_payload)
                    d = buf.getvalue()
                out_entries.append((i, d))
            return out_entries
        _rewrite_zip(out, bad_v9, poison_v9)
        bad_errs = audit_theme(bad_v9)["errors"]
        self.assertTrue(any("vivo_super_qs_wifi_on.png" in e for e in bad_errs))
        self.assertTrue(any("vivo_super_qs_bt_on.webp" in e for e in bad_errs))
        self.assertTrue(any("vivo_quick_settings_fm_guide_active.png" in e for e in bad_errs))
        self.assertTrue(any("vivo_qs_focus_mode_sleep_on.png" in e for e in bad_errs))
        self.assertTrue(any("qs_control_center_music_icon_play.png" in e for e in bad_errs))
        self.assertTrue(any("省电模式电池配色键" in e for e in bad_errs))

        # Verify derived palette for non-toast/sugar/voxel style (e.g. liuli).
        liuli_apk = self.root / "v9_liuli.apk"
        liuli_meta = (
            '{"schemaVersion":1,"style":"liuli","displayName":"吐司琉璃主题",'
            '"palette":{"accent":"#2E86AB","accentSecondary":"#1B5E7A",'
            '"surfaceLight":"#F0F7FA","surfaceCardLight":"#FFFFFF","textPrimaryDark":"#EAF6FA"}}'
        ).encode("utf-8")
        with ZipFile(self.apk, "r") as src, ZipFile(liuli_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                dst.writestr(item, src.read(item.filename))
            dst.writestr("assets/theme/theme.json", liuli_meta)
            dst.writestr("assets/theme/wallpaper_home_light.webp", wall_buf.getvalue())
            dst.writestr("assets/theme/wallpaper_home_dark.webp", wall_buf.getvalue())
            dst.writestr("assets/theme/wallpaper_lock.webp", wall_buf.getvalue())
            dst.writestr("assets/theme/wallpaper_land.webp", land_buf.getvalue())
        liuli_out = self.root / "liuli_v9.itz"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(liuli_apk), str(liuli_out),
             "--title", "Liuli90", "--author", "Brhiza", "--version", "1.0.0", "--full-theme"],
            check=True, capture_output=True, text=True,
        )
        self.assertTrue(audit_theme(liuli_out)["ok"])
        with ZipFile(liuli_out) as zf, ZipFile(BytesIO(zf.read("com.vivo.systemuiplugin"))) as pz:
            xml = pz.read("theme_values.xml").decode("utf-8")
            self.assertIn('name="vivo_qs_battery_black_thme_fill_color">#FFA8CFDE</color>', xml)
            self.assertIn('name="vivo_qs_battery_merge_dark_fill_color">#FFB5D7E4</color>', xml)

    def test_v12_2_accent_dark_and_monochrome_mms_title_audit(self):
        wall_buf = BytesIO()
        Image.new("RGB", (320, 640), (255, 255, 255)).save(wall_buf, "WEBP", quality=80)
        land_buf = BytesIO()
        Image.new("RGB", (640, 400), (255, 255, 255)).save(land_buf, "WEBP", quality=80)
        mac_apk = self.root / "mac84_v122.apk"
        mac_meta = (
            '{"schemaVersion":1,"style":"mac84","displayName":"吐司版画主题",'
            '"palette":{"accent":"#000000","accentPressed":"#222222",'
            '"accentDark":"#FFFFFF","accentPressedDark":"#CCCCCC",'
            '"surfaceLight":"#FFFFFF","surfaceDark":"#000000",'
            '"surfaceCardLight":"#FFFFFF","surfaceCardDark":"#000000",'
            '"textPrimaryLight":"#000000","textPrimaryDark":"#FFFFFF",'
            '"textSecondaryLight":"#000000","textSecondaryDark":"#FFFFFF",'
            '"qsActiveBg":"#000000","qsIconActive":"#FFFFFF",'
            '"mmsBubbleOut":"#000000","mmsBubbleOutText":"#FFFFFF"}}'
        ).encode("utf-8")
        with ZipFile(self.apk, "r") as src, ZipFile(mac_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                dst.writestr(item, src.read(item.filename))
            dst.writestr("assets/theme/theme.json", mac_meta)
            dst.writestr("assets/theme/wallpaper_home_light.webp", wall_buf.getvalue())
            dst.writestr("assets/theme/wallpaper_home_dark.webp", wall_buf.getvalue())
            dst.writestr("assets/theme/wallpaper_lock.webp", wall_buf.getvalue())
            dst.writestr("assets/theme/wallpaper_land.webp", land_buf.getvalue())

        # mac84 ITZ: accent == textPrimaryLight (#000000) must NOT false-positive on mms_title_text_color
        mac_itz = self.root / "mac84.itz"
        mac_mtz = self.root / "mac84.mtz"
        mac_hnt = self.root / "mac84.hnt"
        for out_p in (mac_itz, mac_mtz, mac_hnt):
            subprocess.run(
                [sys.executable, str(EXPORT_SCRIPT), str(mac_apk), str(out_p),
                 "--title", "Mac84", "--author", "Brhiza", "--version", "1.0.0", "--full-theme"],
                check=True, capture_output=True, text=True,
            )
            rep = audit_theme(out_p)
            self.assertTrue(rep["ok"], f"{out_p.name} errors: {rep['errors']}")
        with ZipFile(mac_itz) as zf, ZipFile(BytesIO(zf.read("vivo"))) as vz:
            vxml = vz.read("theme_values.xml").decode("utf-8")
            self.assertIn('name="dialog_btn_text_normal_light">#FF000000</color>', vxml)
            self.assertIn('name="dialog_btn_text_normal_dark">#FFFFFFFF</color>', vxml)
        with ZipFile(mac_mtz) as zf, ZipFile(BytesIO(zf.read("com.android.settings"))) as sz:
            self.assertIn(b'name="miuix_color_blue_light_primary_default">#FF000000</color>', sz.read("theme_values.xml"))
            nxml = sz.read("nightmode/theme_values.xml")
            self.assertIn(b'name="miuix_color_blue_light_primary_default">#FFFFFFFF</color>', nxml)
            self.assertIn(b'name="miuix_color_blue_light_primary_pressed">#FFCCCCCC</color>', nxml)
        with ZipFile(mac_hnt) as zf, ZipFile(BytesIO(zf.read("com.hihonor.contacts"))) as cz:
            nxml = cz.read("night/theme.xml")
            self.assertIn(b'name="magic_fab_bg_normal">#FFFFFFFF</color>', nxml)
            self.assertIn(b'name="magic_fab_bg_pressed">#FFCCCCCC</color>', nxml)
            self.assertIn(b'name="magic_fab_icon_start">#FF000000</color>', nxml)

        # Negative: distinct accent vs textPrimaryLight MUST still fail if mms_title_text_color == compose_send_text_color
        bad_mms_itz = self.root / "bad_mms_title.itz"
        def poison_mms_title(entries):
            out_entries = []
            for i, d in entries:
                if i.filename == "com.android.mms":
                    buf = BytesIO()
                    with ZipFile(BytesIO(d)) as zin, ZipFile(buf, "w") as zout:
                        for ii in zin.infolist():
                            payload = zin.read(ii.filename)
                            if ii.filename == "theme_values.xml":
                                payload = payload.replace(
                                    b'name="mms_title_text_color">#FF000000</color>',
                                    b'name="mms_title_text_color">#FFC85A2B</color>',
                                ).replace(
                                    b'name="compose_send_text_color">#FF000000</color>',
                                    b'name="compose_send_text_color">#FFC85A2B</color>',
                                )
                            zi = ZipInfo(ii.filename, date_time=ii.date_time)
                            zi.create_system = ii.create_system
                            zi.compress_type = ii.compress_type
                            zi.external_attr = ii.external_attr
                            zi.flag_bits = ii.flag_bits
                            zout.writestr(zi, payload)
                    d = buf.getvalue()
                out_entries.append((i, d))
            return out_entries
        _rewrite_zip(mac_itz, bad_mms_itz, poison_mms_title)
        bad_rep = audit_theme(bad_mms_itz)
        self.assertTrue(any("mms_title_text_color" in e for e in bad_rep["errors"]), bad_rep["errors"])

        # Fallback: omitting accentDark/accentPressedDark keeps accent/accentPressed
        sys.path.insert(0, str(ROOT / "framework"))
        import theme_full
        legacy_apk = self.root / "legacy_no_dark_accent.apk"
        with ZipFile(legacy_apk, "w", compression=ZIP_DEFLATED) as dst:
            dst.writestr(
                "assets/theme/theme.json",
                b'{"palette":{"accent":"#2E86AB","accentPressed":"#1B5E7A"}}',
            )
        with ZipFile(legacy_apk) as zf:
            lm = theme_full.load_meta(zf)
            self.assertEqual(lm["accentDark"], lm["accent"])
            self.assertEqual(lm["accentPressedDark"], lm["accentPressed"])
        partial_apk = self.root / "partial_dark_accent.apk"
        with ZipFile(partial_apk, "w", compression=ZIP_DEFLATED) as dst:
            dst.writestr(
                "assets/theme/theme.json",
                b'{"palette":{"accent":"#0284C7","accentPressed":"#0369A1","accentDark":"#38BDF8"}}',
            )
        with ZipFile(partial_apk) as zf:
            pm = theme_full.load_meta(zf)
            self.assertEqual(pm["accentDark"], "#FF38BDF8")
            self.assertNotEqual(pm["accentPressedDark"], pm["accentPressed"])

    def test_v12_3_compact_statusbar_and_battery_audit_guard(self):
        sys.path.insert(0, str(ROOT / "framework"))
        import theme_statusbar as tsb

        # 5 families distinct + exact 10dp=30px dimensions
        imgs = {
            st: tsb.render_battery(10, False, "charge", st)
            for st in ("toast", "sugar", "dotmatrix", "braun", "blackgold")
        }
        self.assertEqual(len(set(imgs.values())), 5)
        for st, raw in imgs.items():
            with Image.open(BytesIO(raw)) as im:
                self.assertEqual(im.size, (42, 30), st)
        for kind, exp_w in (
            ("normal", 42), ("save", 42), ("percent_in", 64), ("charge", 42),
            ("save_charge", 42), ("engine", 46), ("flash", 46), ("percent_in_charge", 64),
        ):
            with Image.open(BytesIO(tsb.render_battery(15, True, kind, "toast"))) as im:
                self.assertEqual(im.size, (exp_w, 30), kind)

        # Honor module size stays tiny (<40 KB uncompressed icons)
        hn_sb = tsb.render_honor_statusbar_icons({"style": "toast", "textPrimaryLight": "#FF261E18"})
        self.assertEqual(len(hn_sb), 35)
        self.assertLess(sum(len(v) for v in hn_sb.values()), 40 * 1024)
        vivo_sb = tsb.render_vivo_statusbar_icons({"style": "toast", "textPrimaryLight": "#FF261E18"})
        self.assertEqual(len(vivo_sb), 384)

        # Audit rejects bloated legacy 72x30 normal battery
        base_itz = self.root / "toast_full_test.itz"
        if not base_itz.exists():
            # Build standalone minimal ITZ with a poisoned battery
            full_apk = self.root / "sb_guard.apk"
            ui_png = _make_png((200, 100, 50, 220), size=32)
            with ZipFile(full_apk, "w", compression=ZIP_DEFLATED) as dst:
                dst.writestr("res/drawable-nodpi/com_example_a.png", _make_png((10, 20, 30, 255)))
                dst.writestr("assets/appfilter.xml", '<resources><item component="ComponentInfo{com.example.a/.Main}" drawable="com_example_a"/></resources>')
                dst.writestr("assets/theme/theme.json", b'{"style":"toast","displayName":"Toast"}')
                for rel in ("wallpaper_home_light.webp", "wallpaper_home_dark.webp", "wallpaper_lock.webp", "wallpaper_land.webp"):
                    wb = BytesIO()
                    Image.new("RGB", (320, 640) if "land" not in rel else (640, 400), (245, 240, 232)).save(wb, "WEBP", quality=80)
                    dst.writestr(f"assets/theme/{rel}", wb.getvalue())
                dst.writestr("assets/theme/lock_clock_frame.png", ui_png)
            base_itz = self.root / "sb_guard_base.itz"
            subprocess.run(
                [sys.executable, str(EXPORT_SCRIPT), str(full_apk), str(base_itz),
                 "--title", "SBGuard", "--author", "Brhiza", "--version", "1.0.0", "--full-theme"],
                check=True, capture_output=True, text=True,
            )
        bloat_itz = self.root / "bloat_battery.itz"
        wide_png = _make_png((255, 255, 255, 255), size=30)
        buf_wide = BytesIO()
        Image.new("RGBA", (72, 30), (255, 255, 255, 255)).save(buf_wide, "PNG")
        wide_bytes = buf_wide.getvalue()

        def poison_bat(entries):
            out = []
            for i, d in entries:
                if i.filename == "com.android.systemui":
                    nb = BytesIO()
                    with ZipFile(BytesIO(d)) as zin, ZipFile(nb, "w") as zout:
                        for ii in zin.infolist():
                            pl = wide_bytes if ii.filename == "vivo_battery_20_10_color.png" else zin.read(ii.filename)
                            zi = ZipInfo(ii.filename, date_time=ii.date_time)
                            zi.create_system = ii.create_system
                            zi.compress_type = ii.compress_type
                            zi.external_attr = ii.external_attr
                            zi.flag_bits = ii.flag_bits
                            zout.writestr(zi, pl)
                    d = nb.getvalue()
                out.append((i, d))
            return out

        _rewrite_zip(base_itz, bloat_itz, poison_bat)
        bad_rep = audit_theme(bloat_itz)
        self.assertTrue(any("电池过宽" in e for e in bad_rep["errors"]), bad_rep["errors"])

    def test_v12_3_3_wifi_activity_zero_overlap(self):
        fw_dir = str(ROOT / "framework")
        if fw_dir not in sys.path:
            sys.path.insert(0, fw_dir)
        from theme_statusbar import render_wifi, render_wifi_activity

        for style in ("toast", "sugar", "dotmatrix", "braun", "blackgold", "origami", "line", "sketch"):
            sig3 = Image.open(BytesIO(render_wifi(3, style, dark=False))).convert("RGBA")
            dsig3 = Image.open(BytesIO(render_wifi(3, style, dark=False, double_wifi=True))).convert("RGBA")
            in_img = Image.open(BytesIO(render_wifi_activity("in", style, dark=False))).convert("RGBA")
            out_img = Image.open(BytesIO(render_wifi_activity("out", style, dark=False))).convert("RGBA")
            inout_img = Image.open(BytesIO(render_wifi_activity("inout", style, dark=False))).convert("RGBA")

            for name, img in (("in", in_img), ("out", out_img), ("inout", inout_img)):
                self.assertEqual(img.size, (42, 30), f"{style} wifi_activity_{name} size {img.size}")

            sig_a = [p[3] > 0 for p in sig3.getdata()]
            dsig_a = [p[3] > 0 for p in dsig3.getdata()]
            in_a = [p[3] > 0 for p in in_img.getdata()]
            out_a = [p[3] > 0 for p in out_img.getdata()]
            in_out_overlap = sum(1 for a, b in zip(in_a, out_a) if a and b)
            wifi_overlap = sum(1 for s, a, b in zip(sig_a, in_a, out_a) if s and (a or b))
            double_overlap = sum(1 for s, a, b in zip(dsig_a, in_a, out_a) if s and (a or b))
            self.assertEqual(in_out_overlap, 0, f"{style} in/out overlap={in_out_overlap}")
            self.assertEqual(wifi_overlap, 0, f"{style} wifi/activity overlap={wifi_overlap}")
            self.assertEqual(double_overlap, 0, f"{style} double_wifi/activity overlap={double_overlap}")

    def test_v12_4_uniform_icon_scale_across_styles(self):
        import json

        def _make_filled_icon(fill_px: int, color=(64, 140, 220, 255)) -> bytes:
            im = Image.new("RGBA", (288, 288), (0, 0, 0, 0))
            off = (288 - fill_px) // 2
            im.paste(Image.new("RGBA", (fill_px, fill_px), color), (off, off))
            buf = BytesIO()
            im.save(buf, "PNG")
            return buf.getvalue()

        def _solid_bbox(im: Image.Image):
            return im.getchannel("A").point(lambda a: 255 if a > 12 else 0).getbbox()

        def _build_styled_apk(style: str, fill_px: int) -> Path:
            apk = self.root / f"uniform_{style}.apk"
            icon_bytes = _make_filled_icon(fill_px)
            with ZipFile(apk, "w", compression=ZIP_DEFLATED) as dst:
                dst.writestr("assets/appfilter.xml", '<resources><item component="ComponentInfo{com.example.uni/.Main}" drawable="uni_icon"/></resources>')
                dst.writestr("assets/aliases.tsv", b"")
                dst.writestr("res/drawable-nodpi-v4/uni_icon.png", icon_bytes)
                dst.writestr("assets/theme/theme.json", json.dumps({"style": style, "displayName": style}).encode("utf-8"))
            return apk

        toast_apk = _build_styled_apk("toast", 280)
        sugar_apk = _build_styled_apk("sugar", 280)
        glass_apk = _build_styled_apk("glass", 280)
        specs = [
            ("itz", "icons/com.example.uni.png", False, (210, 214)),
            ("mtz", "res/drawable-xxhdpi/com.example.uni.png", True, (210, 214)),
            ("hnt", "com.example.uni.png", True, (172, 176)),
            ("hwt", "com.example.uni.png", True, (180, 184)),
            ("theme", None, True, (180, 184)),
        ]
        for fmt_name, entry_path, nested, (lo, hi) in specs:
            widths = {}
            for st, apk in (("toast", toast_apk), ("sugar", sugar_apk), ("glass", glass_apk)):
                out = self.root / f"uni_{st}.{fmt_name}"
                subprocess.run(
                    [sys.executable, str(EXPORT_SCRIPT), str(apk), str(out),
                     "--title", f"Uni{st}", "--author", "Brhiza", "--version", "1.0.0"],
                    check=True, capture_output=True, text=True,
                )
                with ZipFile(out) as zf:
                    if nested:
                        with ZipFile(BytesIO(zf.read("icons"))) as inner:
                            if fmt_name == "theme":
                                idx = ET.fromstring(inner.read("allApps.xml"))
                                fname = next(e.attrib["name"] for e in idx if e.attrib["package"] == "com.example.uni")
                                raw = inner.read(f"res/drawable-xxhdpi/{fname}")
                            else:
                                raw = inner.read(entry_path)
                    else:
                        raw = zf.read(entry_path)
                with Image.open(BytesIO(raw)) as im:
                    im = im.convert("RGBA")
                    bb = _solid_bbox(im)
                    self.assertIsNotNone(bb, f"{st} {fmt_name} empty")
                    w = bb[2] - bb[0]
                    h = bb[3] - bb[1]
                    self.assertTrue(lo <= w <= hi and lo <= h <= hi, f"{st} {fmt_name} bbox={bb} w={w} h={h} not in {lo}..{hi}")
                    self.assertTrue(bb[0] > 0 and bb[1] > 0 and bb[2] < im.width and bb[3] < im.height, f"{st} {fmt_name} edge clipped: {bb} / {im.size}")
                    widths[st] = w
            self.assertLessEqual(max(widths.values()) - min(widths.values()), 2, f"{fmt_name} mismatch: {widths}")

    def test_itz_icons_before_lockscreen_and_iconkit_sync(self):
        # Verify single-source iconkit wiring inside the unified Gradle workspace.
        core_gradle = (ROOT / "core-iconkit" / "build.gradle.kts").read_text(encoding="utf-8")
        self.assertIn('java.setSrcDirs(listOf("../framework/src"))', core_gradle)
        assistant_gradle = (ROOT / "app-assistant" / "build.gradle.kts").read_text(encoding="utf-8")
        self.assertIn('implementation(project(":core-iconkit"))', assistant_gradle)
        assistant_src = ROOT / "app-assistant" / "src"
        dup_iconkit = [p for p in assistant_src.rglob("iconkit") if p.is_dir()] if assistant_src.is_dir() else []
        self.assertEqual(dup_iconkit, [], f"Duplicate iconkit dir under app-assistant/src: {dup_iconkit}")

        wall_buf = BytesIO()
        Image.new("RGB", (320, 640), (242, 232, 218)).save(wall_buf, "WEBP", quality=80)
        wall_webp = wall_buf.getvalue()
        mini_full_apk = self.root / "mini_full_order.apk"
        with ZipFile(self.apk, "r") as src, ZipFile(mini_full_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                dst.writestr(item, src.read(item.filename))
            dst.writestr(
                "assets/theme/theme.json",
                b'{"schemaVersion":1,"style":"toast","displayName":"OrderCheck","palette":{"accent":"#C86432"}}',
            )
            dst.writestr("assets/theme/wallpaper_home_light.webp", wall_webp)
            dst.writestr("assets/theme/wallpaper_home_dark.webp", wall_webp)
            dst.writestr("assets/theme/wallpaper_lock.webp", wall_webp)
            dst.writestr("assets/theme/wallpaper_land.webp", wall_webp)
            dst.writestr("assets/theme/supercard_camera_576.webp", wall_webp)

        itz_full = self.root / "slim_order_check.itz"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(mini_full_apk), str(itz_full),
             "--title", "OrderCheck", "--author", "Brhiza", "--version", "1.0.0",
             "--full-theme"],
            check=True, capture_output=True, text=True,
        )
        self.assertLessEqual(itz_full.stat().st_size, 15 * 1024 * 1024, f"synthetic full ITZ too large: {itz_full.stat().st_size}")
        with ZipFile(itz_full) as zf:
            names = zf.namelist()
            first_icon = next((i for i, n in enumerate(names) if n.startswith("icons/")), None)
            first_lock = next((i for i, n in enumerate(names) if n == "lockscreen" or n.startswith("lockscreen/")), None)
            self.assertIsNotNone(first_icon, f"missing icons/ in {names[:20]}")
            self.assertIsNotNone(first_lock, f"missing lockscreen in {names}")
            self.assertLess(first_icon, first_lock, f"icons/ ({first_icon}) must precede lockscreen ({first_lock})")
            info_map = {info.filename: info for info in zf.infolist()}
            for req in ("vivo", "lockscreen", "com.vivo.card", "com.android.systemui"):
                self.assertIn(req, info_map, f"missing {req} in full ITZ")
                self.assertEqual(info_map[req].compress_type, 0, f"{req} must be STORED")


    def test_phase2_dynamic_icon_fixes(self):
        sys.path.insert(0, str(ROOT / "framework"))
        import pack_data
        import product as product_mod
        import theme_dynamic

        # 1. HWT wide clock hand fits horizontally inside 18x192 with clean guard columns (no clipping).
        wide = Image.new("RGBA", (192, 192), (0, 0, 0, 0))
        for y in range(50, 123):
            for x in range(75, 117):  # width 42px
                wide.putpixel((x, y), (240, 240, 240, 255))
        wbuf = BytesIO()
        wide.save(wbuf, "PNG")
        fitted = theme_dynamic._fit_clock_hand_strip_png(wbuf.getvalue(), 18)
        with Image.open(BytesIO(fitted)) as fim:
            self.assertEqual(fim.size, (18, 192))
            alpha = fim.split()[3]
            self.assertFalse(any(alpha.getpixel((0, y)) > 8 for y in range(192)))
            self.assertFalse(any(alpha.getpixel((17, y)) > 8 for y in range(192)))
            bb = alpha.point(lambda a: 255 if a > 8 else 0).getbbox()
            self.assertIsNotNone(bb)
            self.assertEqual(bb[1], 50)
            self.assertEqual(bb[3], 123)

        # 2. HWT/HNT weatherBgTransparent omits ic_weather_background.png (no blank stub).
        tr_apk = self.root / "trans_weather.apk"
        with ZipFile(self.apk, "r") as src, ZipFile(tr_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                dst.writestr(item, src.read(item.filename))
            for name in (
                "weather_bg.png", "weather_sunny.png", "weather_cloudy.png", "weather_overcast.png",
                "weather_fog.png", "weather_rain.png", "weather_heavy_rain.png",
                "weather_thunder.png", "weather_snow.png", "weather_night_cloudy.png",
            ):
                dst.writestr(f"assets/dynamic/{name}", _make_png((100, 160, 230, 255)))
            dst.writestr("assets/dynamic/meta.json", b'{"weatherBgTransparent":true}')
        for fmt_name in ("hwt", "hnt"):
            out = self.root / f"trans_weather.{fmt_name}"
            subprocess.run(
                [sys.executable, str(EXPORT_SCRIPT), str(tr_apk), str(out),
                 "--title", "TransW", "--author", "Brhiza", "--version", "1.0.0", "--dynamic-icons"],
                check=True, capture_output=True, text=True,
            )
            rep = audit_theme(out)
            self.assertTrue(rep["ok"], f"{fmt_name} trans errors: {rep['errors']}")
            with ZipFile(out) as zf, ZipFile(BytesIO(zf.read("icons"))) as inner:
                w_pkg = "com.hihonor.android.totemweather" if fmt_name == "hnt" else "com.huawei.android.totemweather"
                self.assertNotIn(f"dynamic_icons/{w_pkg}/ic_weather_background.png", inner.namelist())
                self.assertIn(f"dynamic_icons/{w_pkg}/unknown.png", inner.namelist())

        # 2b. HWT weatherBgTransparent composites restrained ~0.77 squircle backing card behind sparse frameless glyphs.
        from PIL import ImageDraw
        sparse_png_im = Image.new("RGBA", (128, 128), (0, 0, 0, 0))
        ImageDraw.Draw(sparse_png_im).ellipse((44, 44, 84, 84), fill=(250, 250, 252, 255))
        sbuf = BytesIO()
        sparse_png_im.save(sbuf, "PNG")
        sparse_png = sbuf.getvalue()
        sparse_apk = self.root / "sparse_weather.apk"
        with ZipFile(self.apk, "r") as src, ZipFile(sparse_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                dst.writestr(item, src.read(item.filename))
            for name in (
                "weather_sunny.png", "weather_cloudy.png", "weather_overcast.png",
                "weather_fog.png", "weather_rain.png", "weather_heavy_rain.png",
                "weather_thunder.png", "weather_snow.png", "weather_night_cloudy.png",
            ):
                dst.writestr(f"assets/dynamic/{name}", sparse_png)
            dst.writestr("assets/dynamic/meta.json", b'{"weatherBgTransparent":true}')
        sparse_out = self.root / "sparse_weather.hwt"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(sparse_apk), str(sparse_out),
             "--title", "SparseW", "--author", "Brhiza", "--version", "1.0.0", "--dynamic-icons"],
            check=True, capture_output=True, text=True,
        )
        sparse_rep = audit_theme(sparse_out)
        self.assertTrue(sparse_rep["ok"], f"sparse hwt errors: {sparse_rep['errors']}")
        with ZipFile(sparse_out) as zf, ZipFile(BytesIO(zf.read("icons"))) as inner:
            self.assertNotIn("dynamic_icons/com.huawei.android.totemweather/ic_weather_background.png", inner.namelist())
            with Image.open(BytesIO(inner.read("dynamic_icons/com.huawei.android.totemweather/sunny.png"))) as im:
                alpha = im.convert("RGBA").split()[3]
                hist = alpha.histogram()
                cov = sum(hist[128:]) / float(192 * 192)
                self.assertGreater(cov, 0.70, f"expected squircle backing card coverage >0.70, got {cov:.3f}")
                self.assertEqual(alpha.getbbox(), (10, 10, 182, 182))

        # 2c. Xiaomi miuiAdapterVersion mapping (15->3.1, 17->3.3) and ColorOS blacklist/module versions.
        import export_themes as _et
        self.assertEqual(_et.miui_adapter_version(14), "2.0")
        self.assertEqual(_et.miui_adapter_version(15), "3.1")
        self.assertEqual(_et.miui_adapter_version(16), "3.1")
        self.assertEqual(_et.miui_adapter_version(17), "3.3")
        self.assertEqual(_et.coloros_module_version("com.android.mms", "14000"), "006")
        self.assertEqual(_et.coloros_module_version("com.android.mms", "16000"), "007")
        self.assertEqual(_et.coloros_module_version("com.android.settings", "14000"), "002")
        self.assertNotIn(
            "com.google.android.apps.messaging",
            _et.expand_vendor_aliases("theme", {"com.google.android.apps.messaging": "sms", "a.b": "ab"}),
        )

        # 2d. Explicit --miui-ui-version 17/14 and --legacy-miui-transform CLI flags.
        for label, extra_args, exp_ui, exp_adapter, want_points in (
            ("h3", ["--miui-ui-version", "17"], "17", "3.3", False),
            ("m14", ["--miui-ui-version", "14"], "14", "2.0", True),
            ("legacy", ["--legacy-miui-transform"], "14", "2.0", True),
        ):
            out = self.root / f"miui_cli_{label}.mtz"
            subprocess.run(
                [sys.executable, str(EXPORT_SCRIPT), str(self.apk), str(out),
                 "--title", f"M{label}", "--author", "Brhiza", "--version", "1.0.0", *extra_args],
                check=True, capture_output=True, text=True,
            )
            rep = audit_theme(out)
            self.assertTrue(rep["ok"], f"{label} mtz errors: {rep['errors']}")
            with ZipFile(out) as zf:
                desc = ET.fromstring(zf.read("description.xml"))
                self.assertEqual(desc.findtext("uiVersion"), exp_ui)
                self.assertEqual(desc.findtext("miuiAdapterVersion"), exp_adapter)
                with ZipFile(BytesIO(zf.read("icons"))) as inner:
                    tc = inner.read("transform_config.xml").decode("utf-8")
                    self.assertEqual("<PointsMapping>" in tc, want_points)

        # 3. stage_apk_dynamic_resources honors digits.ttf, calendarDateX, calendar_bg_dark.png, weatherTextSize.
        font_path = Path(__file__).resolve().parents[2] / "tusi-icons-studio/studio/dynamic_fonts/silkscreen-bold-digits.ttf"
        dyn_src = self.root / "apk_dyn_phase2"
        dyn_src.mkdir()
        (dyn_src / "calendar_bg.png").write_bytes(_make_png((245, 245, 245, 255), size=128))
        (dyn_src / "calendar_bg_dark.png").write_bytes(_make_png((24, 24, 30, 255), size=128))
        (dyn_src / "weather_sunny.png").write_bytes(_make_png((120, 180, 240, 255), size=128))
        if font_path.is_file():
            (dyn_src / "digits.ttf").write_bytes(font_path.read_bytes())
        (dyn_src / "meta.json").write_text(
            '{"calendarDateX":0.60,"calendarDateY":0.55,"calendarDateColor":"#112233","weatherTextSize":0.16,"weatherTextColor":"#222222"}',
            encoding="utf-8",
        )
        res_out = self.root / "apk_res_phase2"
        self.assertEqual(theme_dynamic.stage_apk_dynamic_resources(dyn_src, res_out), 2)
        self.assertTrue((res_out / "drawable-night-xxhdpi/ic_dynamic_calendar.png").is_file())
        cal_xml = (res_out / "raw/calendar.xml").read_text(encoding="utf-8")
        self.assertIn('offsetX="6dp"', cal_xml)
        if font_path.is_file():
            self.assertTrue((res_out / "font/dynamic_digits.ttf").is_file())
            self.assertIn('font="dynamic_digits"', cal_xml)
        w_xml = (res_out / "raw/weather.xml").read_text(encoding="utf-8")
        self.assertIn('textSize="14dp"', w_xml)
        self.assertIn('color="#FFFFFFFF"', w_xml)

        # 4. pack_data.py keeps <calendar> entries when assets/dynamic/{calendar_bg.png,digits.ttf} exist without calendar_d1..31.png.
        if font_path.is_file():
            fake_root = self.root / "fake_pack"
            (fake_root / "assets/dynamic").mkdir(parents=True)
            (fake_root / "res/drawable-nodpi").mkdir(parents=True)
            (fake_root / "assets/catalog.tsv").write_text(
                "toast_self\t吐司\t系统\tcom.alice.toast.demo\t\n", encoding="utf-8"
            )
            (fake_root / "assets/aliases.tsv").write_text("", encoding="utf-8")
            (fake_root / "assets/launcher-labels.tsv").write_text("", encoding="utf-8")
            (fake_root / "assets/no-launcher.tsv").write_text("", encoding="utf-8")
            (fake_root / "assets/search-aliases.tsv").write_text("", encoding="utf-8")
            (fake_root / "assets/appfilter.xml").write_text(
                '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
                '  <calendar component="ComponentInfo{com.android.calendar/com.android.calendar.AllInOneActivity}" prefix="calendar_d" />\n'
                '</resources>\n',
                encoding="utf-8",
            )
            (fake_root / "res/drawable-nodpi/toast_self.png").write_bytes(_make_png((200, 120, 60, 255), size=64))
            (fake_root / "assets/dynamic/calendar_bg.png").write_bytes(_make_png((240, 240, 240, 255), size=64))
            (fake_root / "assets/dynamic/digits.ttf").write_bytes(font_path.read_bytes())
            (fake_root / "pack.json").write_text(
                '{"style":"demo","updates":"toast-demo","grade":false,"smartisan":false,"backdrop":false,"release_mode":"on_demand"}',
                encoding="utf-8",
            )
            (fake_root / "AndroidManifest.xml").write_text(
                '<?xml version="1.0" encoding="utf-8"?>\n'
                '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.alice.toast.demo" android:versionCode="10000" android:versionName="1.0.0">\n'
                '  <application android:label="吐司演示">\n'
                '    <provider android:authorities="com.alice.toast.demo.updates"/>\n'
                '    <provider android:authorities="com.alice.toast.demo.feedback"/>\n'
                '    <provider android:authorities="com.alice.toast.demo.icons"/>\n'
                '  </application>\n'
                '</manifest>\n',
                encoding="utf-8",
            )
            prod = product_mod.Product(fake_root)
            mat = pack_data.materialize(fake_root, prod, require_complete=False)
            self.assertIn(b"<calendar ", mat.appfilter_bytes)

        # 5. Pixel-font weather pill width never overflows (-28°, 100°, -10°) and MAGISK_VIVO emits dynamic_icon/.
        if font_path.is_file():
            import re
            mf = theme_dynamic._weather_manifest(
                theme_dynamic._parse_meta_text(
                    '{"weatherTextSize":0.14,"weatherPillY":0.815,"weatherPillFill":"#E8111827","weatherPillBorder":"#00000000"}'
                ),
                has_font=True,
                font_bytes=font_path.read_bytes(),
            ).decode("utf-8")
            self.assertIn('content://weather/actualWeatherData/4', mf)
            self.assertIn('content://weather/actualWeatherData/1', mf)
            self.assertIn('content://weather/weather', mf)
            self.assertIn('type="string" column="temperature"', mf)
            self.assertNotIn('type="int" column="temperature"', mf)
            self.assertIn('textExp="@weather_temp_clean+\'°\'"', mf)
            self.assertIn('visibility="#has_weather_temp"', mf)
            self.assertNotIn("strokeColor=", mf)
            m_w = int(re.search(r'w="(\d+)"', mf).group(1))
            self.assertGreaterEqual(m_w, 94)

        mv_out = self.root / "magisk_vivo_dyn.zip"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(tr_apk), str(mv_out),
             "--title", "VivoM", "--author", "Brhiza", "--version", "1.0.0", "--magisk", "--vivo-style"],
            check=True, capture_output=True, text=True,
        )
        # Note: tr_apk only has weather, no calendar/clock, so verify audit passes cleanly.
        self.assertTrue(audit_theme(mv_out)["ok"])

        # 6. audit_themes rejects ColorOS clock without images/drawable-xxhdpi/ or angle=.
        bad_color = self.root / "bad_color_clock.theme"
        def break_color_clock(entries):
            out_entries = []
            for info, data in entries:
                if info.filename == "icons":
                    buf = BytesIO()
                    with ZipFile(BytesIO(data), "r") as zin, ZipFile(buf, "w") as zout:
                        for zi in zin.infolist():
                            zd = zin.read(zi.filename)
                            if zi.filename == "fancy_icons/ic_launcher_clock/manifest.xml":
                                zd = zd.replace(b"angle=", b"rotation=")
                            zout.writestr(zi, zd)
                    out_entries.append((info, buf.getvalue()))
                else:
                    out_entries.append((info, data))
            return out_entries
        with ZipFile(tr_apk, "r"):
            pass
        # Reuse existing self.outputs["theme"]? Build a quick color theme with clock from full_dyn.apk.
        clk_apk = self.root / "color_clk.apk"
        with ZipFile(self.apk, "r") as src, ZipFile(clk_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                dst.writestr(item, src.read(item.filename))
            for name in ("clock_dial.png", "clock_hour.png", "clock_minute.png"):
                dst.writestr(f"assets/dynamic/{name}", _make_png((100, 140, 200, 255)))
        good_color = self.root / "good_color_clk.theme"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(clk_apk), str(good_color),
             "--title", "CClk", "--author", "Brhiza", "--version", "1.0.0", "--dynamic-icons"],
            check=True, capture_output=True, text=True,
        )
        self.assertTrue(audit_theme(good_color)["ok"])
        _rewrite_zip(good_color, bad_color, break_color_clock)
        self.assertTrue(any("angle=" in e for e in audit_theme(bad_color)["errors"]))

        # 7. OriginOS 7 --vivo-os7-1x1-hands flips 1x1 min/sec to 0° while keeping hour=180° & *_2x2* = 180/0/0;
        #    !hasSecond emits valid transparent PNG stubs for clock_dial_center*.
        asym_min = Image.new("RGBA", (128, 128), (0, 0, 0, 0))
        for y in range(6, 26):
            for x in range(54, 74):
                asym_min.putpixel((x, y), (40, 180, 255, 255))
        mbuf = BytesIO()
        asym_min.save(mbuf, "PNG")
        os7_apk = self.root / "os7_clock_nosec.apk"
        with ZipFile(self.apk, "r") as src, ZipFile(os7_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                dst.writestr(item, src.read(item.filename))
            dst.writestr("assets/dynamic/clock_dial.png", _make_png((240, 240, 240, 255)))
            dst.writestr("assets/dynamic/clock_hour.png", mbuf.getvalue())
            dst.writestr("assets/dynamic/clock_minute.png", mbuf.getvalue())
        os7_itz = self.root / "os7_open.itz"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(os7_apk), str(os7_itz),
             "--title", "OS7Open", "--author", "Brhiza", "--version", "1.0.0",
             "--dynamic-icons", "--vivo-os7-1x1-hands"],
            check=True, capture_output=True, text=True,
        )
        rep_os7 = audit_theme(os7_itz)
        self.assertTrue(rep_os7["ok"], f"os7_open errors: {rep_os7['errors']}")
        with ZipFile(os7_itz) as zf:
            with Image.open(BytesIO(zf.read("icons/dynamic_icon/com.android.BBKClock/clock_hour.png"))) as him:
                self.assertGreater(him.getpixel((120, 195))[3], 200)
                self.assertEqual(him.getpixel((120, 45))[3], 0)
            with Image.open(BytesIO(zf.read("icons/dynamic_icon/com.android.BBKClock/clock_minute.png"))) as mim:
                self.assertGreater(mim.getpixel((120, 45))[3], 200)
                self.assertEqual(mim.getpixel((120, 195))[3], 0)
            with Image.open(BytesIO(zf.read("icons/dynamic_icon/com.android.BBKClock/clock_minute_2x2.png"))) as m2im:
                self.assertGreater(m2im.getpixel((120, 45))[3], 200)
            for ck in (
                "icons/dynamic_icon/com.android.BBKClock/clock_dial_center.png",
                "icons/dynamic_icon/com.android.BBKClock/clock_dial_center_2x2.png",
                "icons/dynamic_icon/com.android.BBKClock/dark/clock_dial_center_2x2.png",
            ):
                with Image.open(BytesIO(zf.read(ck))) as cim:
                    self.assertEqual(cim.size, (240, 240))
                    self.assertIsNone(cim.split()[3].getbbox())
        # Default (legacy 1x1=true) keeps 1x1 minute at 180° (bottom) while *_2x2* stays at 0° (top).
        os4_itz = self.root / "os4_legacy.itz"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(os7_apk), str(os4_itz),
             "--title", "OS4Leg", "--author", "Brhiza", "--version", "1.0.0", "--dynamic-icons"],
            check=True, capture_output=True, text=True,
        )
        rep_os4 = audit_theme(os4_itz)
        self.assertTrue(rep_os4["ok"], f"os4_legacy errors: {rep_os4['errors']}")
        with ZipFile(os4_itz) as zf:
            with Image.open(BytesIO(zf.read("icons/dynamic_icon/com.android.BBKClock/clock_minute.png"))) as mim:
                self.assertGreater(mim.getpixel((120, 195))[3], 200)
                self.assertEqual(mim.getpixel((120, 45))[3], 0)
            with Image.open(BytesIO(zf.read("icons/dynamic_icon/com.android.BBKClock/clock_minute_2x2.png"))) as m2im:
                self.assertGreater(m2im.getpixel((120, 45))[3], 200)
                self.assertEqual(m2im.getpixel((120, 195))[3], 0)

    def test_xiaomi_hyperos4_v17_features_and_audit_guards(self):
        sys.path.insert(0, str(ROOT / "framework"))
        import theme_statusbar as tsb
        import audit_themes as at_mod

        # 1. Xiaomi v17 dedicated statusbar renderer: 166 PNGs, exact v17 sizes, tri-state distinct, null-safe.
        self.assertEqual(len(tsb.render_xiaomi_statusbar_icons(None)), 166)
        sb = tsb.render_xiaomi_statusbar_icons({"style": "toast", "palette": {"accent": "#C86432"}})
        self.assertEqual(len(sb), 166)
        for fn, exp_sz in (
            ("hollow_battery_meter_radius.png", (105, 75)),
            ("hollow_battery_meter_normal.png", (105, 75)),
            ("hollow_battery_meter_normal_dark.png", (105, 75)),
            ("hollow_battery_meter_normal_tint.png", (105, 75)),
            ("hollow_battery_meter_charging.png", (30, 75)),
            ("hollow_battery_meter_quick_charging_tint.png", (30, 75)),
            ("stat_sys_wifi_signal_3.png", (60, 60)),
            ("stat_sys_signal_4_darkmode.png", (61, 60)),
            ("stat_sys_signal_vonr_vo5g_tint.png", (54, 60)),
            ("stat_sys_signal_vonr_hd_plus.png", (75, 60)),
            ("stat_sys_satellite_connected.png", (70, 60)),
        ):
            self.assertIn(fn, sb)
            with Image.open(BytesIO(sb[fn])) as im:
                self.assertEqual(im.size, exp_sz, f"{fn} size={im.size}")
        self.assertEqual(
            len({sb["stat_sys_wifi_signal_3.png"], sb["stat_sys_wifi_signal_3_darkmode.png"], sb["stat_sys_wifi_signal_3_tint.png"]}),
            3,
        )
        self.assertEqual(
            len({sb["hollow_battery_meter_normal.png"], sb["hollow_battery_meter_normal_dark.png"], sb["hollow_battery_meter_normal_tint.png"]}),
            3,
        )

        # 2. Export HyperOS 4 (uiVersion=17) full-theme + dynamic-icons MTZ and Magisk zip, verify strict audit.
        h4_apk = self.root / "h4_v17.apk"
        wall_buf = BytesIO()
        Image.new("RGB", (320, 640), (242, 232, 218)).save(wall_buf, "WEBP", quality=80)
        wall_webp = wall_buf.getvalue()
        with ZipFile(self.apk, "r") as src, ZipFile(h4_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                dst.writestr(item, src.read(item.filename))
            dst.writestr("assets/theme/theme.json", b'{"schemaVersion":1,"style":"toast","displayName":"H4","palette":{"accent":"#C86432"}}')
            for wn in ("wallpaper_home_light.webp", "wallpaper_home_dark.webp", "wallpaper_lock.webp", "wallpaper_land.webp"):
                dst.writestr(f"assets/theme/{wn}", wall_webp)
            for k in ("0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "star", "pound"):
                dst.writestr(f"assets/theme/dial_num_{k}.png", _make_png((90, 60, 40, 255), size=120))
                dst.writestr(f"assets/theme/dial_num_dark_{k}.png", _make_png((240, 230, 220, 255), size=120))
            dst.writestr("assets/theme/indicator_active.png", _make_png((200, 100, 50, 255), size=32))
            dst.writestr("assets/theme/indicator_inactive.png", _make_png((160, 150, 140, 180), size=32))
            dst.writestr("assets/dynamic/calendar_bg.png", _make_png((245, 240, 230, 255), size=192))
            for fn in ("clock_dial.png", "clock_hour.png", "clock_minute.png"):
                dst.writestr(f"assets/dynamic/{fn}", _make_png((100, 140, 200, 255), size=192))
            dst.writestr("assets/dynamic/weather_bg.png", _make_png((120, 180, 240, 255), size=192))
            dst.writestr("assets/dynamic/weather_sunny.png", _make_png((250, 200, 60, 255), size=192))

        h4_mtz = self.root / "h4_full.mtz"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(h4_apk), str(h4_mtz),
             "--title", "H4Full", "--author", "Brhiza", "--version", "1.0.0",
             "--ui", "17", "--full-theme", "--dynamic-icons"],
            check=True, capture_output=True, text=True,
        )
        rep = audit_theme(h4_mtz)
        self.assertTrue(rep["ok"], f"h4_full errors: {rep['errors']}")
        self.assertEqual(rep["warnings"], [], f"h4_full warnings: {rep['warnings']}")

        with ZipFile(h4_mtz) as zf:
            desc = ET.fromstring(zf.read("description.xml"))
            self.assertEqual(desc.findtext("uiVersion"), "17")
            self.assertEqual(desc.findtext("miuiAdapterVersion"), "3.3")
            self.assertEqual(desc.findtext("resourceType"), "theme")
            self.assertIn("com.miui.fliphome", zf.namelist())
            with ZipFile(BytesIO(zf.read("com.miui.fliphome"))) as fh:
                self.assertIn("res/drawable-xxhdpi/workspace_seekpoint_highlight_7dp.png", fh.namelist())
                self.assertIn(b"npTc", fh.read("res/drawable-xxhdpi/fliphome_card_bg.9.png"))
            with ZipFile(BytesIO(zf.read("com.android.contacts"))) as cz:
                for sim in ("res/drawable-xxhdpi/sim_1.png", "res/drawable-xxhdpi/sim_2.png"):
                    with Image.open(BytesIO(cz.read(sim))) as sim_im:
                        self.assertEqual(sim_im.size, (48, 48))
                        self.assertIsNone(sim_im.convert("RGBA").getchannel("A").getbbox())
                for sim_new in ("res/drawable-xxhdpi/sim1_new.png", "nightmode/res/drawable-xxhdpi/sim2_new.png"):
                    with Image.open(BytesIO(cz.read(sim_new))) as sim_im:
                        self.assertEqual(sim_im.size, (51, 51))
                        self.assertIsNotNone(sim_im.convert("RGBA").getchannel("A").getbbox())
                self.assertIn("res/drawable-xxhdpi/dial_num_1.png", cz.namelist())
                self.assertIn("res/drawable-xxhdpi/dial_num_1_wht.png", cz.namelist())
            with ZipFile(BytesIO(zf.read("icons"))) as iz:
                for pkg in ("com.android.calendar", "com.xiaomi.calendar", "com.android.deskclock", "com.miui.deskclock", "com.miui.weather2", "com.miui.weather"):
                    man = iz.read(f"fancy_icons/{pkg}/manifest.xml").decode("utf-8")
                    self.assertIn('version="2"', man)
                    self.assertIn('screenWidth="1080"', man)
                    self.assertIn('resDensity="480"', man)

        h4_magisk = self.root / "h4_magisk.zip"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(h4_apk), str(h4_magisk),
             "--title", "HyperMagisk", "--author", "Brhiza", "--version", "1.0.0",
             "--magisk", "--dynamic-icons"],
            check=True, capture_output=True, text=True,
        )
        mrep = audit_theme(h4_magisk, fmt="magisk")
        self.assertTrue(mrep["ok"], f"h4_magisk errors: {mrep['errors']}")

        # 3. Negative audit guards for every new Xiaomi rule.
        def _mutate_mtz(dst_name: str, mut):
            dst = self.root / dst_name
            _rewrite_zip(h4_mtz, dst, mut)
            return audit_theme(dst)

        # 3a. uiVersion=17 with mismatched miuiAdapterVersion=3.1
        bad_adapter = _mutate_mtz(
            "bad_adapter.mtz",
            lambda es: [(i, d.replace(b"<miuiAdapterVersion>3.3</miuiAdapterVersion>", b"<miuiAdapterVersion>3.1</miuiAdapterVersion>") if i.filename == "description.xml" else d) for i, d in es],
        )
        self.assertTrue(any("错配" in e for e in bad_adapter["errors"]), bad_adapter["errors"])

        # 3b. Missing <resourceType>theme</resourceType>
        bad_restype = _mutate_mtz(
            "bad_restype.mtz",
            lambda es: [(i, d.replace(b"<resourceType>theme</resourceType>", b"") if i.filename == "description.xml" else d) for i, d in es],
        )
        self.assertTrue(any("resourceType" in e for e in bad_restype["errors"]), bad_restype["errors"])

        # 3c. Missing com.miui.fliphome
        bad_flip = _mutate_mtz("bad_flip.mtz", lambda es: [(i, d) for i, d in es if i.filename != "com.miui.fliphome"])
        self.assertTrue(any("com.miui.fliphome" in e for e in bad_flip["errors"]), bad_flip["errors"])

        # 3d. Frosted folder bitmap regression in com.miui.home
        def inject_folder_bg(es):
            out = []
            for i, d in es:
                if i.filename == "com.miui.home":
                    nb = BytesIO()
                    with ZipFile(BytesIO(d)) as zin, ZipFile(nb, "w") as zout:
                        for ii in zin.infolist():
                            zout.writestr(ii, zin.read(ii.filename))
                        zout.writestr("res/drawable-xxhdpi/folder_background.png", _make_png((200, 200, 200, 255), 64))
                    d = nb.getvalue()
                out.append((i, d))
            return out

        bad_folder = _mutate_mtz("bad_folder.mtz", inject_folder_bg)
        self.assertTrue(any("folder_background.png" in e for e in bad_folder["errors"]), bad_folder["errors"])

        # 3e. Missing tri-state statusbar PNG in com.android.systemui
        def drop_tristate(es):
            out = []
            for i, d in es:
                if i.filename == "com.android.systemui":
                    nb = BytesIO()
                    with ZipFile(BytesIO(d)) as zin, ZipFile(nb, "w") as zout:
                        for ii in zin.infolist():
                            if ii.filename == "res/drawable-xxhdpi/stat_sys_signal_vonr_vo5g_tint.png":
                                continue
                            zout.writestr(ii, zin.read(ii.filename))
                    d = nb.getvalue()
                out.append((i, d))
            return out

        bad_sb = _mutate_mtz("bad_sb.mtz", drop_tristate)
        self.assertTrue(any("stat_sys_signal_vonr_vo5g_tint.png" in e for e in bad_sb["errors"]), bad_sb["errors"])

        # 3f. Downgraded fancy_icons manifest version="1"
        def downgrade_fancy(es):
            out = []
            for i, d in es:
                if i.filename == "icons":
                    nb = BytesIO()
                    with ZipFile(BytesIO(d)) as zin, ZipFile(nb, "w") as zout:
                        for ii in zin.infolist():
                            pl = zin.read(ii.filename)
                            if ii.filename == "fancy_icons/com.android.calendar/manifest.xml":
                                pl = pl.replace(b'version="2"', b'version="1"')
                            zout.writestr(ii, pl)
                    d = nb.getvalue()
                out.append((i, d))
            return out

        bad_fancy = _mutate_mtz("bad_fancy.mtz", downgrade_fancy)
        self.assertTrue(any('version="2"' in e for e in bad_fancy["errors"]), bad_fancy["errors"])

        # 3g. Magisk post-fs-data.sh missing .skip_seed
        bad_magisk = self.root / "bad_magisk.zip"
        _rewrite_zip(
            h4_magisk,
            bad_magisk,
            lambda es: [(i, d.replace(b".skip_seed", b".other_flag") if i.filename == "post-fs-data.sh" else d) for i, d in es],
        )
        bad_mrep = audit_theme(bad_magisk, fmt="magisk")
        self.assertTrue(any(".skip_seed" in e for e in bad_mrep["errors"]), bad_mrep["errors"])

        # 3h. 80 MiB designer station threshold emits warning only (no hard error)
        errs_80: list[str] = []
        warns_80: list[str] = []
        with ZipFile(h4_mtz) as zf:
            at_mod._audit_mtz(zf, zf.namelist(), "warn80.mtz", errs_80, warns_80, {"bytes": 81 * 1024 * 1024})
        self.assertEqual(errs_80, [])
        self.assertTrue(any("80 MiB" in w for w in warns_80), warns_80)

    def test_round2_all_vendors_latest_os_and_audit_guards(self):
        sys.path.insert(0, str(ROOT / "framework"))
        import theme_statusbar as tsb

        # Statusbar Round 2 counts & new slots
        gen_sb = tsb.render_generic_statusbar_icons({"style": "toast", "palette": {"accent": "#C86432"}})
        self.assertIn("stat_sys_location.png", gen_sb)
        hn_sb = tsb.render_honor_statusbar_icons({"style": "toast", "palette": {"accent": "#C86432"}})
        self.assertEqual(len(hn_sb), 35)
        for i in range(5):
            self.assertIn(f"res/drawable-xxhdpi/stat_sys_wifi7_signal_{i}.png", hn_sb)
        vivo_sb = tsb.render_vivo_statusbar_icons({"style": "toast", "palette": {"accent": "#C86432"}})
        self.assertEqual(len(vivo_sb), 384)
        for req in ("vivo_deputy_wifi_signal_3.png", "vivo_triple_wifi_signal_3.png",
                    "vivo_unavailable_wifi_signal.png", "vivo_vowifi_white.png"):
            self.assertIn(req, vivo_sb)

        r2_apk = self.root / "r2_all_vendors.apk"
        wall_buf = BytesIO()
        Image.new("RGB", (320, 640), (242, 232, 218)).save(wall_buf, "WEBP", quality=80)
        wall_webp = wall_buf.getvalue()
        with ZipFile(self.apk, "r") as src, ZipFile(r2_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                dst.writestr(item, src.read(item.filename))
            dst.writestr("assets/theme/theme.json", b'{"schemaVersion":1,"style":"toast","displayName":"R2All","palette":{"accent":"#C86432"}}')
            for wn in ("wallpaper_home_light.webp", "wallpaper_home_dark.webp", "wallpaper_lock.webp", "wallpaper_land.webp"):
                dst.writestr(f"assets/theme/{wn}", wall_webp)

        # 1. ColorOS 17 full theme + negative audit guards
        c17_path = self.root / "r2_c17.theme"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(r2_apk), str(c17_path),
             "--title", "R2Color", "--author", "Brhiza", "--version", "1.0.0", "--full-theme"],
            check=True, capture_output=True, text=True,
        )
        rep = audit_theme(c17_path)
        self.assertTrue(rep["ok"], rep["errors"])
        self.assertEqual(rep["warnings"], [], rep["warnings"])
        with ZipFile(c17_path) as zf:
            self.assertEqual(ET.fromstring(zf.read("themeInfo.xml")).findtext("EditorVersion"), "17000")
            with ZipFile(BytesIO(zf.read("com.android.contacts"))) as cz:
                self.assertIn(b'<integer name="contact_theme_version">0</integer>', cz.read("assets/colors.xml"))
            with ZipFile(BytesIO(zf.read("com.android.systemui"))) as sz:
                sxml = sz.read("assets/colors.xml")
                self.assertIn(b'name="status_bar_qs_icon_tint_color">true<', sxml)
                self.assertIn(b'name="oplus_stat_horizontal_battery_frame_mode">0<', sxml)
                self.assertNotIn(b"notification_scrim_bg_mask_color", sxml)

        # Negative: ColorOS 17 missing contact_theme_version
        bad_c17_ct = self.root / "bad_c17_ct.theme"
        def strip_ct_ver(es):
            out = []
            for i, d in es:
                if i.filename == "com.android.contacts":
                    nb = BytesIO()
                    with ZipFile(BytesIO(d)) as zin, ZipFile(nb, "w") as zout:
                        for ii in zin.infolist():
                            pl = zin.read(ii.filename)
                            if ii.filename == "assets/colors.xml":
                                pl = pl.replace(b'<integer name="contact_theme_version">0</integer>', b"")
                            zout.writestr(ii, pl)
                    d = nb.getvalue()
                out.append((i, d))
            return out
        _rewrite_zip(c17_path, bad_c17_ct, strip_ct_ver)
        self.assertTrue(any("contact_theme_version" in e for e in audit_theme(bad_c17_ct)["errors"]))

        # Negative: ColorOS 17 injecting forbidden notification_scrim_bg_mask_color
        bad_c17_scrim = self.root / "bad_c17_scrim.theme"
        def add_scrim(es):
            out = []
            for i, d in es:
                if i.filename == "com.android.systemui":
                    nb = BytesIO()
                    with ZipFile(BytesIO(d)) as zin, ZipFile(nb, "w") as zout:
                        for ii in zin.infolist():
                            pl = zin.read(ii.filename)
                            if ii.filename == "assets/colors.xml":
                                pl = pl.replace(b"</resources>", b'<color name="notification_scrim_bg_mask_color">#FF000000</color></resources>')
                            zout.writestr(ii, pl)
                    d = nb.getvalue()
                out.append((i, d))
            return out
        _rewrite_zip(c17_path, bad_c17_scrim, add_scrim)
        self.assertTrue(any("notification_scrim_bg_mask_color" in e for e in audit_theme(bad_c17_scrim)["errors"]))

        # 2. Huawei HWT full theme + negative audit guard
        hwt_path = self.root / "r2_hw.hwt"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(r2_apk), str(hwt_path),
             "--title", "R2Hw", "--author", "Brhiza", "--version", "1.0.0", "--full-theme"],
            check=True, capture_output=True, text=True,
        )
        hwt_rep = audit_theme(hwt_path)
        self.assertTrue(hwt_rep["ok"], hwt_rep["errors"])
        with ZipFile(hwt_path) as zf:
            self.assertIn("com.huawei.mediacontroller", zf.namelist())
            self.assertIn("preview-foldable/cover.jpg", zf.namelist())
            self.assertIn("preview-tablet/cover.jpg", zf.namelist())
        bad_hwt = self.root / "bad_r2_hw.hwt"
        _rewrite_zip(hwt_path, bad_hwt, lambda es: [(i, d) for i, d in es if i.filename != "com.huawei.mediacontroller"])
        self.assertTrue(any("com.huawei.mediacontroller" in e for e in audit_theme(bad_hwt)["errors"]))

        # 3. Honor HNT icon-only vs full-theme extraContentFlag + negative guard
        hnt_icon = self.root / "r2_hn_icon.hnt"
        hnt_full = self.root / "r2_hn_full.hnt"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(r2_apk), str(hnt_icon),
             "--title", "R2HnIcon", "--author", "Brhiza", "--version", "1.0.0"],
            check=True, capture_output=True, text=True,
        )
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(r2_apk), str(hnt_full),
             "--title", "R2HnFull", "--author", "Brhiza", "--version", "1.0.0", "--full-theme"],
            check=True, capture_output=True, text=True,
        )
        self.assertTrue(audit_theme(hnt_icon)["ok"])
        self.assertTrue(audit_theme(hnt_full)["ok"])
        with ZipFile(hnt_icon) as zf:
            self.assertIn(b'"extraContentFlag":"0"', zf.read("description.xml"))
        with ZipFile(hnt_full) as zf:
            self.assertIn(b'"extraContentFlag":"1"', zf.read("description.xml"))
        bad_hnt = self.root / "bad_r2_hn.hnt"
        _rewrite_zip(
            hnt_full,
            bad_hnt,
            lambda es: [(i, d.replace(b'"extraContentFlag":"1"', b'"extraContentFlag":"0"') if i.filename == "description.xml" else d) for i, d in es],
        )
        self.assertTrue(any("extraContentFlag" in e for e in audit_theme(bad_hnt)["errors"]))

        # 4. vivo OriginOS 7 ITZ icon-only + full-theme + negative guards
        itz_icon = self.root / "r2_vivo_icon.itz"
        itz_full = self.root / "r2_vivo_full.itz"
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(r2_apk), str(itz_icon),
             "--title", "R2VivoIcon", "--author", "Brhiza", "--version", "1.0.0"],
            check=True, capture_output=True, text=True,
        )
        subprocess.run(
            [sys.executable, str(EXPORT_SCRIPT), str(r2_apk), str(itz_full),
             "--title", "R2VivoFull", "--author", "Brhiza", "--version", "1.0.0", "--full-theme"],
            check=True, capture_output=True, text=True,
        )
        self.assertTrue(audit_theme(itz_icon)["ok"])
        self.assertTrue(audit_theme(itz_full)["ok"])
        with ZipFile(itz_icon) as zf:
            for cf, exp_sz in (
                ("launcher/clone_flag_normal.png", (256, 256)),
                ("launcher/clone_flag_normal_1_2_b_s0_1x2.png", (320, 752)),
                ("launcher/clone_flag_normal_2_1_b_s0_2x1.png", (752, 320)),
                ("launcher/clone_flag_normal_2_2_b_s0_2x2.png", (752, 752)),
            ):
                raw = zf.read(cf)
                self.assertNotIn(b"npTc", raw)
                with Image.open(BytesIO(raw)) as cim:
                    self.assertEqual(cim.size, exp_sz)
        bad_itz_cf = self.root / "bad_r2_vivo_cf.itz"
        _rewrite_zip(itz_full, bad_itz_cf, lambda es: [(i, d) for i, d in es if i.filename != "launcher/clone_flag_normal.png"])
        self.assertTrue(any("clone_flag_normal.png" in e for e in audit_theme(bad_itz_cf)["errors"]))
        bad_itz_order = self.root / "bad_r2_vivo_order.itz"
        _rewrite_zip(
            itz_full,
            bad_itz_order,
            lambda es: [x for x in es if x[0].filename == "lockscreen"] + [x for x in es if x[0].filename != "lockscreen"],
        )
        self.assertTrue(any("BBKTheme" in e and "icons/" in e for e in audit_theme(bad_itz_order)["errors"]))

    def test_shared_activity_class_never_leaks_across_packages(self):
        apk = self.root / "shared_splash.apk"
        appfilter = """<?xml version="1.0" encoding="utf-8"?>
<resources>
  <item component="ComponentInfo{com.dragon.read/com.dragon.read.pages.splash.SplashActivity}" drawable="icon4d69d827" />
  <item component="ComponentInfo{com.phoenix.read/com.dragon.read.pages.splash.SplashActivity}" drawable="cn_hongguo" />
  <item component="ComponentInfo{com.kylin.read/com.dragon.read.pages.splash.SplashActivity}" drawable="toast_red_comic" />
  <item component="ComponentInfo{com.demo.multi/com.dragon.read.pages.splash.SplashActivity}" drawable="ico_multi_a" />
  <item component="ComponentInfo{com.demo.multi/com.demo.multi.AltActivity}" drawable="ico_multi_b" />
</resources>
"""
        drawables = {
            "icon4d69d827": _make_png((226, 39, 21, 255)),
            "cn_hongguo": _make_png((250, 91, 26, 255)),
            "toast_red_comic": _make_png((33, 236, 178, 255)),
            "ico_multi_a": _make_png((40, 120, 220, 255)),
            "ico_multi_b": _make_png((120, 40, 220, 255)),
        }
        with ZipFile(apk, "w", compression=ZIP_DEFLATED) as zf:
            zf.writestr("assets/appfilter.xml", appfilter.encode("utf-8"))
            for key, raw in drawables.items():
                zf.writestr(f"res/drawable-nodpi-v4/{key}.png", raw)

        for suffix, nested_icons, prefix in (
            ("itz", None, "icons/"),
            ("mtz", "icons", "res/drawable-xxhdpi/"),
            ("hwt", "icons", ""),
            ("hnt", "icons", ""),
        ):
            out = self.root / f"shared_splash.{suffix}"
            subprocess.run(
                [sys.executable, str(EXPORT_SCRIPT), str(apk), str(out),
                 "--title", "SharedSplash", "--author", "Brhiza", "--version", "1.0.0"],
                check=True, capture_output=True, text=True,
            )
            with ZipFile(out) as zf:
                if nested_icons is None:
                    names = set(zf.namelist())
                else:
                    with ZipFile(BytesIO(zf.read(nested_icons))) as izf:
                        names = set(izf.namelist())
                self.assertIn(f"{prefix}com.dragon.read.png", names)
                self.assertIn(f"{prefix}com.phoenix.read.png", names)
                self.assertIn(f"{prefix}com.kylin.read.png", names)
                self.assertIn(f"{prefix}com.demo.multi.png", names)
                self.assertIn(f"{prefix}com.demo.multi.AltActivity.png", names)
                self.assertNotIn(f"{prefix}com.dragon.read.pages.splash.SplashActivity.png", names)

    def test_real_appfilter_zero_activity_hijack_python_and_java(self):
        framework_dir = str(ROOT / "framework")
        if framework_dir not in sys.path:
            sys.path.insert(0, framework_dir)
        from export_themes import (
            _is_shared_sdk_activity_name,
            parse_mapping,
            resolve_entries,
        )
        from collections import defaultdict

        xml_path = ROOT / "assets/appfilter.xml"
        aliases_path = ROOT / "assets/aliases.tsv"
        aliases = {}
        for line in aliases_path.read_text(encoding="utf-8").splitlines():
            parts = line.split("\t")
            if len(parts) >= 2:
                aliases[parts[0]] = parts[1]
        pkg_keys, pkg_items = parse_mapping(xml_path.read_bytes(), aliases)
        all_pkgs = set(pkg_keys.keys())
        all_pkgs_lower = {p.lower(): p for p in all_pkgs}
        cls_to_pkgs = defaultdict(set)
        for p, items in pkg_items.items():
            for cls, key in items:
                cls_to_pkgs[cls.lower()].add((p, key))

        def find_ns_owner(cls: str):
            parts = cls.split(".")
            for i in range(len(parts) - 1, 1, -1):
                cand = ".".join(parts[:i]).lower()
                if cand in all_pkgs_lower:
                    return all_pkgs_lower[cand]
            return None

        def assert_zero_hijack(label: str, mapping: dict[str, str]):
            violations = []
            for k, v in mapping.items():
                if k in all_pkgs or k.lower() in all_pkgs_lower:
                    continue
                low = k.lower()
                if k.count(".") < 2 or _is_shared_sdk_activity_name(k):
                    violations.append(f"{label} unsafe cls: {k} -> {v}")
                    continue
                owners = cls_to_pkgs.get(low, set())
                owner_keys = {ok for _, ok in owners}
                if len(owner_keys) > 1:
                    violations.append(f"{label} multi-drawable cls collision: {k} -> {v} vs {sorted(owners)}")
                    continue
                ns = find_ns_owner(k)
                declarers = {op for op, _ in owners}
                if ns and ns not in declarers:
                    ns_keys = pkg_keys[ns]
                    if v not in ns_keys:
                        violations.append(f"{label} cross-ns hijack: {k} -> {v} (decl={sorted(declarers)}, ns={ns}:{sorted(ns_keys)})")
            self.assertEqual(violations, [], "\n".join(violations[:20]))

        py_full, _ = resolve_entries(pkg_keys, pkg_items, True, None)
        py_dev, _ = resolve_entries(pkg_keys, pkg_items, True, set(all_pkgs_lower.keys()))
        py_pkg_full, _ = resolve_entries(pkg_keys, pkg_items, False, None)
        py_pkg_dev, _ = resolve_entries(pkg_keys, pkg_items, False, set(all_pkgs_lower.keys()))
        assert_zero_hijack("py_full", py_full)
        assert_zero_hijack("py_dev", py_dev)

        py_pkg_hits = [p for p in sorted(all_pkgs) if _is_shared_sdk_activity_name(p)]
        self.assertEqual(py_pkg_hits, [], f"Python SDK prefix matched real packages: {py_pkg_hits[:20]}")

        # Also validate Java PackMapping.themeEntries and isSharedSdkActivityName against real assets/appfilter.xml.
        java_dir = self.root / "real_audit_java"
        java_dir.mkdir(exist_ok=True)
        driver = java_dir / "RealAppFilterAudit.java"
        driver.write_text(
            """
import iconkit.PackMapping;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class RealAppFilterAudit {
    public static void main(String[] args) throws Exception {
        Map<String, String> aliases = new HashMap<>();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(args[1]), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                String[] parts = line.split("\\t");
                if (parts.length >= 2) aliases.put(parts[0], parts[1]);
            }
        }
        PackMapping.RawAppFilter raw;
        try (InputStream in = new FileInputStream(args[0])) {
            raw = PackMapping.parse(in);
        }
        Set<String> allPkgs = new TreeSet<>(raw.packagesMap().keySet());
        for (String comp : raw.itemsMap().keySet()) {
            if (comp.startsWith("ComponentInfo{") && comp.indexOf('/') > 14) {
                allPkgs.add(comp.substring(14, comp.indexOf('/')));
            }
        }
        List<String> javaPkgHits = new ArrayList<>();
        for (String pkg : allPkgs) {
            if (PackMapping.isSharedSdkActivityName(pkg)) javaPkgHits.add(pkg);
        }
        if (!javaPkgHits.isEmpty()) {
            throw new AssertionError("Java SDK prefix matched real packages: " + javaPkgHits);
        }
        PackMapping fullRules = new PackMapping(raw, aliases, Map.of(), Set.of(), new PackMapping.Labels());
        writeMap(args[2], fullRules.themeEntries(null, true, new TreeSet<>()));
        writeMap(args[4], fullRules.themeEntries(null, false, new TreeSet<>()));

        Set<String> allVisible = new LinkedHashSet<>();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(args[0]), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                int idx = line.indexOf("ComponentInfo{");
                if (idx >= 0) {
                    int end = line.indexOf('}', idx);
                    if (end > idx) allVisible.add(line.substring(idx, end + 1));
                }
            }
        }
        PackMapping devRules = new PackMapping(raw, aliases, Map.of(), allVisible, new PackMapping.Labels());
        writeMap(args[3], devRules.themeEntries(allVisible, allPkgs, true, new TreeSet<>()));
        writeMap(args[5], devRules.themeEntries(allVisible, allPkgs, false, new TreeSet<>()));
    }

    private static void writeMap(String path, Map<String, String> map) throws IOException {
        try (BufferedWriter bw = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(path), StandardCharsets.UTF_8))) {
            for (Map.Entry<String, String> e : map.entrySet()) {
                bw.write(e.getKey() + "\\t" + e.getValue() + "\\n");
            }
        }
    }
}
""",
            encoding="utf-8",
        )
        subprocess.run(
            ["javac", "--release", "11", "-encoding", "UTF-8", "-d", str(java_dir),
             str(ROOT / "framework/src/iconkit/PackMapping.java"),
             str(ROOT / "framework/src/iconkit/BinaryXmlWriter.java"),
             str(driver)],
            check=True, capture_output=True, text=True,
        )
        java_full_out = java_dir / "full.tsv"
        java_dev_out = java_dir / "dev.tsv"
        java_pkg_full_out = java_dir / "pkg_full.tsv"
        java_pkg_dev_out = java_dir / "pkg_dev.tsv"
        subprocess.run(
            ["java", "-ea", "-cp", str(java_dir), "RealAppFilterAudit",
             str(xml_path), str(aliases_path),
             str(java_full_out), str(java_dev_out),
             str(java_pkg_full_out), str(java_pkg_dev_out)],
            check=True, capture_output=True, text=True,
        )
        for label, out_path, py_expected in (
            ("java_full", java_full_out, py_full),
            ("java_dev", java_dev_out, py_dev),
            ("java_pkg_full", java_pkg_full_out, py_pkg_full),
            ("java_pkg_dev", java_pkg_dev_out, py_pkg_dev),
        ):
            parsed = {}
            for line in out_path.read_text(encoding="utf-8").splitlines():
                k, v = line.split("\t", 1)
                parsed[k] = v
            if "pkg" not in label:
                assert_zero_hijack(label, parsed)
            if label in ("java_dev", "java_pkg_dev"):
                # Java PackMapping collapses a <package>+<item> conflict to the exact item when the
                # device exposes only that single visible launcher entry (e.g. com.heytap.vip).
                only_py = sorted(set(py_expected.keys()) - set(parsed.keys()))
                only_java = sorted(set(parsed.keys()) - set(py_expected.keys()))
                if label == "java_dev":
                    self.assertEqual(only_java, [], f"java_dev unexpected extra keys vs Python: {only_java[:10]}")
                    self.assertEqual(
                        only_py,
                        ["com.platform.usercenter.vip.UCVIPMainActivity"],
                        f"java_dev unexpected missing keys vs Python: {only_py[:10]}",
                    )
                else:
                    self.assertEqual(only_py, [], f"java_pkg_dev unexpected missing keys vs Python: {only_py[:10]}")
                    self.assertEqual(
                        only_java,
                        ["com.heytap.vip"],
                        f"java_pkg_dev unexpected extra keys vs Python: {only_java[:10]}",
                    )
                self.assertEqual(parsed.get("com.heytap.vip"), "iconbaba5f1d")
                diff_vals = [
                    (k, parsed[k], py_expected[k])
                    for k in sorted(set(parsed.keys()) & set(py_expected.keys()))
                    if parsed[k] != py_expected[k]
                ]
                self.assertEqual(diff_vals, [], f"{label} value mismatch vs Python: {diff_vals[:10]}")
                continue
            self.assertEqual(
                set(parsed.keys()),
                set(py_expected.keys()),
                f"{label} key mismatch vs Python: +java={sorted(set(parsed) - set(py_expected))[:10]} +py={sorted(set(py_expected) - set(parsed))[:10]}",
            )
            diff_vals = [(k, parsed[k], py_expected[k]) for k in sorted(parsed) if parsed[k] != py_expected[k]]
            self.assertEqual(diff_vals, [], f"{label} value mismatch vs Python: {diff_vals[:10]}")

    def test_previously_dropped_packages_and_vendor_specials_exported(self):
        apk = self.root / "pkg_preserve_and_vendors.apk"
        appfilter = """<?xml version="1.0" encoding="utf-8"?>
<resources>
  <item component="ComponentInfo{io.legado.app.release/io.legado.app.ui.welcome.WelcomeActivity}" drawable="ico_legado" />
  <item component="ComponentInfo{com.alice.toast.sugar/com.alice.toast.MainActivity}" drawable="ico_sugar" />
  <item component="ComponentInfo{com.follow.clash.dev/com.follow.clash.MainActivity}" drawable="ico_clash" />
  <item component="ComponentInfo{com.sinyee.babybus.world/com.sinyee.babybus.SplashAct}" drawable="ico_babybus" />
  <item component="ComponentInfo{io.dcloud.H514D19D6/io.dcloud.PandoraEntry}" drawable="ico_dcloud" />
  <item component="ComponentInfo{org.chromium.webapk.a05fa3d75fbd3c674_v2/org.chromium.webapk.shell_apk.MainActivity}" drawable="ico_webapk" />
  <item component="ComponentInfo{com.chaozh.iReader.dj/com.chaozh.iReader.ui.activity.WelcomeActivity}" drawable="ico_ireader" />
  <item component="ComponentInfo{com.miui.securitycenter/com.miui.securitycenter.MainActivity}" drawable="ico_sec" />
  <item component="ComponentInfo{com.miui.securityadd/com.miui.gamebooster.GameBoosterLauncherAlias}" drawable="ico_game" />
  <item component="ComponentInfo{com.mipay.wallet/com.xiaomi.jr.app.MiFinanceActivity}" drawable="ico_wallet" />
  <item component="ComponentInfo{com.xiaomi.loan/com.xiaomi.jr.app.MiFinanceActivity}" drawable="ico_loan" />
  <item component="ComponentInfo{com.huawei.HwMultiScreenShot/com.android.systemui.flashlight.FlashlightActivity}" drawable="ico_flash" />
  <item component="ComponentInfo{com.vivo.gallery/com.android.gallery3d.vivo.GalleryTabActivity}" drawable="ico_gallery" />
  <item component="ComponentInfo{com.android.stk/com.android.stk.StkMain}" drawable="icon6c952945" />
  <item component="ComponentInfo{com.android.stk/com.android.stk.OplusStkLauncherActivity1}" drawable="ico_stk1" />
  <item component="ComponentInfo{uni.app.UNI5ABB5F5/io.dcloud.uniapp.UniAppActivity}" drawable="ico_uniapp" />
  <item component="ComponentInfo{com.heytap.vip/com.platform.usercenter.vip.UCVIPMainActivity}" drawable="iconbaba5f1d" />
  <package name="com.heytap.vip" drawable="icon0e5540ee" />
  <item component="ComponentInfo{com.android.contacts/com.android.contacts.activities.PeopleActivity}" drawable="icon051c2cc1" />
  <item component="ComponentInfo{com.android.contacts/com.android.contacts.activities.DialtactsActivity}" drawable="ico_dialer" />
  <item component="ComponentInfo{com.solo.vendorcheck/com.solo.vendorcheck.MainActivity}" drawable="ico_solo" />
</resources>
"""
        drawables = {
            "ico_legado": _make_png((200, 60, 60, 255)),
            "ico_sugar": _make_png((220, 140, 80, 255)),
            "ico_clash": _make_png((80, 140, 220, 255)),
            "ico_babybus": _make_png((240, 200, 60, 255)),
            "ico_dcloud": _make_png((60, 190, 140, 255)),
            "ico_webapk": _make_png((100, 100, 220, 255)),
            "ico_ireader": _make_png((180, 80, 180, 255)),
            "ico_sec": _make_png((40, 170, 220, 255)),
            "ico_game": _make_png((220, 80, 120, 255)),
            "ico_wallet": _make_png((230, 150, 40, 255)),
            "ico_loan": _make_png((240, 90, 60, 255)),
            "ico_flash": _make_png((250, 220, 50, 255)),
            "ico_gallery": _make_png((60, 140, 240, 255)),
            "icon6c952945": _make_png((90, 180, 120, 255)),
            "ico_stk1": _make_png((110, 160, 210, 255)),
            "ico_uniapp": _make_png((140, 90, 200, 255)),
            "iconbaba5f1d": _make_png((30, 180, 90, 255)),
            "icon0e5540ee": _make_png((220, 40, 40, 255)),
            "icon051c2cc1": _make_png((70, 130, 200, 255)),
            "ico_dialer": _make_png((70, 200, 110, 255)),
            "ico_solo": _make_png((130, 130, 130, 255)),
        }
        with ZipFile(apk, "w", compression=ZIP_DEFLATED) as zf:
            zf.writestr("assets/appfilter.xml", appfilter.encode("utf-8"))
            for key, raw in drawables.items():
                zf.writestr(f"res/drawable-nodpi-v4/{key}.png", raw)

        expected_pkgs = (
            "io.legado.app.release",
            "com.alice.toast.sugar",
            "com.follow.clash.dev",
            "com.sinyee.babybus.world",
            "io.dcloud.H514D19D6",
            "org.chromium.webapk.a05fa3d75fbd3c674_v2",
            "com.chaozh.iReader.dj",
            "com.miui.securitycenter",
            "com.miui.securityadd",
            "com.mipay.wallet",
            "com.xiaomi.loan",
            "com.huawei.HwMultiScreenShot",
            "com.vivo.gallery",
            "uni.app.UNI5ABB5F5",
            "com.android.contacts",
            "com.solo.vendorcheck",
        )
        for suffix, nested_icons, prefix in (
            ("mtz", "icons", "res/drawable-xxhdpi/"),
            ("itz", None, "icons/"),
            ("hwt", "icons", ""),
            ("hnt", "icons", ""),
            ("theme", "icons", "res/drawable-xxhdpi/"),
        ):
            out = self.root / f"preserve.{suffix}"
            subprocess.run(
                [sys.executable, str(EXPORT_SCRIPT), str(apk), str(out),
                 "--title", "PreserveTest", "--author", "Brhiza", "--version", "1.0.0"],
                check=True, capture_output=True, text=True,
            )
            with ZipFile(out) as zf:
                if nested_icons is None:
                    raw_names = set(zf.namelist())
                    present = {n[len(prefix):-4] for n in raw_names if n.startswith(prefix) and n.endswith(".png")}
                else:
                    with ZipFile(BytesIO(zf.read(nested_icons))) as izf:
                        if suffix == "theme":
                            idx = ET.fromstring(izf.read("allApps.xml"))
                            present = {el.attrib["package"] for el in idx}
                        else:
                            raw_names = set(izf.namelist())
                            present = {n[len(prefix):-4] for n in raw_names if n.startswith(prefix) and n.endswith(".png")}
            for pkg in expected_pkgs:
                self.assertIn(pkg, present, f"{suffix} missing package {pkg}")
            self.assertNotIn("com.solo.vendorcheck.MainActivity", present, f"{suffix} emitted redundant single-icon activity")
            self.assertNotIn("io.legado.app.ui.welcome.WelcomeActivity", present, f"{suffix} leaked shared legado activity")
            self.assertNotIn("com.alice.toast.MainActivity", present, f"{suffix} leaked shared toast activity")
            self.assertNotIn("com.xiaomi.jr.app.MiFinanceActivity", present, f"{suffix} leaked cross-package MiFinanceActivity")
            self.assertNotIn("io.dcloud.uniapp.UniAppActivity", present, f"{suffix} leaked shared UniAppActivity")
            if suffix == "theme":
                self.assertIn("com.heytap.vip", present)
                self.assertIn("com.android.stk", present)
                self.assertNotIn("com.android.contacts.activities.PeopleActivity", present)
                self.assertNotIn("com.android.contacts.activities.DialtactsActivity", present)
            else:
                self.assertIn("com.android.contacts.activities.PeopleActivity", present, f"{suffix} dropped multi-icon contacts activity")
                self.assertIn("com.android.contacts.activities.DialtactsActivity", present, f"{suffix} dropped multi-icon dialer activity")
            if suffix == "mtz":
                self.assertIn("com.miui.securityscan.MainActivity", present)
                self.assertIn("com.miui.gamebooster.GameBoosterLauncherAlias", present)
            if suffix == "hwt":
                self.assertIn("com.android.systemui.flashlight.FlashlightActivity", present)
            if suffix == "itz":
                self.assertIn("com.android.gallery3d.vivo.GalleryTabActivity", present)

    def test_cli_theme_export_writes_static_mask_layers_and_passes_audit(self):
        from PIL import ImageDraw
        # Build a synthetic APK carrying assets/mask/{back,cut,upon}.png
        mask_apk = self.root / "masked_source.apk"
        back_im = Image.new("RGBA", (288, 288), (0, 0, 0, 0))
        bd = ImageDraw.Draw(back_im)
        bd.rounded_rectangle([14, 14, 274, 274], radius=56, fill=(242, 236, 224, 255))
        back_buf = BytesIO()
        back_im.save(back_buf, "PNG")
        back_bytes = back_buf.getvalue()

        cut_im = Image.new("RGBA", (288, 288), (0, 0, 0, 0))
        cd = ImageDraw.Draw(cut_im)
        cd.rounded_rectangle([42, 42, 246, 246], radius=44, fill=(0, 0, 0, 255))
        cut_buf = BytesIO()
        cut_im.save(cut_buf, "PNG")
        cut_bytes = cut_buf.getvalue()

        upon_im = Image.new("RGBA", (288, 288), (0, 0, 0, 0))
        ud = ImageDraw.Draw(upon_im)
        ud.rounded_rectangle([42, 42, 246, 246], radius=44, outline=(255, 255, 255, 160), width=4)
        upon_buf = BytesIO()
        upon_im.save(upon_buf, "PNG")
        upon_bytes = upon_buf.getvalue()

        with ZipFile(self.apk, "r") as src, ZipFile(mask_apk, "w", compression=ZIP_DEFLATED) as dst:
            for item in src.infolist():
                dst.writestr(item, src.read(item.filename))
            dst.writestr("assets/mask/back.png", back_bytes)
            dst.writestr("assets/mask/cut.png", cut_bytes)
            dst.writestr("assets/mask/upon.png", upon_bytes)

        for fmt_name in ("mtz", "theme", "hwt", "hnt", "itz"):
            out = self.root / f"masked_cli.{fmt_name}"
            subprocess.run(
                [sys.executable, str(EXPORT_SCRIPT), str(mask_apk), str(out),
                 "--title", "MaskedCli", "--author", "Brhiza", "--version", "1.0.0"],
                check=True, capture_output=True, text=True,
            )
            rep = audit_theme(out)
            self.assertTrue(rep["ok"], f"{fmt_name} masked CLI errors: {rep['errors']}")
            with ZipFile(out) as zf:
                if fmt_name == "itz":
                    names = set(zf.namelist())
                    for key in ("launcher/icon_mask.png", "launcher/icon_bg_default.png",
                                "launcher/icon_bg_one.png", "launcher/icon_pattern.png", "launcher/icon_cover.png"):
                        self.assertIn(key, names)
                    with Image.open(BytesIO(zf.read("launcher/icon_mask.png"))) as mim:
                        self.assertEqual(mim.size, (168, 168))
                        bb = mim.getchannel("A").getbbox()
                        self.assertIsNotNone(bb)
                        self.assertGreaterEqual((bb[2] - bb[0]) / 168.0, 0.80)
                else:
                    with ZipFile(BytesIO(zf.read("icons"))) as inner:
                        inames = set(inner.namelist())
                        if fmt_name == "mtz":
                            for key in ("res/drawable-xxhdpi/icon_mask.png", "res/drawable-xxhdpi/icon_pattern.png",
                                        "res/drawable-xxhdpi/icon_background.png", "res/drawable-xxhdpi/icon_border.png"):
                                self.assertIn(key, inames)
                        elif fmt_name == "theme":
                            for key in ("res/drawable-xxhdpi/icon_mask.png", "res/drawable-xxhdpi/icon_bg.png",
                                        "res/drawable-xxhdpi/icon_border.png"):
                                self.assertIn(key, inames)
                            xml_text = inner.read("allApps.xml").decode("utf-8")
                            self.assertNotIn("icon_mask", xml_text)
                            self.assertNotIn("icon_bg", xml_text)
                            self.assertNotIn("icon_border", xml_text)
                        else:
                            for key in ("icon_mask.png", "icon_background.png", "icon_border.png"):
                                self.assertIn(key, inames)
                            if fmt_name == "hnt":
                                self.assertFalse(any(n.startswith("icon_masks/") for n in inames))


if __name__ == "__main__":
    unittest.main()
