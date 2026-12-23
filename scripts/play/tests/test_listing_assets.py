"""Offline QA for the Korean Google Play image bundle."""
import hashlib
import json
import subprocess
import sys
import unittest
from pathlib import Path

from scripts.play import verify_listing_assets as checks


def jeju_manifest():
    manifest = json.loads((checks.BASE / 'manifest.json').read_text(encoding='utf-8'))
    manifest['source_main_sha'] = 'a' * 40
    manifest['version_basis'] = 'Exact integrated main commit ' + manifest['source_main_sha']
    runs = manifest['source_workflow_runs']
    for kind, run in runs.items():
        run.update(head_sha=manifest['source_main_sha'], conclusion='success', captures={})
        for _, suite, source in checks.LEGACY_SCREENS + checks.JEJU_SCREENS:
            if suite == kind:
                run['captures'][source] = hashlib.sha256(source.encode()).hexdigest()
    for entry, (name, suite, source) in zip(manifest['files'][2:], checks.JEJU_SCREENS):
        run = runs[suite]
        entry['name'] = name
        entry['source'] = (f"Real Android {suite} run {run['run_id']}; {source}; "
                           f"original_png_sha256={run['captures'][source]}")
    return manifest


class ListingAssetTest(unittest.TestCase):
    def test_store_assets(self):
        root = Path(__file__).resolve().parents[3]
        script = root / 'scripts' / 'play' / 'verify_listing_assets.py'
        result = subprocess.run([sys.executable, str(script)], cwd=root, text=True, capture_output=True)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_complete_jeju_manifest_and_all_three_suites(self):
        manifest = jeju_manifest()
        self.assertEqual(checks.check_manifest(manifest), checks.JEJU_SCREENS)
        for suite in ('2c', '3a', '3b'):
            for field in ('head_sha', 'conclusion', 'sha256', 'run_id', 'captures'):
                with self.subTest(suite=suite, field=field):
                    incomplete = jeju_manifest()
                    del incomplete['source_workflow_runs'][suite][field]
                    with self.assertRaises(ValueError):
                        checks.check_manifest(incomplete)

    def test_mixed_names_or_originals_are_rejected_even_for_shared_output_names(self):
        legacy = json.loads((checks.BASE / 'manifest.json').read_text(encoding='utf-8'))
        for index, field in ((2, 'name'), (7, 'source'), (8, 'source')):
            with self.subTest(index=index, field=field):
                manifest = jeju_manifest()
                manifest['files'][index][field] = legacy['files'][index][field]
                with self.assertRaises(ValueError):
                    checks.check_manifest(manifest)

    def test_wrong_source_hash_stale_main_or_incomplete_qa_is_rejected(self):
        for kind, field in (('2c', 'captures'), ('3a', 'captures'), ('3b', 'captures'),
                            ('3a', 'head_sha'), ('3b', 'conclusion')):
            with self.subTest(kind=kind, field=field):
                manifest = jeju_manifest()
                run = manifest['source_workflow_runs'][kind]
                if field == 'captures':
                    if kind == '2c':
                        run[field]['jeju-06-expenses.png'] = 'd' * 64
                    else:
                        run[field].popitem()
                else:
                    run[field] = 'f' * 40 if field == 'head_sha' else 'failure'
                with self.assertRaises(ValueError):
                    checks.check_manifest(manifest)

    def test_renamed_regression_capture_is_not_a_jeju_screenshot(self):
        manifest = jeju_manifest()
        captures = manifest['source_workflow_runs']['2c']['captures']
        digest = captures['07-expenses-light.png']
        captures['jeju-06-expenses.png'] = digest
        entry = manifest['files'][7]
        entry['source'] = entry['source'].split('=')[0] + '=' + digest
        with self.assertRaisesRegex(ValueError, 'repeated capture'):
            checks.check_manifest(manifest)

if __name__ == '__main__':
    unittest.main()
