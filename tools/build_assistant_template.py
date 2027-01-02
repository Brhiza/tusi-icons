#!/usr/bin/env python3
"""Build the generic self-pack TPL1 template bundled into online app (`online/assets/custom_tusi.dat`).

Generates online/assets/custom_tusi.dat containing compiled skeleton
resources (resources.arsc, AndroidManifest.xml) with 12,288 local
icon slots and 3 mask layer slots so the app can synthesize and v2-sign
code-free resource-only custom icon pack APKs directly on device without installing
any full icon pack APK.
"""
from __future__ import annotations

import argparse
from pathlib import Path
import re
import subprocess
import sys
import tempfile
from xml.etree import ElementTree as ET
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "framework"))

from common import link_or_copy, sdk_tools  # noqa: E402
from templates import TINY, write_bundle  # noqa: E402

NS = "{http://schemas.android.com/apk/res/android}"
LOCAL_SLOT_COUNT = 12288
PACKAGE_NAME = "com.alice.tusi.custom"
PKG_RE = re.compile(r"^[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+$")
APP_LABEL = "吐司自选"
DEFAULT_OUT = ROOT / "online" / "assets" / "custom_tusi.dat"

MIN_XML = b'<?xml version="1.0" encoding="utf-8"?>\n<resources/>\n'


def _validate_package_name(package_name: str) -> str:
    if not isinstance(package_name, str) or not PKG_RE.fullmatch(package_name):
        raise ValueError(f"无效的包名：{package_name}")
    return package_name


def build_manifest_xml(package_name: str = PACKAGE_NAME) -> str:
    _validate_package_name(package_name)
    return (
        '<manifest xmlns:android="http://schemas.android.com/apk/res/android" '
        f'package="{package_name}" android:versionCode="1" android:versionName="1.0.0">\n'
        '    <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="34"/>\n'
        f'    <application android:label="{APP_LABEL}" android:allowBackup="false" '
        'android:hasCode="false" '
        'android:usesCleartextTraffic="false" android:resizeableActivity="true" '
        'android:icon="@mipmap/ic_launcher" '
        'android:theme="@android:style/Theme.Material.Light.Dialog.Alert">\n'
        '        <activity android:name="android.app.Activity" android:exported="true">\n'
        '            <intent-filter>\n'
        '                <action android:name="org.adw.ActivityStarter.THEMES"/>\n'
        '                <action android:name="org.adw.launcher.THEMES"/>\n'
        '                <action android:name="com.gau.go.launcherex.theme"/>\n'
        '                <action android:name="com.novalauncher.THEME"/>\n'
        '                <action android:name="com.anddoes.launcher.THEME"/>\n'
        '                <action android:name="com.teslacoilsw.launcher.THEME"/>\n'
        '                <category android:name="android.intent.category.DEFAULT"/>\n'
        '            </intent-filter>\n'
        '            <intent-filter>\n'
        '                <action android:name="android.intent.action.MAIN"/>\n'
        '                <category android:name="com.anddoes.launcher.THEME"/>\n'
        '                <category android:name="com.novalauncher.THEME"/>\n'
        '                <category android:name="com.teslacoilsw.launcher.THEME"/>\n'
        '                <category android:name="com.teslacoilsw.launcher.category.THEME"/>\n'
        '            </intent-filter>\n'
        '        </activity>\n'
        '    </application>\n'
        '</manifest>\n'
    )


def build_template(out_path: Path, package_name: str = PACKAGE_NAME) -> None:
    _, bt, jar = sdk_tools()
    with tempfile.TemporaryDirectory(dir=ROOT, prefix=".assistant-tpl.") as tmp:
        work = Path(tmp)
        manifest_path = work / "AndroidManifest.xml"
        manifest_path.write_text(build_manifest_xml(package_name), encoding="utf-8")

        # Validate XML syntax before invoking aapt2.
        ET.parse(manifest_path)

        tiny = work / "tiny.png"
        tiny.write_bytes(TINY)

        res_dir = work / "res"
        drawables = res_dir / "drawable-nodpi"
        mipmap = res_dir / "mipmap-xxhdpi"
        xml_dir = res_dir / "xml"
        drawables.mkdir(parents=True)
        mipmap.mkdir(parents=True)
        xml_dir.mkdir(parents=True)

        link_or_copy(tiny, mipmap / "ic_launcher.png")
        (xml_dir / "appfilter.xml").write_bytes(MIN_XML)
        (xml_dir / "drawable.xml").write_bytes(MIN_XML)

        expected = []
        for i in range(LOCAL_SLOT_COUNT):
            name = f"toast_local_{i}.png"
            link_or_copy(tiny, drawables / name)
            expected.append(name)
        for mask_name in ("toast_mask_back.png", "toast_mask_cut.png", "toast_mask_upon.png"):
            link_or_copy(tiny, drawables / mask_name)
            expected.append(mask_name)

        res_zip = work / "res.zip"
        subprocess.run(
            [bt / "aapt2", "compile", "--dir", res_dir, "--no-crunch", "-o", res_zip],
            check=True,
        )
        skeleton = work / "skeleton.apk"
        subprocess.run(
            [bt / "aapt2", "link", "-I", jar, "--manifest", manifest_path, "-o", skeleton, res_zip],
            check=True,
        )

        prefix = "res/drawable-nodpi-v4/"
        with ZipFile(skeleton) as src:
            names = set(src.namelist())
            missing = [n for n in expected if prefix + n not in names]
            if missing:
                raise ValueError(f"Template missing compiled drawables: {missing[:5]}")
            placeholder = src.read(prefix + "toast_local_0.png")
            for i in range(1, LOCAL_SLOT_COUNT):
                if src.read(f"{prefix}toast_local_{i}.png") != placeholder:
                    raise ValueError(f"Placeholder mismatch at slot {i}")
            entries = [
                ("resources.arsc", src.read("resources.arsc")),
                ("AndroidManifest.xml", src.read("AndroidManifest.xml")),
            ]

        out_path.parent.mkdir(parents=True, exist_ok=True)
        write_bundle(out_path, entries, LOCAL_SLOT_COUNT, placeholder)
        print(f"WROTE {out_path} ({out_path.stat().st_size} bytes, slots={LOCAL_SLOT_COUNT})")


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", type=Path, default=DEFAULT_OUT)
    ap.add_argument("--package", default=PACKAGE_NAME)
    args = ap.parse_args()
    _validate_package_name(args.package)
    build_template(args.out, args.package)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
