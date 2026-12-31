#!/usr/bin/env python3
"""Sync canonical shared code and assets from tusi-icons (main) into sibling apps.

Canonical source: /Users/alice/Documents/github/tusi/tusi-icons
Targets:
  - tusi-app: ../toast-worktrees/tusi-app
  - theme-assistant: ../toast-theme-assistant (iconkit only)

Usage:
  python3 tools/sync_shared.py --check
  python3 tools/sync_shared.py --apply
  python3 tools/sync_shared.py --check --target tusi-app
"""
from __future__ import annotations

import argparse
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TUSI_ROOT = ROOT.parent

TUSI_APP_DIR = TUSI_ROOT / "toast-worktrees" / "tusi-app"
THEME_ASSISTANT_DIR = TUSI_ROOT / "toast-theme-assistant"

ICONKIT_SRC = ROOT / "framework" / "src" / "iconkit"
ICONKIT_TARGETS = {
    "tusi-app": TUSI_APP_DIR / "iconkit" / "src" / "main" / "java" / "iconkit",
    "theme-assistant": THEME_ASSISTANT_DIR / "iconkit" / "src" / "main" / "java" / "iconkit",
}
ICONKIT_EXCLUDES = {
    "theme-assistant": frozenset({"ApkV2Signer.java"}),
}

ENGINE_STEMS = (
    "AppearanceRecipe",
    "BackdropImageStore",
    "BackdropRenderer",
    "BrandColorTable",
    "DesignerStylizeEngine",
    "DynamicIconStyle",
    "GlassIconTuning",
    "IconBackdrop",
    "IconForegroundPipeline",
    "IconTone",
    "LiquidGlassQuickModel",
    "RegionBadge",
    "StylizedPlateRenderer",
    "UnadaptedIconMask",
)

STUDIO_FILES = (
    "AppearancePresets.kt",
    "DiyStudioComponents.kt",
    "DiyLayerTabs.kt",
    "DiyStudioContent.kt",
)

ASSET_FILES = (
    "brand-colors.tsv",
    "glass-icon-tuning.tsv",
)

ASSET_DIRS = (
    "backdrops",
    "overlays",
    "masks",
)

APP_KOTLIN_DST = TUSI_APP_DIR / "app" / "src" / "main" / "kotlin" / "com" / "alice" / "toast"
APP_JAVA_DST = TUSI_APP_DIR / "app" / "src" / "main" / "java" / "com" / "alice" / "toast"
APP_ASSETS_DST = TUSI_APP_DIR / "app" / "src" / "main" / "assets"


def _list_java_dir(directory: Path, exclude: frozenset[str] = frozenset()) -> dict[str, Path]:
    if not directory.is_dir():
        return {}
    return {
        p.name: p
        for p in sorted(directory.iterdir())
        if p.is_file() and p.suffix == ".java" and p.name not in exclude
    }


def _list_rel_files(directory: Path) -> dict[str, Path]:
    if not directory.is_dir():
        return {}
    return {
        p.relative_to(directory).as_posix(): p
        for p in sorted(directory.rglob("*"))
        if p.is_file()
    }


def _check_pair_map(
    src_map: dict[str, Path],
    dst_dir: Path,
    dst_map: dict[str, Path] | None = None,
    check_stale: bool = True,
) -> tuple[list[str], list[str], list[str]]:
    actual = _list_rel_files(dst_dir) if dst_map is None else dst_map
    missing = [k for k in src_map if k not in actual]
    stale = [k for k in actual if k not in src_map] if check_stale else []
    changed = [
        k for k, sp in src_map.items()
        if k in actual and sp.read_bytes() != actual[k].read_bytes()
    ]
    return missing, stale, changed


