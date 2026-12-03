# Sheet recognition benchmark

The benchmark measures how long Score Reader takes to read four sheet music
images on a Windows CPU and how many written notes it reads correctly. The
pages cover accidentals on a tilted page, a clean melody with mixed rhythms,
faint ledger lines, and two-staff piano chords.

## Latest verified result

All **49 of 49 notes matched exactly**, with zero misses or extras and 100%
exact-note F1. [Tested source](https://github.com/Luckolite/Sheet-Music-Recognition/commit/4ea925d98c74ec8a53e440029a237818915fccfa)

| Page | Exact notes | Recognition |
| --- | ---: | ---: |
| Accidentals on a tilted page | 10/10 | 54.6 s |
| Clean melody with mixed rhythms | 11/11 | 31.5 s |
| Faint ledger lines | 10/10 | 18.8 s |
| Two-staff piano chords | 18/18 | 29.1 s |
| Total / mean per page | 49/49 | 33.5 s |

These are wall-clock observations from one serial run on a shared Windows CPU
host with two inference threads. The tilted page ran first and includes OCR
startup. The timer ends before MusicXML export.

An exact match has the right pitch, start time, and duration in the same part,
staff, and measure. A note read at the wrong pitch can count as both one
missed note and one extra note. F1 combines the share of predicted notes
that match (precision) and the share of reference notes recovered (recall).

These are four synthetic pages. The results describe written pitched notes
on these pages. Handwriting, defects in real scans, ornaments, lyrics,
unpitched notation, and playback accuracy are outside this benchmark.
The real-score benchmark covers engraved pages, paired phone photographs,
and independent piano scans, and reports export coverage and exact-note
accuracy for each group. [Real-score benchmark](../corpus/README.md) · [Full-page piano benchmark](../complex/README.md)

## Run or verify the benchmark

Install the interpreter and run this command from the repository root with
a fresh output directory.

```sh
python benchmarks/heldout/run.py build/heldout
```

The runner saves recognition JSON, MusicXML, note counts, and timings. It
reuses one CPU interpreter with two inference threads by default. Read time
includes image preparation, inference, OCR, and Java decoding. The first
page also includes OCR startup. Interpreter construction and MusicXML
export happen outside the timer.

To verify note counts without running recognition again, rescore the MusicXML
from your run. The same command accepts another engine's uncompressed partwise
MusicXML with matching filenames.

```sh
python benchmarks/heldout/run.py build/heldout --rescore
```

The scorer compares pitches and durations separately as well as together.
All three comparisons require the same part, staff, measure, and start time.
The scorer uses exact fractions for start times and durations and totals note
counts across all four pages before calculating F1.

The reference MusicXML was used to render the page images. The
[generator](generate.py) documents how the pages were composed and rendered.
The exercises and ground truth are original and distributed under the
[project license](../../LICENSE). Rendering uses Verovio 6.3.0, resvg-py
0.3.0 and the Bravura glyphs ([font notice](../../training/fonts/BRAVURA-OFL.txt)).
