# Sheet-Music-Recognition — Optical Music Recognition

Convert sheet-music images and scanned PDFs to **MusicXML, MIDI, JSON, MP3 and engraved PDF**
with offline optical music recognition (OMR). Sheet-Music-Recognition includes downloadable
model weights, a Java decoder and a Python API and command-line tool, available
as **`score-reader`** (PyPI package and command) and **`score_reader`** (Python import).

[![Build and test](https://github.com/Luckolite/Sheet-Music-Recognition/actions/workflows/ci.yml/badge.svg)](https://github.com/Luckolite/Sheet-Music-Recognition/actions/workflows/ci.yml)
[![License: Apache-2.0](https://img.shields.io/badge/license-Apache--2.0-blue)](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/LICENSE)

[Quick start](#install--use) · [Review demo](https://github.com/Luckolite/Sheet-Music-Recognition/tree/main/examples/review) · [Benchmarks](#benchmarks) · [Documentation](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/README.md) · [Python / Java API](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/integration.md) · [Downloads](https://github.com/Luckolite/Sheet-Music-Recognition/releases)

**Code and weights are Apache-2.0 licensed, including commercial and closed-source use.**
You don't need to publish your own code. [License and notice requirements](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/licensing.md).

## What it supports
- Printed staff notation for piano, violin, ensembles, and independently barred staves.
- Notes, chords, rests, clefs, accidentals, ties, slurs, grace notes, dynamics, repeats and endings, changes in key, meter, and tempo.
- MIDI and synthesized MP3 previews can follow recognized ritardandos, fermatas, tremolos, and piano pedal brackets. [Playback](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/expressive-performance.md)
- Six- and seven-string guitar tabs with tuning headers, written rhythms including triplets, and effects such as hammer-ons, pull-offs, slides, bends, and vibrato. When rhythm is missing, the reader estimates it. [Tab details](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/guitar-tabs.md) · [Guitar effects](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/tab-gestures.md)
- MusicXML export reconstructs an editable concert-pitch score and leaves out the original page layout and tab placement. JSON includes note events and page geometry. [Export formats](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/integration.md)

## Install & Use

### 📱 Android Demo

Import a PDF or image, then generate a play-along track. Download on [Google Play](https://play.google.com/store/apps/details?id=com.musicsheets)

### 🐍 Python/Java Usage

Requires **Python 3.10 or 3.11** and **Java 17+** on your PATH (or via `JAVA_HOME`).

```sh
python -m pip install "score-reader[pdf,audio]"
```

### Read a score

```sh
# Image to MusicXML and MIDI
score-reader score.png -o score.json --musicxml score.musicxml --midi score.mid

# PDF to an audio preview
score-reader score.pdf -o score.json --mp3 score.mp3
```

| Input image | Recognized score |
| --- | --- |
| ![Original two-measure scale](https://raw.githubusercontent.com/Luckolite/Sheet-Music-Recognition/main/examples/scale.png) | ![Engraved MusicXML from the conversion](https://raw.githubusercontent.com/Luckolite/Sheet-Music-Recognition/main/examples/review/scale-rendered.png) |
[Listen to preview](https://raw.githubusercontent.com/Luckolite/Sheet-Music-Recognition/main/examples/review/scale.mp3) · [Inspect notes](https://github.com/Luckolite/Sheet-Music-Recognition/tree/main/examples/review) · [Download MusicXML](https://raw.githubusercontent.com/Luckolite/Sheet-Music-Recognition/main/examples/review/scale.musicxml)

Processing runs locally. Run `score-reader --help` for all options. 

| Option | What it sets |
| --- | --- |
| `-o score.json` or `--output score.json` | Where to write the recognition JSON |
| `--musicxml score.musicxml` | Export the recognized score as MusicXML |
| `--midi score.mid` | Export the recognized notes as MIDI |
| `--mp3 score.mp3` | Export a synthesized preview. The `audio` extra supplies the required FFmpeg |
| `--pages 1,3` | PDF pages to read |
| `--bpm 90` | Initial quarter-note tempo (default 120 BPM) |
| `--instrument violin` | Resolve printed open-string harmonics using standard violin tuning |

[API and output details](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/integration.md) · [Standalone JAR and model downloads](https://github.com/Luckolite/Sheet-Music-Recognition/releases)

## Benchmarks

December 8, 2026. **30/30 MusicXML exports** on Windows CPU. Durations are wall-clock medians per page.

| Suite | Pages | Exact-note F1 | Recognition | Through export |
| --- | ---: | ---: | ---: | ---: |
| All measured pages | 30 | 79% | 2m 3s | 2m 3s |
| [Historical piano, all full pages](benchmarks/corpus/BASELINE.md#latest-regression-results) | 12 | 69% | 2m 13s | 2m 13s |
| [Historical piano, dense](benchmarks/corpus/BASELINE.md#latest-regression-results) | 4 | 72% | 2m 23s | 2m 23s |
| [Flat phone photos](benchmarks/corpus/BASELINE.md#latest-regression-results) | 6 | 97% | 2m 23s | 2m 23s |
| [Challenging phone photos](benchmarks/corpus/BASELINE.md#latest-regression-results) | 6 | 99% | 1m 55s | 1m 55s |
| [Tilted photos (subset)](benchmarks/corpus/BASELINE.md#latest-regression-results) | 2 | 100% | 1m 47s | 1m 47s |
| [Original multi-system piano](benchmarks/complex/README.md) | 2 | 100% | 50s | 50s |
| [Four-page smoke fixture](benchmarks/heldout/README.md) | 4 | 100% | 7s | 7s |

The [full benchmark report](benchmarks/corpus/BASELINE.md) includes scores and timings for each measured page, note counts, the pinned runtime, and reproduction instructions.

## Integration and model

Use `Interpreter` and `write_musicxml` from Python, or `SheetInterpreter.analyze()`
from Java. See [API examples and output format](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/integration.md).
An optional [native Java decoding service](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/native-decoder.md) supports
bounded, source-matched geometry and analysis requests from local workers.
The Python reader runs bundled-model OCR automatically on images and scanned PDFs.
The separate [shared Java OCR pipeline](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/portable-ocr.md) and optional ONNX
binding remain available for cross-platform evaluation. The optional
[desktop ONNX segmentation adapter](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/portable-segmentation.md) uses the pinned
v3 conversion without changing the default Python model.

The bundled v4 model comes from our own synthetic training lineage, without pretrained
weights or commercial score scans. See the [model card](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/models/MODEL_CARD.md), [evaluation](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/models/evaluation.json),
[training guide](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/training/README.md) and [source origins](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/source-provenance.md).

See the [contributor guide](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/CONTRIBUTING.md) for source builds, tests, and bug reports.

## Optional engraved PDF Preview

The `[sheet]` extra uses bundled LilyPond to engrave an image, scanned PDF,
or existing MusicXML as a PDF. The first export runs offline after installation.
This feature is available in source builds with a matching runtime wheel.
See the [runtime wheel build instructions](packaging/lilypond/README.md).

```sh
python -m pip install --find-links wheelhouse ".[audio,pdf,sheet]"
score-reader sheet.png --sheet-pdf sheet.pdf --layout single-staff
score-reader score.musicxml --sheet-pdf score.pdf --layout guitar
```

| Layout | What it does |
| --- | --- |
| `original` (default) | Preserves the MusicXML parts, staves, and voices. LilyPond engraves new spacing and page breaks. |
| `guitar` | Engraves pitched music in standard six-string guitar tab with automatic string and fret placement. |
| `single-staff` | Combines parts with matching measure numbers and matching divisions, key, meter, and transposition changes at the same score positions. Keeps separate voices. |

Layout changes apply only to the engraved PDF. The separate `[pdf]` extra
enables scanned PDF input. Runtime wheels target Windows x86-64,
Linux x86-64 with glibc 2.28 or newer, and macOS on Intel and Apple Silicon.
LilyPond and its bundled components retain their own licenses.