def collect_plan(target: str) -> list[dict]:
    """Return list of sync bucket descriptions for the requested target(s)."""
    buckets: list[dict] = []

    if target in ("all", "theme-assistant"):
        ta_dst = ICONKIT_TARGETS["theme-assistant"]
        if THEME_ASSISTANT_DIR.is_dir():
            excl = ICONKIT_EXCLUDES.get("theme-assistant", frozenset())
            src_map = _list_java_dir(ICONKIT_SRC, excl)
            dst_map = _list_java_dir(ta_dst)
            missing, stale, changed = _check_pair_map(src_map, ta_dst, dst_map, check_stale=True)
            buckets.append({
                "name": "theme-assistant:iconkit",
                "dst_dir": ta_dst,
                "src_map": src_map,
                "dst_map": dst_map,
                "missing": missing,
                "stale": stale,
                "changed": changed,
                "remove_stale_files": [ta_dst / k for k in stale],
            })

    if target in ("all", "tusi-app") and TUSI_APP_DIR.is_dir():
        # 1. iconkit
        app_ic_dst = ICONKIT_TARGETS["tusi-app"]
        src_ic = _list_java_dir(ICONKIT_SRC)
        dst_ic = _list_java_dir(app_ic_dst)
        m, s, c = _check_pair_map(src_ic, app_ic_dst, dst_ic, check_stale=True)
        buckets.append({
            "name": "tusi-app:iconkit",
            "dst_dir": app_ic_dst,
            "src_map": src_ic,
            "dst_map": dst_ic,
            "missing": m,
            "stale": s,
            "changed": c,
            "remove_stale_files": [app_ic_dst / k for k in s],
        })

        # 2. Kotlin engine files + forbidden legacy Java duplicates
        engine_src = {f"{stem}.kt": ROOT / "src" / "com" / "alice" / "toast" / f"{stem}.kt" for stem in ENGINE_STEMS}
        engine_dst = {
            name: APP_KOTLIN_DST / name
            for name in engine_src
            if (APP_KOTLIN_DST / name).is_file()
        }
        m, _, c = _check_pair_map(engine_src, APP_KOTLIN_DST, engine_dst, check_stale=False)
        stale_java = [
            f"{stem}.java"
            for stem in ENGINE_STEMS
            if (APP_JAVA_DST / f"{stem}.java").is_file()
        ]
        buckets.append({
            "name": "tusi-app:engine",
            "dst_dir": APP_KOTLIN_DST,
            "src_map": engine_src,
            "dst_map": engine_dst,
            "missing": m,
            "stale": stale_java,
            "changed": c,
            "remove_stale_files": [APP_JAVA_DST / k for k in stale_java],
        })

        # 3. Shared studio Kotlin UI files
        studio_src = {name: ROOT / "src" / "com" / "alice" / "toast" / "ui" / name for name in STUDIO_FILES}
        studio_dst = {
            name: APP_KOTLIN_DST / name
            for name in studio_src
            if (APP_KOTLIN_DST / name).is_file()
        }
        m, s, c = _check_pair_map(studio_src, APP_KOTLIN_DST, studio_dst, check_stale=False)
        buckets.append({
            "name": "tusi-app:studio",
            "dst_dir": APP_KOTLIN_DST,
            "src_map": studio_src,
            "dst_map": studio_dst,
            "missing": m,
            "stale": s,
            "changed": c,
            "remove_stale_files": [],
        })

        # 4. Shared asset files
        af_src = {name: ROOT / "assets" / name for name in ASSET_FILES}
        af_dst = {
            name: APP_ASSETS_DST / name
            for name in af_src
            if (APP_ASSETS_DST / name).is_file()
        }
        m, s, c = _check_pair_map(af_src, APP_ASSETS_DST, af_dst, check_stale=False)
        buckets.append({
            "name": "tusi-app:assets-files",
            "dst_dir": APP_ASSETS_DST,
            "src_map": af_src,
            "dst_map": af_dst,
            "missing": m,
            "stale": s,
            "changed": c,
            "remove_stale_files": [],
        })

        # 5. Shared mirrored asset directories
        for dname in ASSET_DIRS:
            sd = ROOT / "assets" / dname
            dd = APP_ASSETS_DST / dname
            sm = _list_rel_files(sd)
            dm = _list_rel_files(dd)
            m, s, c = _check_pair_map(sm, dd, dm, check_stale=True)
            buckets.append({
                "name": f"tusi-app:assets/{dname}",
                "dst_dir": dd,
                "src_map": sm,
                "dst_map": dm,
                "missing": m,
                "stale": s,
                "changed": c,
                "remove_stale_files": [dd / k for k in s],
            })

    return buckets


