# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
import hashlib
import importlib.util
import tempfile
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location(
    'check_app_drift', Path(__file__).resolve().parents[1] / 'scripts/check_app_drift.py')
drift = importlib.util.module_from_spec(spec)
spec.loader.exec_module(drift)


class AppDriftTest(unittest.TestCase):
    def test_mixed_line_endings_require_a_reviewed_normalized_digest(self):
        original = b'first\r\nsecond\nthird\r\n'
        expected = hashlib.sha256(original).hexdigest()
        normalized = hashlib.sha256(original.replace(b'\r\n', b'\n')).hexdigest()
        for candidate in (original, b'first\nsecond\nthird\n', b'first\r\nsecond\r\nthird\r\n'):
            self.assertTrue(drift.matches_source(candidate, expected, normalized))
        self.assertFalse(drift.matches_source(b'first\nchanged\nthird\n', expected, normalized))
        self.assertFalse(drift.matches_source(b'first\nsecond\nthird\n', expected))

    def test_normalized_mapping_still_rejects_missing_and_modified_code(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / 'Decoder.java'
            baseline = b'first\r\nsecond\n'
            provenance = {'files': {'Decoder.java': {
                'source_path': 'Decoder.java',
                'source_sha256': hashlib.sha256(baseline).hexdigest(),
                'source_normalized_sha256': hashlib.sha256(baseline.replace(b'\r\n', b'\n')).hexdigest()}}}
            source.write_bytes(b'first\nsecond\n')
            self.assertEqual((1, []), drift.check(root, provenance))
            source.write_bytes(b'first\nchanged\n')
            self.assertEqual((1, ['Decoder.java']), drift.check(root, provenance))
            source.unlink()
            self.assertEqual((1, ['Decoder.java']), drift.check(root, provenance))

    def test_line_endings_do_not_hide_real_changes(self):
        for baseline in (b'first\nsecond\n', b'first\r\nsecond\r\n'):
            expected = hashlib.sha256(baseline).hexdigest()
            self.assertTrue(drift.matches_source(b'first\nsecond\n', expected))
            self.assertTrue(drift.matches_source(b'first\r\nsecond\r\n', expected))
            self.assertFalse(drift.matches_source(b'first\nchanged\n', expected))

    def test_missing_and_modified_sources_require_review(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / 'Decoder.java'
            source.write_bytes(b'original\n')
            provenance = {'files': {'Decoder.java': {
                'source_path': 'Decoder.java',
                'source_sha256': hashlib.sha256(source.read_bytes()).hexdigest()}}}
            self.assertEqual((1, []), drift.check(root, provenance))
            source.write_bytes(b'fixed\n')
            self.assertEqual((1, ['Decoder.java']), drift.check(root, provenance))
            source.unlink()
            self.assertEqual((1, ['Decoder.java']), drift.check(root, provenance))

    def test_invalid_mapping_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            with self.assertRaises(ValueError):
                drift.check(Path(directory), {'files': {'bad': {
                    'source_path': '../outside.java', 'source_sha256': 'unused'}}})
            with self.assertRaises(ValueError):
                drift.check(Path(directory), {'files': {}})

    def test_source_comparison_uses_explicit_paths_and_translation(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            app, standalone = root / 'app', root / 'standalone'
            app.mkdir()
            standalone.mkdir()
            (app / 'A.java').write_bytes(
                b'package com.musicsheets.app.pdf;\r\nclass A {}\r\n')
            (standalone / 'Peer.java').write_bytes(
                b'package io.github.luckolite.interpreter;\nclass A {}\n')
            (app / 'Code.java').write_bytes(b'class Code {}')
            (standalone / 'Code.java').write_bytes(b'class Code { int x; }')
            files = {
                'matched': {'source_path': 'A.java', 'standalone_path': 'Peer.java'},
                'changed': {'source_path': 'Code.java', 'standalone_path': 'Code.java'},
                'missing': {'source_path': 'A.java', 'standalone_path': 'absent.java'},
                'legacy': {'source_path': 'Legacy.java'},
                'unmapped': {'standalone_path': 'Peer.java'},
            }
            self.assertEqual(
                {'same source': 1, 'different source': 1,
                 'missing source': 1, 'no standalone path': 1},
                drift.compare_sources(app, standalone, {'files': files}))
            files['escape'] = {'source_path': 'A.java', 'standalone_path': '../outside.java'}
            with self.assertRaises(ValueError):
                drift.compare_sources(app, standalone, {'files': files})

    def test_generated_template_is_diagnostic_only(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            app, standalone = root / 'app', root / 'standalone'
            historical = 'tools/native-worker/NativePageGuide.java'
            template = 'tools/guide-sources/templates/NativePageGuide.java.in'
            peer = 'Main.java'
            (app / template).parent.mkdir(parents=True)
            (app / template).write_bytes(
                b'  // <guide:geometry-raster>\r\n'
                b'  // <guide:assemble-score>\r\n'
                b'  // <guide:geometry-raster>\r\n')
            standalone.mkdir()
            (standalone / peer).write_bytes(b'class Main {}\n')
            provenance = {'files': {'Main.java': {
                'source_path': historical,
                'source_sha256': hashlib.sha256(b'class NativePageGuide {}\n').hexdigest(),
                'standalone_path': peer,
            }}}
            self.assertEqual((1, [historical]), drift.check(app, provenance))
            self.assertEqual(1, drift.compare_sources(app, standalone, provenance)['missing source'])
            self.assertEqual([(historical, template, [
                'tools/guide-sources/fragments/geometry-raster.java.inc',
                'tools/guide-sources/fragments/assemble-score.java.inc',
            ])], list(drift.generated_source_locations(app, [historical])))
            (app / historical).parent.mkdir(parents=True)
            (app / historical).write_bytes(b'class NativePageGuide {}\n')
            self.assertEqual([], list(drift.generated_source_locations(app, [historical])))
