"""CLI tool to trim icon margins and unify canvas size (280 px inside 288 px)."""
import argparse
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'framework'))
import icon_trim


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--dir', type=Path, help='批量处理任意本地目录中的 PNG/WebP 散图')
    parser.add_argument('--recursive', action='store_true', help='与 --dir 配合，递归处理子目录')
    parser.add_argument('--pack', type=Path, default=ROOT, help='产品工作区根目录（默认当前目录）')
    parser.add_argument('--dry-run', action='store_true', help='仅预检统计，不写入文件')
    parser.add_argument('--force', action='store_true', help='即使已达标也强制重采样')
    parser.add_argument('--no-studio', action='store_true', help='不同步更新本机 tusi-icons-studio 记录')
    parser.add_argument('--jobs', type=int, help='并发进程数')
    args = parser.parse_args()

    if args.dir is not None:
        res = icon_trim.trim_directory(
            args.dir,
            recursive=args.recursive,
            dry_run=args.dry_run,
            force=args.force,
            workers=args.jobs,
        )
        tag = '[预检]' if res['dry_run'] else '[完成]'
        print(f"{tag} 目录 {res['directory']}：共 {res['total']} 枚，变动 {res['changed']} 枚，跳过 {res['skipped']} 枚")
        return

    res = icon_trim.trim_pack(
        args.pack,
        sync_studio=not args.no_studio,
        dry_run=args.dry_run,
        force=args.force,
        workers=args.jobs,
    )
    tag = '[预检]' if res['dry_run'] else '[完成]'
    print(
        f"{tag} [{res['style']}] 主图 {res['drawables_changed']}/{res['drawables_total']} · "
        f"系列 {res['series_changed']}/{res['series_total']} · 动态 {res['dynamic_changed']} · "
        f"原版 {res['originals_changed']} · 启动图={'已同步' if res['launcher_synced'] else '未变'} · "
        f"来源表 {res['sources_updated']} · 工作室 {res['studio_synced']}"
    )


if __name__ == '__main__':
    main()
