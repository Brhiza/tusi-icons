#!/usr/bin/env python3
"""Sync canonical framework/src/iconkit/*.java into sibling toast-theme-assistant/iconkit/.

Usage:
  python3 tools/sync_iconkit.py --check
  python3 tools/sync_iconkit.py --apply
"""
from __future__ import annotations

import argparse
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SRC_DIR = ROOT / "framework" / "src" / "iconkit"
DEFAULT_DST_DIR = ROOT.parent / "toast-theme-assistant" / "iconkit" / "src" / "main" / "java" / "iconkit"
EXCLUDED: frozenset[str] = frozenset()


def list_canonical_files(src_dir: Path, extra_exclude: frozenset[str] = frozenset()) -> dict[str, Path]:
    excluded = EXCLUDED | extra_exclude
    return {
        p.name: p
        for p in sorted(src_dir.iterdir())
        if p.is_file() and p.suffix == ".java" and p.name not in excluded
    }


def diff_dirs(
    src_dir: Path,
    dst_dir: Path,
    extra_exclude: frozenset[str] = frozenset(),
) -> tuple[list[str], list[str], list[str]]:
    src_files = list_canonical_files(src_dir, extra_exclude)
    dst_files = (
        {p.name: p for p in sorted(dst_dir.iterdir()) if p.is_file() and p.suffix == ".java"}
        if dst_dir.is_dir()
        else {}
    )
    missing = [name for name in src_files if name not in dst_files]
    stale = [name for name in dst_files if name not in src_files]
    changed = [
        name
        for name, sp in src_files.items()
        if name in dst_files and sp.read_bytes() != dst_files[name].read_bytes()
    ]
    return missing, stale, changed


def main() -> int:
    ap = argparse.ArgumentParser()
    group = ap.add_mutually_exclusive_group(required=True)
    group.add_argument("--check", action="store_true")
    group.add_argument("--apply", action="store_true")
    ap.add_argument("--dst", type=Path, default=DEFAULT_DST_DIR)
    ap.add_argument("--exclude", default="", help="comma-separated iconkit Java filenames to exclude")
    args = ap.parse_args()
    extra_exclude = frozenset(x.strip() for x in args.exclude.split(",") if x.strip())

    if not SRC_DIR.is_dir():
        print(f"ERROR: canonical iconkit source missing: {SRC_DIR}", file=sys.stderr)
        return 2
    if not args.dst.parent.is_dir():
        if args.check:
            print(f"SKIP: sibling target not found at {args.dst}")
            return 0
        args.dst.mkdir(parents=True, exist_ok=True)

    missing, stale, changed = diff_dirs(SRC_DIR, args.dst, extra_exclude)
    if args.check:
        if not missing and not stale and not changed:
            print(f"OK: iconkit in sync ({len(list_canonical_files(SRC_DIR, extra_exclude))} files)")
            return 0
        print(
            f"DRIFT: missing={missing} stale={stale} changed={changed}",
            file=sys.stderr,
        )
        return 1

    args.dst.mkdir(parents=True, exist_ok=True)
    src_files = list_canonical_files(SRC_DIR, extra_exclude)
    for name in stale:
        (args.dst / name).unlink(missing_ok=True)
    for name, sp in src_files.items():
        shutil.copy2(sp, args.dst / name)
    missing2, stale2, changed2 = diff_dirs(SRC_DIR, args.dst, extra_exclude)
    assert not missing2 and not stale2 and not changed2
    print(f"SYNCED {len(src_files)} files -> {args.dst} (removed {len(stale)} stale)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
