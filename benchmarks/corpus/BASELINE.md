# Score Reader benchmark results

## Latest regression results

December 6, 2026, standalone source `c382daa1f14b0f144d9d670b834fcea0a4eedac0`.
**30/30 MusicXML exports.** This run covers 24 historical piano and paired phone-photo pages and six original fixtures. The historical piano set includes development cases. The synthetic sets are small, focused regression checks.

| Input | MusicXML exports | Exact notes | Exact-note F1 | Pitch F1 | Rhythm F1 | Recognition median / p90 | Through-export median / p90 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Historical piano, all full pages | 12/12 | 2,669/4,235 | 62% | 64% | 68% | 3m 14s / 4m 56s | 3m 16s / 4m 57s |
| Historical piano, light | 4/4 | 476/977 | 47% | 50% | 51% | 3m 0s / 4m 2s | 3m 2s / 4m 3s |
| Historical piano, medium | 4/4 | 902/1,388 | 64% | 68% | 67% | 3m 3s / 4m 31s | 3m 4s / 4m 31s |
| Historical piano, dense | 4/4 | 1,291/1,870 | 68% | 70% | 78% | 3m 37s / 7m 51s | 3m 37s / 7m 51s |
| Flat phone photos | 6/6 | 813/835 | 97% | 97% | 98% | 3m 2s / 4m 1s | 3m 3s / 4m 2s |
| Challenging phone photos | 6/6 | 830/835 | 99% | 99% | 100% | 2m 39s / 3m 28s | 2m 40s / 3m 28s |
| Tilted photos (subset) | 2/2 | 309/309 | 100% | 100% | 100% | 2m 32s / 2m 36s | 2m 33s / 2m 38s |

## Note counts and precision

| Input | Reference | Predicted | Exact | Missed | Extra | Exact precision | Exact recall | Page-average exact F1 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Historical piano full pages | 4,235 | 4,373 | 2,669 | 1,566 | 1,704 | 61% | 63% | 60% |
| Flat phone photos | 835 | 837 | 813 | 22 | 24 | 97% | 97% | 97% |
| Challenging phone photos | 835 | 834 | 830 | 5 | 4 | 100% | 99% | 100% |
| Original multi-system piano | 355 | 355 | 355 | 0 | 0 | 100% | 100% | 100% |
| Four-page smoke fixture | 49 | 49 | 49 | 0 | 0 | 100% | 100% | 100% |
| All measured pages | 6,309 | 6,448 | 4,716 | 1,593 | 1,732 | 73% | 75% | 84% |

## Historical piano by page

The 12 scans are full pages with four samples in each reference note-count band.

| Page | Density | Reference | Predicted | Exact | Missed | Extra | Exact F1 | Pitch F1 | Rhythm F1 | Recognition | Through export |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| polish-008 | light | 277 | 325 | 56 | 221 | 269 | 19% | 24% | 20% | 3m 7s | 3m 9s |
| polish-012 | light | 257 | 254 | 189 | 68 | 65 | 74% | 76% | 78% | 4m 25s | 4m 26s |
| polish-016 | dense | 535 | 533 | 342 | 193 | 191 | 64% | 65% | 76% | 9m 34s | 9m 34s |
| polish-024 | medium | 373 | 382 | 352 | 21 | 30 | 93% | 94% | 94% | 2m 42s | 2m 43s |
| polish-025 | dense | 403 | 431 | 226 | 177 | 205 | 54% | 58% | 70% | 3m 52s | 3m 52s |
| polish-041 | medium | 305 | 303 | 258 | 47 | 45 | 85% | 86% | 89% | 3m 24s | 3m 24s |
| polish-062 | light | 219 | 244 | 103 | 116 | 141 | 44% | 48% | 54% | 2m 53s | 2m 54s |
| polish-077 | medium | 334 | 345 | 122 | 212 | 223 | 36% | 43% | 37% | 5m 0s | 5m 0s |
| polish-090 | dense | 410 | 421 | 332 | 78 | 89 | 80% | 82% | 83% | 2m 56s | 2m 57s |
| polish-094 | dense | 522 | 518 | 391 | 131 | 127 | 75% | 75% | 85% | 3m 21s | 3m 22s |
| polish-105 | light | 224 | 234 | 128 | 96 | 106 | 56% | 57% | 58% | 2m 32s | 2m 32s |
| polish-110 | medium | 376 | 383 | 170 | 206 | 213 | 45% | 48% | 51% | 2m 29s | 2m 29s |

## Paired phone photos by page

The panel pairs one flat and one challenging capture of each of six printed pages. The angled captures also appear in the tilted summary row.

