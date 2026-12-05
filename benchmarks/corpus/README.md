# Score Reader evaluation corpus v1

The [original four synthetic exercises](../heldout/README.md) serve as a smoke
test. The [full-page piano benchmark](../complex/README.md) adds dense chords
and independent voices across three systems per page. The real-score corpus
below measures recognition on independently published scores and real
captures. The sample was frozen before running any engine.

[See the current 30-page report](BASELINE.md#latest-regression-results) for per-page note counts, precision and recall, exact-note, pitch and rhythm F1, and median and p90 timings. The [reproduction guide](BASELINE.md#reproduce-the-measured-suites) identifies the exact four suites measured in this run.

| Input | Count | Coverage |
| --- | ---: | --- |
| Engraved string parts | 12 pages from 12 works | Three each for first violin, second violin, viola and cello |
| Phone photos of printed string parts | 12 photos of six pages | Six flat captures and one paired angle, curve, shadow, curve-and-shadow or music-stand capture per page |
| Historical piano scans | 12 grand-staff systems from 12 works | One system per score from the official OLiMPiC scanned test split |

The string pages and photos come from [Greg Clarke's Sheet Music Scanner test
set](https://huggingface.co/datasets/gregology/sheet-music-scanner-eval) (CC BY
4.0). The piano systems come from [OLiMPiC](https://github.com/ufal/olimpic-icdar24)
(CC BY-SA 4.0), based on [OpenScore Lieder](https://github.com/OpenScore/Lieder).
The frozen manifest records the source revision, selection seed, original file
paths and SHA-256 of every image and reference. The runner reads the unmodified
source files. A system is a single row of music and its timing should be compared
only with other systems. The sample has narrow genre coverage and training-set
overlap has not been audited. Report the three source populations individually.

## Reproduce the corpus and run it

Download the [official OLiMPiC scanned
archive](https://github.com/ufal/olimpic-icdar24/releases/download/datasets/olimpic-1.0-scanned.2024-02-12.tar.gz).
Run these commands from the repository root with Score Reader installed and
with fresh output directories.

```sh
python benchmarks/corpus/prepare.py build/corpus olimpic-1.0-scanned.2024-02-12.tar.gz
python benchmarks/corpus/run.py build/corpus/manifest.json build/score-reader --threads 2 --source-revision REV --warmup benchmarks/heldout/clean-melody.png
```

Compare the generated manifest with the committed manifest. The runner checks
every input and reference against it. It records a run receipt, keeps the
exported MusicXML and writes one metrics file per input plus a combined result
with the totals.

The same scorer accepts an independent engine's unedited MusicXML or compressed
MXL. Export each result as `CASE_ID.musicxml` or `CASE_ID.mxl` directly inside
the predictions directory. Leave missing exports absent.

```sh
python benchmarks/corpus/run.py build/corpus/manifest.json build/comparison --predictions build/other-engine --label "Engine and version"
```

## Matched piano comparison

A second frozen manifest selects 12 distinct works from [Sheetly's published
OLiMPiC comparison](https://github.com/officalsheetly/omr-benchmark/tree/7890bd8028f5e82cad0566d4ba5dca8b5c670aeb/olimpic60).
These are all first systems, so they may show clef, key and time signatures
that interior systems omit. Images and ground truth come from the official
OLiMPiC release with the same sample IDs. Sheetly supplied both the Sheetly
and Audiveris 5.11.0 exports. The comparison preparation command downloads
those original exports and records their hashes or missing status. Published
exports permit an accuracy comparison. Local timing applies to Score Reader only.

```sh
python benchmarks/corpus/prepare_comparison.py build/matched olimpic-1.0-scanned.2024-02-12.tar.gz
python benchmarks/corpus/run.py build/matched/corpus/manifest.json build/matched-score-reader --threads 2 --source-revision REV --warmup benchmarks/heldout/clean-melody.png
python benchmarks/corpus/run.py build/matched/corpus/manifest.json build/matched-sheetly --predictions build/matched/sheetly --label Sheetly
python benchmarks/corpus/run.py build/matched/corpus/manifest.json build/matched-audiveris --predictions build/matched/audiveris --label "Audiveris 5.11.0"
```

## Independent piano holdout

The holdout selects 12 first systems and 12 interior systems from 24 distinct
OLiMPiC test works outside both existing benchmarks. Selection uses sample IDs
and a fixed seed. Use these systems to check whether fixes generalize after
development and keep the two cohorts separate when reporting results.

```sh
python benchmarks/corpus/prepare_piano_holdout.py build/piano-holdout olimpic-1.0-scanned.2024-02-12.tar.gz
python benchmarks/corpus/run.py build/piano-holdout/manifest.json build/piano-holdout-results --threads 2 --source-revision REV
```

Compare the generated manifest with the [frozen holdout](piano-holdout-manifest.json).

Once you inspect holdout cases to develop a fix, keep their scores for
regression checks and use a fresh set of works to measure generalization.
Freeze the seed, excluded manifests and new manifest before inspecting the
new scores. To reproduce the second 24-work selection:

```sh
python benchmarks/corpus/prepare_piano_holdout.py build/piano-blind-v2 olimpic-1.0-scanned.2024-02-12.tar.gz --seed score-reader-piano-holdout-v2 --exclude-manifest benchmarks/corpus/piano-holdout-manifest.json --expected-manifest benchmarks/corpus/piano-holdout-v2-manifest.json
```

## Comparing decoder revisions

Compare two corpus reports to check aggregate scores and individual cases.
The comparison requires matching manifest, runner and scorer hashes and the
same case IDs. It records the evaluated builds, any changed MusicXML hashes,
lost exports, reduced exact-note scores and runtime differences.

```sh
python benchmarks/corpus/compare_runs.py build/baseline/results.json build/candidate/results.json --output build/paired.json --require-matched-runtime --fail-on-regression
```

Use the runtime flag for controlled decoder comparisons. External predictions
can omit it and report which runtime details were unavailable. Use the same
runtime configuration and run both builds sequentially on the same host when
comparing latency. Omit the regression flag for a report without a regression
exit status.

## Reading the scores

Exact-note F1 requires matching physical staff order, measure ordinal, onset,
pitch and duration, with one-to-one matching. One piano part with two staves
and two consecutive one-staff parts use the same staff slots. Musical part
grouping is outside this metric. Pitch-at-onset and rhythm-at-onset scores
omit duration and pitch, respectively. An incorrect barline or staff assignment
can reduce many exact matches. The scorer counts the missed and extra notes
from substitutions separately. Empty or failed exports count as zero matches
with their reference notes still in the denominator. The report includes
micro F1 (pool notes across inputs), macro F1 (average the input scores),
precision, recall and export coverage. The camera comparison pairs each flat
image with a harder capture of the same printed sheet.

The note scores cover written pitched notes with durations in MusicXML.
For notation beyond the note scores, use the authors' [MusicDiff
OMR-NED](https://github.com/gregchapman-dev/musicdiff) implementation. The
runner reads the same exported scores and verifies them against the note
results. It omits grace-note playback percentages from both parser inputs
because Music21 rejects fractional values. Raw exports retain them. OMR-NED
is a normalized edit distance, with 0 for identical
notation. The report averages it across inputs and assigns 1.0 to missing
or unscorable outputs. Playback accuracy requires a separate evaluation.
Install MusicDiff in a separate environment to preserve the recognition
runtime's dependency versions.

```sh
python -m pip install musicdiff==5.2
python benchmarks/corpus/notation.py build/corpus/manifest.json build/score-reader/results.json build/score-reader build/score-reader/notation.json
```

Recognition timing ends when the interpreter returns its document. The second
timer ends at MusicXML export. Startup and optional warmup are recorded
separately. Run with `--repeats 3` or more on an idle host for latency
comparisons, using the same JVM and thread settings for both runs. Each input
contributes its median and the results report the median and p90 across inputs.
Use `--case CASE_ID` to repeat only selected inputs. A one-pass run taken during
other builds is accuracy evidence and gives exploratory timing only.

## Second independent piano split

The [second piano manifest](piano-holdout-v2-manifest.json) selects 24 more
works, with 12 first and 12 interior systems. The fixed seed and earlier
manifest prevent overlap with all prior cohorts.

```sh
python benchmarks/corpus/prepare_piano_holdout.py build/piano-holdout-v2 olimpic-1.0-scanned.2024-02-12.tar.gz --seed score-reader-piano-holdout-v2 --exclude-manifest benchmarks/corpus/piano-holdout-manifest.json --expected-manifest benchmarks/corpus/piano-holdout-v2-manifest.json
python benchmarks/corpus/run.py build/piano-holdout-v2/manifest.json build/piano-holdout-v2-results --threads 2 --source-revision REV --warmup benchmarks/heldout/clean-melody.png
```

The expected manifest option verifies the selection and hashes, then writes the
exact frozen bytes across platforms.

In one frozen case, `holdout-5656522-p1-s1`, a separate printed soloist staff
is outside the piano reference. The published scores retain the original
staff-ordinal comparison for that case.

## Historical piano full pages

The [frozen historical manifest](polish-historical-manifest.json) selects 12
full pages from the Polish Historical-Scan OMR Benchmark, with four pages from
each of three note-count bands. The selection checks distinct images and
references because the source table lacks work identifiers. The scans and
reference transcriptions come directly from the dataset.
[Dataset and usage terms](https://huggingface.co/datasets/btrkeks/polish-scores) ·
[Upstream PRAIG dataset](https://huggingface.co/datasets/PRAIG/polish-scores) ·
[Transcoda paper](https://arxiv.org/abs/2605.10835)

Download the [pinned Parquet archive](https://huggingface.co/datasets/btrkeks/polish-scores/resolve/55428225335e21c0e4d77a58b32dbb2b58e25954/data/train-00000-of-00001.parquet).
The preparation command verifies the archive and every selected image and score
against the manifest.

```sh
python -m pip install pyarrow==19.0.1
python benchmarks/corpus/prepare_historical_piano.py build/polish-historical train-00000-of-00001.parquet
python benchmarks/corpus/run.py build/polish-historical/manifest.json build/polish-results --threads 2 --source-revision REV --warmup benchmarks/heldout/clean-melody.png
```
