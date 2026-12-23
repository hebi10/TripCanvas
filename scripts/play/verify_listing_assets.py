#!/usr/bin/env python3
"""Verify TripCanvas Korean store assets using the Python standard library only."""
from __future__ import annotations
import hashlib
import json
from pathlib import Path
import re
import struct
import sys

BASE = Path(__file__).resolve().parents[2] / 'assets' / 'play-store' / 'ko-KR'
BRAND = {
    'store-icon-512.png': ((512, 512), 6),
    'feature-graphic-1024x500.png': ((1024, 500), 2),
}
SUITES = {'2c': 'qa', '3a': 'qa3a', '3b': 'qa3b'}
LEGACY_SCREENS = (
    ('01-home.png', '2c', '01-home-light.png'),
    ('02-workspace.png', '2c', '02a-workspace-overview-light.png'),
    ('03-schedule.png', '2c', '02d-workspace-schedule-route.png'),
    ('04-map.png', '3a', '03-map-all-light.png'),
    ('05-checklist.png', '2c', '03-checklist-light.png'),
    ('06-expenses.png', '2c', '07-expenses-light.png'),
    ('07-settlement.png', '3b', '05-settlement-light.png'),
    ('08-bookings.png', '3b', '08-bookings-light.png'),
)
JEJU_SCREENS = tuple((name, '2c', 'jeju-' + name) for name in (
    '01-summary.png', '02-schedule.png', '03-map.png', '04-bookings.png',
    '05-live.png', '06-expenses.png', '07-settlement.png', '08-report.png',
))


def screen_set(names):
    names = tuple(names)
    for screens in (LEGACY_SCREENS, JEJU_SCREENS):
        if names == tuple(BRAND) + tuple(row[0] for row in screens):
            return screens
    raise ValueError('Unexpected listing image names or order')


def specs(screens):
    return {**BRAND, **{name: ((1350, 2400), 2) for name, _, _ in screens}}


def valid_digest(value):
    return isinstance(value, str) and re.fullmatch('[0-9a-f]{64}', value) is not None


def check_manifest(manifest):
    if (not isinstance(manifest, dict) or manifest.get('package') != 'com.hebi.tripcanvas'
            or manifest.get('store_locale') != 'ko-KR'):
        raise ValueError('Incorrect app package or locale in asset manifest')
    files = manifest.get('files')
    if not isinstance(files, list) or any(not isinstance(row, dict) for row in files):
        raise ValueError('Missing listing image entries')
    screens = screen_set([entry.get('name') for entry in files])
    if [entry.get('order') for entry in files] != list(range(10)):
        raise ValueError('Incorrect image order')
    sha = manifest.get('source_main_sha')
    if (not isinstance(sha, str) or not re.fullmatch('[0-9a-f]{40}', sha)
            or manifest.get('version_basis') != f'Exact integrated main commit {sha}'):
        raise ValueError('Missing or inconsistent source main SHA')
    runs = manifest.get('source_workflow_runs')
    if not isinstance(runs, dict) or set(runs) != set(SUITES):
        raise ValueError('Expected 2c, 3a and 3b QA evidence')
    originals = set()
    for kind, run in runs.items():
        if (not isinstance(run, dict) or type(run.get('run_id')) is not int
                or run['run_id'] <= 0 or not valid_digest(run.get('sha256'))):
            raise ValueError(f'Invalid {kind} QA run ID or ZIP hash')
        if screens == JEJU_SCREENS:
            expected = {name for _, suite, name in LEGACY_SCREENS + JEJU_SCREENS if suite == kind}
            captures = run.get('captures')
            if (run.get('head_sha') != sha or run.get('conclusion') != 'success'
                    or not isinstance(captures, dict) or set(captures) != expected
                    or not all(valid_digest(value) for value in captures.values())):
                raise ValueError(f'Incomplete or stale {kind} capture evidence')
            originals.update(captures[name] for _, suite, name in LEGACY_SCREENS if suite == kind)
        elif set(run) != {'run_id', 'sha256'}:
            raise ValueError('Cannot mix historical and Jeju QA evidence')
    for entry, (_, kind, source) in zip(files[2:], screens):
        run = runs[kind]
        prefix = f"Real Android {kind} run {run['run_id']}; {source}; original_png_sha256="
        note = entry.get('source')
        if not isinstance(note, str) or not note.startswith(prefix):
            raise ValueError(f'Incorrect source for {entry["name"]}')
        digest = note[len(prefix):]
        if (not valid_digest(digest) or digest in originals
                or (screens == JEJU_SCREENS and digest != run['captures'][source])):
            raise ValueError(f'Invalid or repeated capture hash for {source}')
        originals.add(digest)
    return screens


def inspect_png(p: Path):
    blob = p.read_bytes()
    if len(blob) < 64 or len(blob) > (1024 * 1024 if p.name == 'store-icon-512.png' else 15 * 1024 * 1024):
        raise ValueError(f'Image file size invalid: {p.name}')
    if not blob.startswith(b'\x89PNG\r\n\x1a\n') or blob[12:16] != b'IHDR':
        raise ValueError(f'{p.name}: not a PNG')
    width, height, depth, color = struct.unpack('>IIBB', blob[16:26])
    if depth != 8:
        raise ValueError(f'{p.name}: 8-bit PNG required')
    return blob, (width, height), color


def validate_assets(directory: Path):
    manifest = json.loads((directory / 'manifest.json').read_text(encoding='utf-8'))
    expected = specs(check_manifest(manifest))
    if directory.resolve() == BASE.resolve() and manifest['source_main_sha'] == '0' * 40:
        raise ValueError('Renderer test fixtures cannot replace registered store images')
    if {path.name for path in directory.glob('*.png')} != set(expected):
        raise ValueError('Missing or unexpected additional screenshot files')
    result = {}
    for entry in manifest['files']:
        name = entry['name']
        raw, size, color = inspect_png(directory / name)
        if (size, color) != expected[name] or entry.get('pixels') != list(size) or (
                entry.get('mode') != ('RGBA' if color == 6 else 'RGB')):
            raise ValueError(f'Unexpected dimensions or channel format: {name}')
        digest = hashlib.sha256(raw).hexdigest()
        if digest != entry.get('sha256') or len(raw) != entry.get('size_bytes'):
            raise ValueError(f'Asset manifest hash/size mismatch: {name}')
        result[name] = {'sha256': digest, 'data': raw}
    if len({image['sha256'] for image in result.values()}) != len(expected):
        raise ValueError('Duplicate listing image')
    return result


def main() -> int:
    try:
        validate_assets(BASE)
    except (ValueError, OSError, KeyError) as error:
        print(str(error), file=sys.stderr)
        return 1
    print('TripCanvas ko-KR: 10 store images validated.')
    return 0

if __name__ == '__main__':
    sys.exit(main())
