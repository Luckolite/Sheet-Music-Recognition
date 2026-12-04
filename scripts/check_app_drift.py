#!/usr/bin/env python3
# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
"""Flag app source changes since the last reviewed standalone extraction.

Read-only: this never copies private app files or updates provenance hashes.
It checks mapped source files, not semantic parity or newly introduced helpers.
"""
import argparse
import hashlib
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
GUIDE_SOURCE_ROOT = 'tools/guide-sources'
GENERATED_APP_TEMPLATES = {
    'tools/native-worker/NativeMusicalOcr.java': 'NativeMusicalOcr.java.in',
    'tools/native-worker/NativePageGuide.java': 'NativePageGuide.java.in',
}
GUIDE_MARKER = re.compile(rb'(?m)^[ \t]*// <guide:([a-z-]+)>\r?$')


def matches_source(data, expected, normalized_expected=None):
    # The original extraction recorded a mix of LF and CRLF source files.
    # Accept either checkout convention while preserving every other byte.
    lf = data.replace(b'\r\n', b'\n')
    return (expected in {hashlib.sha256(value).hexdigest()
                         for value in (data, lf, lf.replace(b'\n', b'\r\n'))}
            or normalized_expected is not None
            and hashlib.sha256(lf).hexdigest() == normalized_expected)


def check(app, provenance):
    app = app.resolve()
    changed = []
    checked = 0
    for name, entry in provenance['files'].items():
        if 'source_path' not in entry:
            continue
        checked += 1
        source = (app / entry['source_path']).resolve()
        if not source.is_relative_to(app):
            raise ValueError('Source mapping escapes the app root: ' + name)
        if not source.is_file() or not matches_source(source.read_bytes(), entry['source_sha256'],
                                                     entry.get('source_normalized_sha256')):
            changed.append(entry['source_path'])
    if not checked:
        raise ValueError('No mapped sources to check')
    return checked, changed


def compare_sources(app, standalone, provenance):
    """Count literal source correspondence among explicit app/standalone mappings."""
    counts = {
        'same source': 0,
        'different source': 0,
        'missing source': 0,
        'no standalone path': 0,
    }
    app, standalone = app.resolve(), standalone.resolve()
    for name, entry in provenance['files'].items():
        if 'source_path' not in entry:
            continue
        if 'standalone_path' not in entry:
            counts['no standalone path'] += 1
            continue
        source = (app / entry['source_path']).resolve()
        peer = (standalone / entry['standalone_path']).resolve()
        if not source.is_relative_to(app) or not peer.is_relative_to(standalone):
            raise ValueError('Source mapping escapes its checkout: ' + name)
        if not source.is_file() or not peer.is_file():
            counts['missing source'] += 1
            continue
        original = source.read_bytes().replace(b'\r\n', b'\n')
        candidate = peer.read_bytes().replace(b'\r\n', b'\n')
        if source.suffix == peer.suffix == '.java':
            candidate = re.sub(
                rb'(?<![\w$.])io\.github\.luckolite\.interpreter(?![\w$])',
                b'com.musicsheets.app.pdf', candidate)
        status = 'same source' if original == candidate else 'different source'
        counts[status] += 1
    return counts


def generated_source_locations(app, changed):
    """Locate inputs for retired native paths without applying them to provenance."""
    app = app.resolve()
    for historical in changed:
        name = GENERATED_APP_TEMPLATES.get(historical)
        if name is None or (app / historical).is_file():
            continue
        template_path = f'{GUIDE_SOURCE_ROOT}/templates/{name}'
        template = (app / template_path).resolve()
        if not template.is_relative_to(app) or not template.is_file():
            continue
        try:
            phases = GUIDE_MARKER.findall(template.read_bytes())
        except OSError:
            continue  # Optional locations must not change the provenance verdict.
        fragments = [
            f'{GUIDE_SOURCE_ROOT}/fragments/{phase.decode("ascii")}.java.inc'
            for phase in dict.fromkeys(phases)
        ]
        yield historical, template_path, fragments


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--app', required=True, type=Path, help='Active Music Sheets app worktree')
    parser.add_argument('--compare-sources', action='store_true',
                        help='Also compare mapped source bodies after Java namespace translation')
    args = parser.parse_args()
    provenance = json.loads((ROOT / 'docs/source-provenance.json').read_text(encoding='utf-8'))
    checked, changed = check(args.app, provenance)
    if args.compare_sources:
        counts = compare_sources(args.app, ROOT, provenance)
        print('Source comparison after line-ending and Java namespace normalization')
        for status, count in counts.items():
            print(f'  {count} {status}')
        print(f'  {len(changed)} of {checked} app files need provenance review.')
        for historical, template, fragments in generated_source_locations(args.app, changed):
            print(f'Generated inputs for {historical} (provenance review still required):')
            print(f'  Template: {template}')
            print(f'  Generator: {GUIDE_SOURCE_ROOT}/GenerateGuideSources.java')
            for fragment in fragments:
                print(f'  Fragment: {fragment}')
    if changed:
        print('Review and port these app changes before completing the interpreter fix:')
        for path in changed:
            print('  ' + path)
        return 1
    print(f'All {checked} mapped app sources match their reviewed provenance.')
    print('Also review new helpers, adapters, training code and model assets when applicable.')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