| Page | Capture | Reference | Predicted | Exact | Missed | Extra | Exact F1 | Pitch F1 | Rhythm F1 | Recognition | Through export |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| photo-i2-flat-01 | flat | 161 | 161 | 161 | 0 | 0 | 100% | 100% | 100% | 3m 46s | 3m 47s |
| photo-i2-angle-01 | angle | 161 | 161 | 161 | 0 | 0 | 100% | 100% | 100% | 2m 27s | 2m 27s |
| photo-k2-flat-01 | flat | 115 | 114 | 113 | 2 | 1 | 99% | 99% | 99% | 3m 0s | 3m 0s |
| photo-k2-curve-shadow-01 | curve-shadow | 115 | 114 | 114 | 1 | 0 | 100% | 100% | 100% | 2m 40s | 2m 40s |
| photo-l2-flat-01 | flat | 98 | 98 | 98 | 0 | 0 | 100% | 100% | 100% | 4m 16s | 4m 16s |
| photo-l2-shadow-01 | shadow | 98 | 98 | 98 | 0 | 0 | 100% | 100% | 100% | 2m 45s | 2m 45s |
| photo-n2-flat-01 | flat | 153 | 153 | 149 | 4 | 4 | 97% | 98% | 97% | 3m 5s | 3m 6s |
| photo-n2-stand-01 | stand | 153 | 153 | 153 | 0 | 0 | 100% | 100% | 100% | 4m 10s | 4m 10s |
| photo-o2-flat-01 | flat | 160 | 162 | 148 | 12 | 14 | 92% | 93% | 93% | 2m 46s | 2m 46s |
| photo-o2-curve-01 | curve | 160 | 160 | 156 | 4 | 4 | 98% | 98% | 100% | 2m 19s | 2m 19s |
| photo-r2-flat-01 | flat | 148 | 149 | 144 | 4 | 5 | 97% | 97% | 99% | 2m 37s | 2m 37s |
| photo-r2-angle-01 | angle | 148 | 148 | 148 | 0 | 0 | 100% | 100% | 100% | 2m 37s | 2m 39s |

## Original piano and smoke fixtures

The dense chord study and three-voice counterpoint each span three systems. The smoke set exercises tilted accidentals, mixed rhythms, faint ledger lines, and two-staff chords. Both sets use original compositions with reference MusicXML and reproducible image-generation recipes.

| Suite | Exports | Exact notes | Exact-note F1 | Pitch F1 | Rhythm F1 | Recognition median / p90 | Through-export median / p90 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| [Original multi-system piano](../complex/README.md) | 2/2 | 355/355 | 100% | 100% | 100% | 1m 5s / 1m 7s | 1m 5s / 1m 7s |
| [Four-page smoke fixture](../heldout/README.md) | 4/4 | 49/49 | 100% | 100% | 100% | 12s / 20s | 13s / 20s |

## How to read the numbers

Exact matching requires the same physical staff, measure ordinal, written onset,
pitch, and written duration. Pitch F1 omits duration. Rhythm F1 omits pitch.
The scorer counts a substitution as a missed reference note and an extra
prediction. Precision uses predicted notes as its denominator and recall uses
reference notes. The summary F1 pools notes within each suite. Page-average
exact F1 gives every page equal weight. Failed exports leave the reference
notes in the denominator and contribute zero matches.

The tables describe the written notes in these samples. Notation
marks and playback have separate evaluation methods. See the
[scoring guide](README.md#reading-the-scores).

## Timing and runtime

The measured host was a shared Windows i9-10900K CPU with 20 logical CPUs. The run used Python 3.10.5, OpenJDK 21.0.10, LiteRT 2.3.0, RapidOCR 3.9.2, and ONNX Runtime 1.23.2. Up to 5 jobs ran concurrently, with 2 inference threads and one unscored warmup per job. Every page had one measured read. Recognition includes image preparation, inference, OCR, and notation decoding. Through-export also includes MusicXML writing. Median and p90 summarize successful page reads and describe this shared-host schedule.

Percentages and durations are rounded for display. Note counts are exact.

| Artifact | SHA-256 |
| --- | --- |
| Java decoder source | `551c133ef379590e722c6e1f70fd6470c93e8e62d6b8f894780adf62d14a2b40` |
| Interpreter JAR | `26e90bf24ce702b0c7a89efb02c72ecc4013873d3493f3383f4512821216e069` |
| Recognition model | `92ab7c34c27cb704d95f0cde247b3611d1563fdf1c114b9f9817abb18a7b6a93` |
| Note scorer | `58505575c93506aaf5f3455a3b707027e68972be37ff5ea2310487586b869f72` |

## Reproduce the measured suites

The corpus runner validates input and reference hashes, writes MusicXML and
per-page metrics, then records environment and artifact hashes in its receipt.
Use the pinned standalone source above to reproduce the tested reader.

- [Prepare and run all 12 historical piano pages](README.md#historical-piano-full-pages).
- [Prepare the paired photo corpus](README.md#reproduce-the-corpus-and-run-it).
  To select this run's photo panel, pass one `--case ID` option for each capture
  listed in the paired table.
- [Render and run the two original piano pages](../complex/README.md#reproduce).
- [Run or rescore the four original smoke pages](../heldout/README.md#run-or-verify-the-benchmark).
