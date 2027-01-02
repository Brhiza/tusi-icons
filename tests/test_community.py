import io
import json
import os
import stat
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'framework'))
import community


def _png_bytes(size=256, color=(20, 120, 220, 255), transparent_corner=True):
    im = Image.new('RGBA', (size, size), color)
    if transparent_corner:
        im.putpixel((0, 0), (0, 0, 0, 0))
    buf = io.BytesIO()
    im.save(buf, format='PNG')
    return buf.getvalue()


def _build_zip(
    path: Path,
    author_id='abc123def456',
    name='阿吐',
    style='toast',
    bad_entry=None,
    consent=True,
    icon_color_1=(10, 160, 90, 255),
):
    manifest = {
        'schemaVersion': 1,
        'type': 'community_submission',
        'style': style,
        'styleName': '吐司拟物',
        'submittedAt': '2026-12-28T08:00:00Z',
        'author': {'id': author_id, 'name': name, 'bio': '酷安 @atu', 'avatar': 'avatar.png'},
        'items': [
            {
                'index': 1,
                'appName': '示例一',
                'packageName': 'com.example.one',
                'component': 'com.example.one/.MainActivity',
                'icon': 'icons/0001.png',
            },
            {
                'index': 2,
                'appName': '示例二',
                'packageName': 'com.example.two',
                'component': '',
                'icon': 'icons/0002.png',
            },
        ],
    }
    if consent:
        manifest['licenseConsent'] = {
            'agreed': True,
            'license': 'TOAST-COMMUNITY-ATTRIBUTION-v1',
        }
    with ZipFile(path, 'w') as zf:
        zf.writestr('community-submission.json', json.dumps(manifest, ensure_ascii=False))
        zf.writestr('avatar.png', _png_bytes(192, (220, 100, 40, 255)))
        zf.writestr('icons/0001.png', _png_bytes(256, icon_color_1))
        zf.writestr('icons/0002.png', _png_bytes(320, (80, 90, 240, 255)))
        if bad_entry:
            zf.writestr(bad_entry, b'evil')


