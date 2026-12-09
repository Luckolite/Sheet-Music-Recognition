# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
"""Original fake ORT fault controls; no runtime, trained models or source images."""
import importlib.util
import json
from pathlib import Path
import re
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location('lifecycle_build_java', ROOT / 'scripts/build_java.py')
build_java = importlib.util.module_from_spec(spec)
spec.loader.exec_module(build_java)


def fault_instrumented_copies(raw, raw_calls):
    """Replace only verification IO and dictionary IO in an isolated test copy."""
    text = raw.decode('utf-8')
    calls = raw_calls.decode('utf-8')
    verifiers = list(re.finditer(
        r'^    static String verify\(String path, Set<String> allowed\) throws Exception \{\r?\n'
        r'(?P<body>.*?)^    }\r?$', calls, re.M | re.S))
    if len(verifiers) != 1:
        raise AssertionError('Checksum verifier boundary must be unique')
    original_verify = verifiers[0].group('body')
    if 'Unrecognized OCR artifact checksum' not in original_verify:
        raise AssertionError('Only the known verifier body may be replaced')
    newline = '\r\n' if original_verify.endswith('\r\n') else '\n'
    verify_hook = '        return ai.onnxruntime.FakeOrt.verify(path, allowed);' + newline
    dictionary = re.compile(
        r'^    static List<String> readDictionary\(String path\) throws java\.io\.IOException \{\s*'
        r'return List\.copyOf\((?P<io>java\.nio\.file\.Files\.readAllLines\(\s*'
        r'new java\.io\.File\(path\)\.toPath\(\),\s*'
        r'java\.nio\.charset\.StandardCharsets\.UTF_8\))\);', re.M)
    matches = list(dictionary.finditer(calls))
    if len(matches) != 1:
        raise AssertionError('Only one dictionary IO expression may be replaced')
    original_dictionary = matches[0].group('io')
    dictionary_hook = ('ai.onnxruntime.FakeOrt.readDictionary(path, '
                       'java.nio.charset.StandardCharsets.UTF_8)')
    load = 'System.load(library);'
    load_hook = 'ai.onnxruntime.FakeOrt.events.add("load:" + library);'
    if text.count(load) != 1:
        raise AssertionError('Native library loading must have one entry point')
    instrumented = text.replace(load, load_hook, 1)
    instrumented_calls = (calls.replace(original_verify, verify_hook, 1)
                          .replace(original_dictionary, dictionary_hook, 1))
    restored = instrumented.replace(load_hook, load, 1)
    restored_calls = (instrumented_calls.replace(verify_hook, original_verify, 1)
                      .replace(dictionary_hook, original_dictionary, 1))
    if restored.encode('utf-8') != raw or restored_calls.encode('utf-8') != raw_calls:
        raise AssertionError('Reversing the test hooks must restore both exact source files')
    return instrumented.encode('utf-8'), instrumented_calls.encode('utf-8')


class OnnxOcrLifecycleTest(unittest.TestCase):
    def test_constructor_and_close_preserve_ownership_and_primary_failure(self):
        binding = ROOT / 'optional/ocr/java/io/github/luckolite/interpreter/OnnxOcrInference.java'
        calls = binding.with_name('OnnxOcrSessionCalls.java')
        raw = binding.read_bytes()
        raw_calls = calls.read_bytes()
        instrumented, instrumented_calls = fault_instrumented_copies(raw, raw_calls)
        fixtures = sorted((ROOT / 'tests/fixtures/ocr_lifecycle/java').rglob('*.java'))
        self.assertEqual(8, len(fixtures))
        with tempfile.TemporaryDirectory(prefix='ocr lifecycle ') as folder:
            work = Path(folder)
            source = work / 'source/io/github/luckolite/interpreter/OnnxOcrInference.java'
            source.parent.mkdir(parents=True)
            source.write_bytes(instrumented)
            source_calls = source.with_name(calls.name)
            source_calls.write_bytes(instrumented_calls)
            packing = ROOT / 'java/src/main/java/io/github/luckolite/interpreter/OcrRasterPacking.java'
            classes = work / 'classes'
            classes.mkdir()
            arguments = ['--release', '17', '-encoding', 'UTF-8', '-d', str(classes),
                         str(source), str(source_calls), str(packing), *map(str, fixtures)]
            argument_file = work / 'javac arguments.txt'
            argument_file.write_text('\n'.join(json.dumps(arg.replace('\\', '/')) for arg in arguments) + '\n', encoding='utf-8')
            compiled = subprocess.run([build_java.jdk_tool('javac'), '-J-XX:ActiveProcessorCount=1',
                                       '-J-Xmx128m', '@' + str(argument_file)],
                                      text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=60)
            self.assertEqual(0, compiled.returncode, compiled.stdout)
            result_file = work / 'result.json'
            executed = subprocess.run([build_java.jdk_tool('java'), '-XX:ActiveProcessorCount=1', '-Xmx96m',
                                       '-cp', str(classes), 'io.github.luckolite.interpreter.LifecycleFaultControls',
                                       'repaired', str(result_file)],
                                      text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=60)
            self.assertEqual(0, executed.returncode, executed.stdout)
            result = json.loads(result_file.read_text(encoding='utf-8'))
            self.assertEqual('PASS', result['status'])
            self.assertEqual(33, result['criteria'])
            self.assertEqual(33, result['criterionPasses'])
            self.assertEqual(0, result['criterionFailures'])
            self.assertTrue(result['allExpected'])
            for row in result['rows']:
                with self.subTest(case=row['name']):
                    self.assertEqual('PASS', row['criteria'], row)
                    self.assertTrue(row['expectedResult'], row)
            fused = subprocess.run(
                [build_java.jdk_tool('java'), '-XX:ActiveProcessorCount=1', '-Xmx96m',
                 '-cp', str(classes), 'io.github.luckolite.interpreter.FusedDetectorLifecycleControls',
                 str(work)],
                text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=60)
            self.assertEqual(0, fused.returncode, fused.stdout)
            self.assertIn('FUSED_LIFECYCLE_PASS cases=5', fused.stdout)
            windows = subprocess.run(
                [build_java.jdk_tool('java'), '-XX:ActiveProcessorCount=1', '-Xmx96m',
                 '-cp', str(classes), 'io.github.luckolite.interpreter.FusedDetectorLifecycleControls',
                 str(work), 'windows'],
                text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=60)
            self.assertEqual(0, windows.returncode, windows.stdout)
            self.assertIn('WINDOWS_FUSED_LIFECYCLE_PASS cases=4', windows.stdout)
        self.assertEqual(raw, binding.read_bytes(), 'Fault hooks must never alter the optional binding')
        self.assertEqual(raw_calls, calls.read_bytes(), 'Fault hooks must never alter the shared calls')


if __name__ == '__main__':
    unittest.main()