def verify_canonical_sources() -> list[str]:
    missing: list[str] = []
    if not ICONKIT_SRC.is_dir():
        missing.append(str(ICONKIT_SRC))
    for stem in ENGINE_STEMS:
        p = ROOT / "src" / "com" / "alice" / "toast" / f"{stem}.kt"
        if not p.is_file():
            missing.append(str(p))
    for name in STUDIO_FILES:
        p = ROOT / "src" / "com" / "alice" / "toast" / "ui" / name
        if not p.is_file():
            missing.append(str(p))
    for name in ASSET_FILES:
        p = ROOT / "assets" / name
        if not p.is_file():
            missing.append(str(p))
    for dname in ASSET_DIRS:
        p = ROOT / "assets" / dname
        if not p.is_dir():
            missing.append(str(p))
    return missing


def apply_buckets(buckets: list[dict]) -> None:
    for b in buckets:
        dst_dir: Path = b["dst_dir"]
        dst_dir.mkdir(parents=True, exist_ok=True)
        for stale_path in b["remove_stale_files"]:
            if stale_path.is_file():
                stale_path.unlink()
        for rel_name, sp in b["src_map"].items():
            dp = dst_dir / rel_name
            dp.parent.mkdir(parents=True, exist_ok=True)
            if not dp.is_file() or sp.read_bytes() != dp.read_bytes():
                shutil.copy2(sp, dp)


def check_target(target: str = "all") -> tuple[bool, list[str]]:
    """Return (ok, messages) for tests and CLI."""
    src_missing = verify_canonical_sources()
    if src_missing:
        return False, [f"Canonical source missing: {p}" for p in src_missing]
    buckets = collect_plan(target)
    if not buckets:
        return True, [f"SKIP: no sibling targets found for --target {target}"]
    drifted: list[str] = []
    for b in buckets:
        if b["missing"] or b["stale"] or b["changed"]:
            drifted.append(
                f"{b['name']}: missing={len(b['missing'])}{b['missing'][:5]} "
                f"stale={len(b['stale'])}{b['stale'][:5]} "
                f"changed={len(b['changed'])}{b['changed'][:5]}"
            )
    if drifted:
        return False, drifted
    total_files = sum(len(b["src_map"]) for b in buckets)
    return True, [f"OK: shared sources in sync ({len(buckets)} buckets, {total_files} files)"]


def main() -> int:
    ap = argparse.ArgumentParser(description="Sync canonical tusi-icons code/assets to sibling apps")
    group = ap.add_mutually_exclusive_group(required=True)
    group.add_argument("--check", action="store_true")
    group.add_argument("--apply", action="store_true")
    ap.add_argument("--target", choices=("all", "tusi-app", "theme-assistant"), default="all")
    args = ap.parse_args()

    src_missing = verify_canonical_sources()
    if src_missing:
        for p in src_missing:
            print(f"ERROR: canonical source missing: {p}", file=sys.stderr)
        return 2

    buckets = collect_plan(args.target)
    if not buckets:
        print(f"SKIP: no sibling targets found for --target {args.target}")
        return 0

    if args.check:
        ok, msgs = check_target(args.target)
        if ok:
            print("\n".join(msgs))
            return 0
        print("DRIFT detected between tusi-icons and sibling target(s):", file=sys.stderr)
        for m in msgs:
            print(f"  - {m}", file=sys.stderr)
        print("Run `./tusi sync-shared` (or `python3 tools/sync_shared.py --apply`) to synchronize.", file=sys.stderr)
        return 1

    apply_buckets(buckets)
    ok, msgs = check_target(args.target)
    if not ok:
        print("ERROR: sync verification failed after --apply:", file=sys.stderr)
        for m in msgs:
            print(f"  - {m}", file=sys.stderr)
        return 1
    print(f"SYNCED ({args.target}): {msgs[0]}")
    for b in buckets:
        n_upd = len(b["missing"]) + len(b["changed"])
        n_rm = len(b["remove_stale_files"])
        if n_upd or n_rm:
            print(f"  - {b['name']}: updated {n_upd}, removed {n_rm}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