class CommunityToolTests(unittest.TestCase):
    def test_inspect_approve_dedupe_hash_cleanup_and_export(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / 'tusi-community'
            site = Path(tmp) / 'site'
            zip_path = Path(tmp) / 'sub.zip'
            zip_updated = Path(tmp) / 'sub_v2.zip'
            _build_zip(zip_path)
            _build_zip(zip_updated, icon_color_1=(240, 80, 40, 255))

            report = community.inspect_zip(zip_path, root=root)
            self.assertEqual(report['author']['name'], '阿吐')
            self.assertTrue(report['author']['hasAvatar'])
            self.assertTrue(report['licenseConsent']['agreed'])
            self.assertEqual(len(report['items']), 2)
            self.assertTrue(all(it['ok'] and it['packageValid'] for it in report['items']))

            res1 = community.approve_zip(root, zip_path, only_indices=[1], featured=True, popularity=5)
            self.assertEqual(len(res1['approved']), 1)
            self.assertEqual(res1['totalIcons'], 1)
            avatars = list((root / 'avatars').glob('abc123def456_*.webp'))
            self.assertEqual(len(avatars), 1)
            icons_v1 = list((root / 'icons/toast').glob('*.webp'))
            self.assertEqual(len(icons_v1), 1)
            old_icon_path = icons_v1[0]

            # Re-approve with updated icon 1; old hashed file must be removed and icon 2 added
            res2 = community.approve_zip(root, zip_updated, popularity=3)
            self.assertEqual(len(res2['approved']), 2)
            self.assertEqual(res2['totalIcons'], 2)
            self.assertFalse(old_icon_path.exists())
            self.assertEqual(len(list((root / 'icons/toast').glob('*.webp'))), 2)

            idx = json.loads((root / 'index.json').read_text(encoding='utf-8'))
            self.assertEqual(idx['rawBaseUrl'], community.RAW_BASE_URL)
            self.assertEqual(idx['assetBaseUrl'], community.ASSET_BASE_URL)
            self.assertEqual(len(idx['authors']), 1)
            self.assertEqual(idx['authors'][0]['iconCount'], 2)
            self.assertEqual(idx['authors'][0]['popularityScore'], 6)
            self.assertEqual(len(idx['authors'][0]['avatarSha256']), 64)
            self.assertTrue(all(len(it['sha256']) == 64 for it in idx['icons']))

            out = community.export_site(root, site)
            self.assertTrue((out / 'index.json').is_file())
            self.assertEqual(len(list((out / 'avatars').glob('abc123def456_*.webp'))), 1)
            self.assertEqual(len(list((out / 'icons/toast').glob('*.webp'))), 2)

    def test_review_edit_set_icon_and_revoke(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / 'tusi-community'
            inbox = Path(tmp) / 'inbox'
            inbox.mkdir()
            zip_path = inbox / 'pack1.zip'
            _build_zip(zip_path)

            review = community.review_inbox(root, inbox)
            self.assertEqual(review['totalItems'], 2)
            self.assertTrue(Path(review['previewPath']).is_file())

            res = community.approve_zip(root, zip_path, popularity=2)
            first_id = res['approved'][0]

            updated_author = community.edit_author(root, 'abc123def456', name='阿吐新', bio='新简介', bonus=10)
            self.assertEqual(updated_author['name'], '阿吐新')
            self.assertEqual(updated_author['bonus'], 10)

            updated_icon = community.set_icon(root, first_id, featured=True, popularity=7)
            self.assertTrue(updated_icon['featured'])
            self.assertEqual(updated_icon['popularity'], 7)

            rev_one = community.revoke(root, entry_id=first_id)
            self.assertEqual(rev_one['removedIcons'], 1)
            self.assertEqual(rev_one['totalIcons'], 1)

            rev_all = community.revoke(root, author_id='abc123def456', remove_avatar=True)
            self.assertEqual(rev_all['removedIcons'], 1)
            self.assertTrue(rev_all['removedAvatar'])
            self.assertTrue(rev_all['removedAuthor'])
            self.assertEqual(rev_all['totalIcons'], 0)
            self.assertEqual(list((root / 'avatars').glob('*.webp')), [])
            self.assertEqual(list((root / 'icons/toast').glob('*.webp')), [])

    def test_rejects_zip_slip(self):
        with tempfile.TemporaryDirectory() as tmp:
            zip_path = Path(tmp) / 'evil.zip'
            _build_zip(zip_path, bad_entry='../escape.png')
            with self.assertRaises(ValueError):
                community.inspect_zip(zip_path)

    def test_requires_license_consent_by_default(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / 'tusi-community'
            zip_path = Path(tmp) / 'noconsent.zip'
            _build_zip(zip_path, consent=False)
            report = community.inspect_zip(zip_path, root=root)
            self.assertFalse(report['licenseConsent']['agreed'])
            with self.assertRaises(ValueError):
                community.approve_zip(root, zip_path)
            res = community.approve_zip(root, zip_path, require_consent=False)
            self.assertEqual(res['totalIcons'], 2)

    def test_rejects_forged_file_size_and_high_compression_ratio(self):
        with tempfile.TemporaryDirectory() as tmp:
            # Build a zip whose single entry is 6 MiB compressed down via deflate,
            # then spoof its local header and central directory file_size to 16 bytes.
            orig = Path(tmp) / 'orig.zip'
            with ZipFile(orig, 'w', compression=ZIP_DEFLATED) as zf:
                zf.writestr('community-submission.json', b'A' * (6 * 1024 * 1024))
            raw = bytearray(orig.read_bytes())
            lfh = raw.find(b'PK\x03\x04')
            raw[lfh + 22:lfh + 26] = (16).to_bytes(4, 'little')
            cd = raw.find(b'PK\x01\x02')
            raw[cd + 24:cd + 28] = (16).to_bytes(4, 'little')
            spoofed = Path(tmp) / 'spoofed.zip'
            spoofed.write_bytes(bytes(raw))
            with ZipFile(spoofed, 'r') as zf:
                self.assertEqual(zf.infolist()[0].file_size, 16)
            with self.assertRaises(ValueError):
                community.inspect_zip(spoofed)

            # High compression ratio (>100x) below 5 MiB must also be rejected.
            ratio_zip = Path(tmp) / 'ratio.zip'
            with ZipFile(ratio_zip, 'w', compression=ZIP_DEFLATED) as zf:
                zf.writestr('community-submission.json', b'Z' * (2 * 1024 * 1024))
            with self.assertRaises(ValueError):
                community.inspect_zip(ratio_zip)

            # Even if a ZipExtFile stream yields more bytes than a spoofed file_size header,
            # _read_zip_member_limited enforces the real byte cap while streaming.
            with ZipFile(ratio_zip, 'r') as zf:
                info = zf.infolist()[0]
                info.file_size = 16
                from unittest import mock
                with mock.patch.object(zf, 'open', return_value=io.BytesIO(b'X' * (6 * 1024 * 1024))):
                    with self.assertRaises(ValueError):
                        community._read_zip_member_limited(zf, info, community.MAX_ICON_BYTES, community.MAX_TOTAL_BYTES)

    def test_rejects_symlink_special_file_collision_and_unsafe_names(self):
        with tempfile.TemporaryDirectory() as tmp:
            # Symlink entry
            sym_zip = Path(tmp) / 'sym.zip'
            _build_zip(sym_zip)
            with ZipFile(sym_zip, 'a') as zf:
                info = ZipInfo('icons/link.png')
                info.create_system = 3
                info.external_attr = (stat.S_IFLNK | 0o777) << 16
                zf.writestr(info, b'../secret.png')
            with self.assertRaises(ValueError):
                community.inspect_zip(sym_zip)

            # Special FIFO entry
            fifo_zip = Path(tmp) / 'fifo.zip'
            _build_zip(fifo_zip)
            with ZipFile(fifo_zip, 'a') as zf:
                info = ZipInfo('icons/pipe')
                info.create_system = 3
                info.external_attr = (stat.S_IFIFO | 0o644) << 16
                zf.writestr(info, b'')
            with self.assertRaises(ValueError):
                community.inspect_zip(fifo_zip)

            # Case collision
            col_zip = Path(tmp) / 'col.zip'
            _build_zip(col_zip)
            with ZipFile(col_zip, 'a') as zf:
                zf.writestr('icons/0001.PNG', _png_bytes(128))
            with self.assertRaises(ValueError):
                community.inspect_zip(col_zip)

            # Duplicate entry
            dup_zip = Path(tmp) / 'dup.zip'
            _build_zip(dup_zip)
            with ZipFile(dup_zip, 'a') as zf:
                zf.writestr('icons/0001.png', _png_bytes(128))
            with self.assertRaises(ValueError):
                community.inspect_zip(dup_zip)

            for bad in ('C:evil.png', 'icons//0001.png', './icons/a.png', 'icons/./a.png', '.'):
                self.assertFalse(community._safe_zip_name(bad), f'should reject {bad}')

    def test_rejects_bad_image_oversized_manifest_depth_bad_index_and_bad_pkg(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / 'tusi-community'
            # Corrupt PNG bytes
            bad_img_zip = Path(tmp) / 'badimg.zip'
            with ZipFile(bad_img_zip, 'w') as zf:
                manifest = {
                    'schemaVersion': 1,
                    'style': 'toast',
                    'author': {'id': 'abc123def456', 'name': '阿吐'},
                    'licenseConsent': {'agreed': True, 'license': 'v1'},
                    'items': [{'index': 1, 'appName': '坏图', 'packageName': 'com.example.bad', 'icon': 'icons/bad.png'}],
                }
                zf.writestr('community-submission.json', json.dumps(manifest))
                zf.writestr('icons/bad.png', b'not-a-valid-png')
            report = community.inspect_zip(bad_img_zip)
            self.assertFalse(report['items'][0]['ok'])
            self.assertIn('error', report['items'][0])
            with self.assertRaises(ValueError):
                community.approve_zip(root, bad_img_zip)

            # Oversized image dimensions (> MAX_IMAGE_DIM)
            self.assertLessEqual(community.Image.MAX_IMAGE_PIXELS, 4096 * 4096)

            # Deeply nested JSON (> MAX_JSON_DEPTH)
            deep_zip = Path(tmp) / 'deep.zip'
            nested = '{"a":' * 30 + '1' + '}' * 30
            with ZipFile(deep_zip, 'w') as zf:
                zf.writestr('community-submission.json', nested)
            with self.assertRaises(ValueError):
                community.inspect_zip(deep_zip)

            # Non-integer index (string / bool)
            for bad_idx in ('1', True, 1.5, -1):
                idx_zip = Path(tmp) / 'badidx.zip'
                with ZipFile(idx_zip, 'w') as zf:
                    manifest = {
                        'schemaVersion': 1,
                        'style': 'toast',
                        'author': {'id': 'abc123def456', 'name': '阿吐'},
                        'items': [{'index': bad_idx, 'appName': '测试', 'packageName': 'com.example.ok', 'icon': 'icons/a.png'}],
                    }
                    zf.writestr('community-submission.json', json.dumps(manifest))
                    zf.writestr('icons/a.png', _png_bytes(128))
                with self.assertRaises(ValueError):
                    community.inspect_zip(idx_zip)

            # Invalid packageName in approve_zip
            bad_pkg_zip = Path(tmp) / 'badpkg.zip'
            with ZipFile(bad_pkg_zip, 'w') as zf:
                manifest = {
                    'schemaVersion': 1,
                    'style': 'toast',
                    'author': {'id': 'abc123def456', 'name': '阿吐'},
                    'licenseConsent': {'agreed': True, 'license': 'v1'},
                    'items': [{'index': 1, 'appName': '非法包', 'packageName': 'bad..pkg!', 'icon': 'icons/a.png'}],
                }
                zf.writestr('community-submission.json', json.dumps(manifest))
                zf.writestr('icons/a.png', _png_bytes(128))
            with self.assertRaises(ValueError):
                community.approve_zip(root, bad_pkg_zip)

            # Empty packageName dedupes uniformly by appName across approve_zip and inspect_zip
            nopkg_zip = Path(tmp) / 'nopkg.zip'
            with ZipFile(nopkg_zip, 'w') as zf:
                manifest = {
                    'schemaVersion': 1,
                    'style': 'toast',
                    'author': {'id': 'abc123def456', 'name': '阿吐'},
                    'licenseConsent': {'agreed': True, 'license': 'v1'},
                    'items': [{'index': 1, 'appName': '无包应用', 'packageName': '', 'icon': 'icons/a.png'}],
                }
                zf.writestr('community-submission.json', json.dumps(manifest))
                zf.writestr('icons/a.png', _png_bytes(128))
            res1 = community.approve_zip(root, nopkg_zip)
            self.assertEqual(res1['totalIcons'], 1)
            rep_dup = community.inspect_zip(nopkg_zip, root=root)
            self.assertTrue(rep_dup['items'][0]['duplicate'])
            res2 = community.approve_zip(root, nopkg_zip)
            self.assertEqual(res2['totalIcons'], 1)

    def test_publish_stages_only_managed_paths_and_export_skips_symlinks(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / 'tusi-community'
            site = Path(tmp) / 'site'
            zip_path = Path(tmp) / 'sub.zip'
            _build_zip(zip_path)
            community.approve_zip(root, zip_path)

            # Export must skip symlinks placed inside icons/
            secret = Path(tmp) / 'secret.txt'
            secret.write_text('top-secret', encoding='utf-8')
            sym_icon = root / 'icons/toast/evil_link.webp'
            os.symlink(secret, sym_icon)
            out = community.export_site(root, site)
            self.assertFalse((out / 'icons/toast/evil_link.webp').exists())
            sym_icon.unlink()

            # publish() must commit only managed files/dirs and leave untracked stray files alone
            subprocess.run(['git', 'init', str(root)], check=True, stdout=subprocess.DEVNULL)
            subprocess.run(['git', '-C', str(root), 'config', 'user.email', 'test@example.com'], check=True)
            subprocess.run(['git', '-C', str(root), 'config', 'user.name', 'Test'], check=True)
            stray = root / 'stray_secret.txt'
            stray.write_text('do-not-commit', encoding='utf-8')
            pub = community.publish(root, message='test publish', push=False)
            self.assertTrue(pub['committed'])
            tracked = subprocess.run(
                ['git', '-C', str(root), 'ls-files'], capture_output=True, text=True, check=True
            ).stdout.splitlines()
            self.assertIn('index.json', tracked)
            self.assertNotIn('stray_secret.txt', tracked)


if __name__ == '__main__':
    unittest.main()
