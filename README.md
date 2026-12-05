# Sheet-Music-Recognition — Optical Music Recognition

Convert sheet-music images and scanned PDFs to **MusicXML, MIDI, JSON, MP3 and engraved PDF**
with offline optical music recognition (OMR). Sheet-Music-Recognition includes downloadable
model weights, a Java decoder and a Python API and command-line tool, available
as **`score-reader`** (PyPI package and command) and **`score_reader`** (Python import).

[![Build and test](https://github.com/Luckolite/Sheet-Music-Recognition/actions/workflows/ci.yml/badge.svg)](https://github.com/Luckolite/Sheet-Music-Recognition/actions/workflows/ci.yml)
[![License: Apache-2.0](https://img.shields.io/badge/license-Apache--2.0-blue)](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/LICENSE)

[Quick start](#install--use) · [Review demo](https://github.com/Luckolite/Sheet-Music-Recognition/tree/main/examples/review) · [Benchmarks](#benchmarks) · [Documentation](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/README.md) · [Python / Java API](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/integration.md) · [Downloads](https://github.com/Luckolite/Sheet-Music-Recognition/releases)

**Code and weights are Apache-2.0 licensed, including commercial and closed-source use.**
You do not need to publish your own code. Follow the [license and notice requirements](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/licensing.md).

### 📱 Android Demo

Import a PDF or image, then generate a play-along track. Download on [Google Play](https://play.google.com/store/apps/details?id=com.musicsheets)

| Input image | Recognized score |
| --- | --- |
| ![Original two-measure scale](https://raw.githubusercontent.com/Luckolite/Sheet-Music-Recognition/main/examples/scale.png) | ![Engraved MusicXML from the conversion](https://raw.githubusercontent.com/Luckolite/Sheet-Music-Recognition/main/examples/review/scale-rendered.png) |

[Listen to the preview](https://raw.githubusercontent.com/Luckolite/Sheet-Music-Recognition/main/examples/review/scale.mp3) · [Inspect detected notes](https://github.com/Luckolite/Sheet-Music-Recognition/tree/main/examples/review) · [Download MusicXML](https://raw.githubusercontent.com/Luckolite/Sheet-Music-Recognition/main/examples/review/scale.musicxml)

## Install & Use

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

Processing runs locally. Recognition writes JSON when you supply `--output`. Add `--musicxml`,
`--midi`, or `--mp3` for the exports you need. MP3 uses a synthesized tone
and requires FFmpeg, which the `audio` extra supplies.

| Option | What it sets |
| --- | --- |
| `--pages 1,3` | PDF pages to read |
| `--meter 3/4` | Initial meter (default 4/4) |
| `--bpm 90` | Initial quarter-note tempo (default 120 BPM) |
| `--key-fifths 2` | Fallback key signature with two sharps when the starting key is missing or unreadable |
| `--instrument violin` | Resolve printed open-string harmonics using standard violin tuning |

Run `score-reader --help` for all options. [API and output details](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/integration.md) · [Standalone JAR and model downloads](https://github.com/Luckolite/Sheet-Music-Recognition/releases)

## What it supports

- **Notation.** Notes, chords, rests, clefs, accidentals, ties, slurs, grace notes, and dynamics. Reads repeats and endings, plus changes in key, meter, and tempo.
- **Scores.** Printed staff notation for piano, violin, and ensembles, including independently barred staves.
- **Playback.** MIDI and synthesized MP3 previews can follow recognized ritardandos, fermatas, tremolos, and piano pedal brackets. [Playback details](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/expressive-performance.md)
- **Guitar tab.** Six- and seven-string tab with tuning headers, written rhythms including triplets, and effects such as hammer-ons, pull-offs, slides, bends, and vibrato. When rhythm is missing, the reader estimates it. [Tab details](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/guitar-tabs.md) · [Guitar effects](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/tab-gestures.md)
- **Exports.** MusicXML reconstructs an editable concert-pitch score and leaves out the original page layout and tab placement. JSON includes note events and page geometry. [Export formats](https://github.com/Luckolite/Sheet-Music-Recognition/blob/main/docs/integration.md)

### Optional engraved PDF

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

## Benchmarks

December 5, 2026. **30/30 MusicXML exports** on Windows CPU. Times are median wall-clock seconds per page.

| Suite | Pages | Exact-note F1 | Recognition | Through export |
| --- | ---: | ---: | ---: | ---: |
| [Historical piano, all full pages](benchmarks/corpus/BASELINE.md#latest-regression-results) | 12 | 55.2% | 144.6 s | 144.8 s |
| [Historical piano, dense](benchmarks/corpus/BASELINE.md#latest-regression-results) | 4 | 65.7% | 152.1 s | 152.3 s |
| [Flat phone photos](benchmarks/corpus/BASELINE.md#latest-regression-results) | 6 | 97.2% | 151.2 s | 151.4 s |
| [Challenging phone photos](benchmarks/corpus/BASELINE.md#latest-regression-results) | 6 | 99.5% | 115.9 s | 116.5 s |
| [Tilted photos (subset)](benchmarks/corpus/BASELINE.md#latest-regression-results) | 2 | 100.0% | 111.5 s | 112.1 s |
| [Original multi-system piano](benchmarks/complex/README.md) | 2 | 100.0% | 58.7 s | 59.9 s |
| [Four-page smoke fixture](benchmarks/heldout/README.md) | 4 | 100.0% | 7.9 s | 8.1 s |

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
