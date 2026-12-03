# Sheet recognition benchmark

The benchmark measures how long Score Reader takes to read four sheet music
images on a Windows CPU and how many written notes it reads correctly. The
pages cover accidentals on a tilted page, a clean melody with mixed rhythms,
faint ledger lines, and two-staff piano chords.

## Latest verified result

All **49 of 49 notes matched exactly**, with zero missed notes, zero extras,
and 100% exact-note F1 on the original images and scorer.

| Page | Exact notes |
| --- | ---: |
| Accidentals on a tilted page | 10/10 |
| Clean melody with mixed rhythms | 11/11 |
| Faint ledger lines | 10/10 |
| Two-staff piano chords | 18/18 |

The reader chooses a smaller analysis plane when it verifies oversized staff
rules in a short crop. MusicXML preserves the two staves within one piano part
when the printed brace and opening connector prove the grouping. This follow-up
measures written-note and staff accuracy. [Tested source](https://github.com/Luckolite/Sheet-Music-Recognition/commit/102a94bed3b997501a12937868c2ed55f0e4700c)

An exact match has the right pitch, start time, and duration in the same part,
staff, and measure. A note read at the wrong pitch can count as both one
missed note and one extra note. F1 combines the share of predicted notes
that match (precision) and the share of reference notes recovered (recall).

<details>
<summary>Earlier measurements</summary>

**27 of 49 notes matched exactly.** Average read time was **19.0 seconds per page**.

| Page | Reference notes | Exact matches | Missed | Extra | Read time |
| --- | ---: | ---: | ---: | ---: | ---: |
| Accidentals on a tilted page | 10 | 5 | 5 | 13 | 18.7 s |
| Clean melody with mixed rhythms | 11 | 7 | 4 | 5 | 15.6 s |
| Faint ledger lines | 10 | 6 | 4 | 6 | 16.2 s |
| Two-staff piano chords | 18 | 9 | 9 | 12 | 25.4 s |
| **Total / average time** | 49 | 27 | 22 | 36 | 19.0 s |

Pitch F1 was **51.8%**, rhythm F1 was **60.7%**, and exact-note F1 was **48.2%**.

This was one timed read per page on Windows 11 with an Intel Core i9-10900K,
two inference threads, and a two-processor limit for Java. It used
Python 3.10.5, LiteRT 2.3.0, RapidOCR 3.9.2, ONNX Runtime 1.23.2, and
Temurin Java 21.0.12.1.
[Tested source](https://github.com/Luckolite/Sheet-Music-Recognition/commit/a1d801ae88a606c30fde923a1e7254ff71711e44) · [Raw results and checksums](baseline/results.json) · [Score outputs](baseline/)

The previous recorded run averaged 21.8 seconds per page and also matched
27 notes exactly, with 37 extras. These are two separate runs, so the timing
difference is an observation from this benchmark.

</details>

These are four synthetic pages. The results describe written pitched notes
on these pages. Handwriting, defects in real scans, ornaments, lyrics,
unpitched notation, and playback accuracy are outside this benchmark.
The real-score benchmark covers engraved pages, paired phone photographs,
and independent piano scans, and reports export coverage and exact-note
accuracy for each group. [Real-score benchmark](../corpus/README.md)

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

To verify the published note counts without running recognition, rescore the
checked-in outputs. The same command accepts another engine's uncompressed
partwise MusicXML if you use the same filenames in a separate directory.

```sh
python benchmarks/heldout/run.py benchmarks/heldout/baseline --rescore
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
