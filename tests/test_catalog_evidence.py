"""Pure-data parity checks for catalog, appfilter, evidence, and 14-series tables.

Runs as part of `./tusi check` (<1s, zero APK build) so catalog/evidence drift is
caught locally before pushing main or pack/* branches.
"""
from pathlib import Path
import re
import sys
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'assets'
EVIDENCE = ROOT / 'design/evidence'
if str(ROOT / 'framework') not in sys.path:
    sys.path.insert(0, str(ROOT / 'framework'))

from common import read_tsv
import tusi_cli


def _component_package(component: str) -> str:
    assert component.startswith('ComponentInfo{') and component.endswith('}'), component
    return component[len('ComponentInfo{'):-1].split('/', 1)[0]


def _java_ordered_series() -> list[str]:
    text = (ROOT / 'src/com/alice/toast/SeriesIcons.java').read_text(encoding='utf-8')
    match = re.search(r'ORDERED_SERIES\s*=\s*Arrays\.asList\((.*?)\);', text, re.S)
    assert match, '未在 SeriesIcons.java 中找到 ORDERED_SERIES 定义'
    return re.findall(r'"([a-z0-9_]+)"', match.group(1))


class CatalogEvidenceParityTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.catalog_rows = read_tsv(ASSETS / 'catalog.tsv')
        cls.catalog_ids = {r[0] for r in cls.catalog_rows if r}
        cls.alias_rows = read_tsv(ASSETS / 'aliases.tsv')
        cls.bases = {r[0]: r[1] for r in cls.alias_rows if len(r) >= 2}

        af_root = ET.parse(ASSETS / 'appfilter.xml').getroot()
        cls.item_nodes = af_root.findall('item')
        cls.package_nodes = af_root.findall('package')
        cls.components = {n.get('component'): n.get('drawable') for n in cls.item_nodes}
        cls.packages = {n.get('name'): n.get('drawable') for n in cls.package_nodes}

    def test_appfilter_has_no_duplicate_entries(self):
        self.assertEqual(len(self.components), len(self.item_nodes), 'appfilter.xml 存在重复启动组件')
        self.assertEqual(len(self.packages), len(self.package_nodes), 'appfilter.xml 存在重复包名默认映射')

    def test_catalog_matches_appfilter_mappings(self):
        declared = {
            (pkg, row[0])
            for row in self.catalog_rows if len(row) >= 4
            for pkg in row[3].split()
        }
        mapped = {
            (pkg, self.bases.get(key, key))
            for pkg, key in self.packages.items()
        }
        mapped.update(
            (_component_package(comp), self.bases.get(key, key))
            for comp, key in self.components.items()
        )
        # Keep parity rule aligned with tests/verify.py:314-317.
        diff = sorted(declared ^ mapped)
        self.assertEqual(diff, [], f'主目录与 appfilter 映射不一致（前 10 项）：{diff[:10]}')

    def test_evidence_tables_match_appfilter(self):
        evidence_rows = []
        hist_path = EVIDENCE / 'components-historical.tsv'
        for row in read_tsv(hist_path):
            if len(row) >= 5:
                evidence_rows.append((row[0], row[1], row[2], row[3], f'components-historical.tsv:{row[4]}', row[4] == '1.2.0'))
        for name in ('components-oem.tsv', 'components-feedback.tsv'):
            for row in read_tsv(EVIDENCE / name):
                if len(row) >= 4:
                    evidence_rows.append((row[0], row[1], row[2], row[3], name, False))

        mismatches = []
        for icon, package, activity, note, src, direct_match in evidence_rows:
            if activity:
                comp = f'ComponentInfo{{{package}/{activity}}}'
                actual = self.components.get(comp)
                # Keep parity rules aligned with tests/verify.py:305-306 (1.2.0 direct) and :334-335 (base alias).
                resolved = actual if direct_match else (self.bases.get(actual, actual) if actual is not None else None)
                if (icon, package, activity) == ('toast_self', 'com.alice.toast', 'com.alice.toast.MainActivity'):
                    if resolved in ('toast_self', 'app_toast_skeuomorphic'):
                        continue
                if resolved != icon:
                    mismatches.append((src, icon, package, activity, actual, note))
            else:
                actual = self.packages.get(package)
                base = self.bases.get(actual, actual) if actual is not None else None
                if base != icon and not any(
                    c.startswith(f'ComponentInfo{{{package}/') and self.bases.get(v, v) == icon
                    for c, v in self.components.items()
                ):
                    mismatches.append((src, icon, package, '', actual, note))
        self.assertEqual(mismatches, [], f'证据表与 appfilter 不一致（前 10 项）：{mismatches[:10]}')

    def test_no_launcher_and_vivo_review_consistency(self):
        no_launcher = {
            r[0] for r in read_tsv(ASSETS / 'no-launcher.tsv')
            if r and not r[0].startswith('#')
        }
        exact_pkgs = {_component_package(c) for c in self.components}
        self.assertEqual(sorted(no_launcher & exact_pkgs), [], 'no-launcher.tsv 与精确启动入口冲突')
        self.assertEqual(
            sorted(no_launcher - self.packages.keys()),
            [],
            'no-launcher.tsv 包含未在 appfilter.xml 中声明包名默认映射的包',
        )
        reviewed_vivo = {
            r[1] for r in read_tsv(EVIDENCE / 'vivo-review.tsv')
            if len(r) >= 2 and not r[0].startswith('#')
        }
        self.assertEqual(len(reviewed_vivo), 14)
        self.assertLessEqual(reviewed_vivo - {'com.vivo.ai.ime.nex'}, no_launcher)

    def test_series_icons_and_constants_parity(self):
        java_series = _java_ordered_series()
        self.assertEqual(
            set(java_series),
            set(tusi_cli.SERIES_IDS),
            f'SeriesIcons.java 与 tusi_cli.SERIES_IDS 不一致：{java_series} vs {sorted(tusi_cli.SERIES_IDS)}',
        )
        self.assertEqual(len(java_series), len(set(java_series)), 'ORDERED_SERIES 含重复项')

        seen_icons = set()
        for row in read_tsv(ASSETS / 'series-icons.tsv'):
            if not row or row[0].startswith('#'):
                continue
            self.assertEqual(len(row), 4, f'series-icons.tsv 列数无效：{row}')
            icon_id, series_id, _, _ = row
            self.assertNotIn(icon_id, seen_icons, f'series-icons.tsv 重复图标 ID：{icon_id}')
            seen_icons.add(icon_id)
            self.assertIn(icon_id, self.catalog_ids, f'series-icons.tsv 引用未知图标：{icon_id}')
            self.assertIn(series_id, tusi_cli.SERIES_IDS, f'series-icons.tsv 引用未注册系列：{series_id}')

    def test_region_series_parity(self):
        seen_pkgs = set()
        for row in read_tsv(ASSETS / 'region-series.tsv'):
            if not row or row[0].startswith('#'):
                continue
            self.assertEqual(len(row), 4, f'region-series.tsv 列数无效：{row}')
            pkg, base_id, _, _ = row
            self.assertNotIn(pkg, seen_pkgs, f'region-series.tsv 重复包名：{pkg}')
            seen_pkgs.add(pkg)
            self.assertIn(base_id, self.catalog_ids, f'region-series.tsv 引用未知基准图标：{base_id}')


if __name__ == '__main__':
    unittest.main()
