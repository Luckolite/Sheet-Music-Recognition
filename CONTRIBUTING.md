# Contributing

When [reporting a bug](https://github.com/Luckolite/Sheet-Music-Recognition/issues), include a small reproducer, what you expected, and what happened. For recognition bugs, name the page and measure and give the expected notes or rhythms. Use a synthetic, public-domain, or licensed example and include its source and license. Keep private scores, libraries, logs, and credentials out of public reports.

For a fix, add a regression when practical. Use rules that work across scores and keep formatting changes separate. Describe what you tested on generated examples and on real scores.

Contributions are under Apache-2.0. By submitting material, you confirm you have the rights to contribute it under that license.

## Build from source

Clone the repository and activate a Python 3.10 or 3.11 virtual environment.
With JDK 17+ installed, run:

```sh
python scripts/build_java.py
python -m pip install ".[pdf,audio]"
```

## Share interpreter changes across platforms

When a feature, fix, or optimization applies to Music Sheets, reuse or port
the same portable algorithm for standalone and the shared Android and
Windows implementation. Trace both app and worker callers and review any
new dependencies in the app's decoder source manifest. Keep platform
requirements in the adapters. Document any platform-specific fast path
with measurements and keep the portable behavior aligned.

Compare outputs for the same representative inputs on the affected
runtimes. For hot-path changes, record paired baseline and candidate
timings on Android and Windows before adopting the shared implementation.
Use the source provenance and drift checks below for app and worker ports.

Add `--compare-sources` to the drift check when reviewing a sharing batch.
It counts explicit mappings with the same source after line-ending and Java
namespace normalization, files with different source, missing files, and older
mappings without a standalone path. The source count and the provenance review
count answer different questions. Use the focused output and performance checks
above to qualify changes in either count.

## Run the checks

While iterating, select exact Java test class names with repeatable `--test`
arguments. For example, run `python scripts/test_java.py --test ShortFinalStaffTest`.
Build the Java sources again after changing production Java code. Run the full
checks below before publishing a change.

```sh
python scripts/test_java.py --jobs 4
python -m unittest discover -s tests
python scripts/smoke_test.py
python scripts/verify_package.py
```

`--jobs 4` runs the Java tests across four isolated JVMs with 512 MiB heaps
by default. Logs and results are saved under `build/test-parallel`. Omit
`--jobs` to run the suite serially.

For changes to the pickup-measure caller, also run this after building the JAR. Use a fresh output directory each time.

```sh
python scripts/check_pickup_ingress.py --public . --classpath src/sheet_music_recognition/interpreter.jar --out build/pickup-ingress
```

## Code style

Use Google Java Format 1.24.0 in AOSP mode. To preserve existing imports and literals:

```sh
java -jar google-java-format-1.24.0-all-deps.jar --aosp --skip-sorting-imports --skip-removing-unused-imports --skip-reflowing-long-strings --skip-javadoc-formatting --replace FILE.java
```

## Maintainers

Full GitHub releases and their PyPI packages use the same three-part version. Before tagging, check the exact version on PyPI, including yanked files. A yanked wheel still reserves its filename.
For a PyPI-only update, append a fourth component to the latest full release,
for example `0.1.5.1` after `v0.1.5`, and increment it for later updates on
that release. Update both package and runtime versions before dispatching the
PyPI workflow. Use the new three-part version when publishing the next full
release.

When porting changes from the app, run `python scripts/check_app_drift.py --app <active-app-worktree>` and review helpers, adapters, and assets outside the mapped files. See [source provenance](docs/source-provenance.md). Keep weight hashes, lineage, and evaluation in sync; publish new weights with a new release. To check the Android and native pickup callers, add `--app <app-worktree>` to the pickup check and use the matching core classpath. This checks source calls, without running Android or the packaged worker.

Use `--compare-sources` to locate the templates and phase fragments for retired native guide paths. Review the matching Android and Windows template entry points and put portable changes in shared Java or phase fragments. The historical paths and recorded digests remain the basis of the drift check.
