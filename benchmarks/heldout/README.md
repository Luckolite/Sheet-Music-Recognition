# Sheet recognition benchmark

The benchmark measures how long Score Reader takes to read four sheet music
images on a Windows CPU and how many written notes it reads correctly. The
pages cover accidentals on a tilted page, a clean melody with mixed rhythms,
faint ledger lines, and two-staff piano chords.

## Latest verified results

December 5, 2026, standalone source `5b939646868cf94e62396c8139a077ba07acf82f`. **49/49 exact notes** and 100.0% exact-note F1.

| Page | Exact notes | Exact-note F1 | Recognition | Through MusicXML export |
| --- | ---: | ---: | ---: | ---: |
| Accidentals on a tilted page | 10/10 | 100.0% | 8.4 s | 8.4 s |
| Clean melody with mixed rhythms | 11/11 | 100.0% | 6.8 s | 6.8 s |
| Faint ledger lines | 10/10 | 100.0% | 7.5 s | 7.9 s |
| Two-staff piano chords | 18/18 | 100.0% | 15.2 s | 15.2 s |

Times are wall-clock per page on a shared Windows i9-10900K CPU host with LiteRT 2.3.0 and two inference threads per job. Up to five jobs ran concurrently, with one unscored warmup per job and one measured read per page. Recognition includes image preparation, inference, OCR and notation decoding. Through-export also includes writing MusicXML.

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

Install the interpreter and run from the repository root with a fresh output directory.

```sh
python benchmarks/corpus/run.py benchmarks/heldout/manifest.json build/heldout --threads 2 --source-revision REV --warmup benchmarks/heldout/clean-melody.png
```

To verify note counts from existing MusicXML without running recognition again:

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
