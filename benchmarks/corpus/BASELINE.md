# Score Reader benchmark results

## Latest regression results

December 8, 2026, standalone source `ec48150d670ac6bf39b43b8edd41b42bfddd3e82`.
**30/30 MusicXML exports.** This run covers 24 historical piano and paired phone-photo pages and six original fixtures. The historical piano set includes development cases. The synthetic sets are small, focused regression checks.

| Input | MusicXML exports | Exact notes | Exact-note F1 | Pitch F1 | Rhythm F1 | Recognition median / p90 | Through-export median / p90 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Historical piano, all full pages | 12/12 | 2,957/4,235 | 69% | 71% | 74% | 2m 13s / 3m 8s | 2m 13s / 3m 9s |
| Historical piano, light | 4/4 | 494/977 | 49% | 51% | 52% | 2m 12s / 2m 55s | 2m 13s / 2m 56s |
| Historical piano, medium | 4/4 | 1,100/1,388 | 79% | 80% | 81% | 2m 16s / 2m 26s | 2m 16s / 2m 26s |
| Historical piano, dense | 4/4 | 1,363/1,870 | 72% | 74% | 81% | 2m 23s / 5m 22s | 2m 23s / 5m 22s |
| Flat phone photos | 6/6 | 813/835 | 97% | 97% | 98% | 2m 23s / 2m 48s | 2m 23s / 2m 49s |
| Challenging phone photos | 6/6 | 830/835 | 99% | 99% | 100% | 1m 55s / 2m 2s | 1m 55s / 2m 2s |
| Tilted photos (subset) | 2/2 | 309/309 | 100% | 100% | 100% | 1m 47s / 1m 51s | 1m 47s / 1m 51s |

## Note counts and precision

| Input | Reference | Predicted | Exact | Missed | Extra | Exact precision | Exact recall | Page-average exact F1 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Historical piano full pages | 4,235 | 4,364 | 2,957 | 1,278 | 1,407 | 68% | 70% | 67% |
| Flat phone photos | 835 | 837 | 813 | 22 | 24 | 97% | 97% | 97% |
| Challenging phone photos | 835 | 834 | 830 | 5 | 4 | 100% | 99% | 100% |
| Original multi-system piano | 355 | 355 | 355 | 0 | 0 | 100% | 100% | 100% |
| Four-page smoke fixture | 49 | 49 | 49 | 0 | 0 | 100% | 100% | 100% |
| All measured pages | 6,309 | 6,439 | 5,004 | 1,305 | 1,435 | 78% | 79% | 86% |

## Historical piano by page

The 12 scans are full pages with four samples in each reference note-count band.

| Page | Density | Reference | Predicted | Exact | Missed | Extra | Exact F1 | Pitch F1 | Rhythm F1 | Recognition | Through export |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| polish-008 | light | 277 | 324 | 55 | 222 | 269 | 18% | 24% | 20% | 2m 17s | 2m 18s |
| polish-012 | light | 257 | 254 | 189 | 68 | 65 | 74% | 76% | 78% | 3m 12s | 3m 12s |
| polish-016 | dense | 535 | 535 | 373 | 162 | 162 | 70% | 70% | 80% | 6m 32s | 6m 33s |
| polish-024 | medium | 373 | 380 | 351 | 22 | 29 | 93% | 94% | 94% | 2m 5s | 2m 5s |
| polish-025 | dense | 403 | 427 | 255 | 148 | 172 | 61% | 65% | 74% | 2m 38s | 2m 38s |
| polish-041 | medium | 305 | 303 | 258 | 47 | 45 | 85% | 86% | 89% | 2m 26s | 2m 26s |
| polish-062 | light | 219 | 246 | 122 | 97 | 124 | 52% | 54% | 59% | 2m 7s | 2m 7s |
| polish-077 | medium | 334 | 343 | 163 | 171 | 180 | 48% | 52% | 49% | 2m 26s | 2m 26s |
| polish-090 | dense | 410 | 421 | 332 | 78 | 89 | 80% | 82% | 83% | 2m 1s | 2m 1s |
| polish-094 | dense | 522 | 520 | 403 | 119 | 117 | 77% | 78% | 85% | 2m 9s | 2m 9s |
| polish-105 | light | 224 | 234 | 128 | 96 | 106 | 56% | 57% | 58% | 1m 32s | 1m 32s |
| polish-110 | medium | 376 | 377 | 328 | 48 | 49 | 87% | 87% | 91% | 2m 7s | 2m 7s |

## Paired phone photos by page

The panel pairs one flat and one challenging capture of each of six printed pages. The angled captures also appear in the tilted summary row.

| Page | Capture | Reference | Predicted | Exact | Missed | Extra | Exact F1 | Pitch F1 | Rhythm F1 | Recognition | Through export |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| photo-i2-flat-01 | flat | 161 | 161 | 161 | 0 | 0 | 100% | 100% | 100% | 2m 53s | 2m 54s |
| photo-i2-angle-01 | angle | 161 | 161 | 161 | 0 | 0 | 100% | 100% | 100% | 1m 42s | 1m 42s |
| photo-k2-flat-01 | flat | 115 | 114 | 113 | 2 | 1 | 99% | 99% | 99% | 2m 24s | 2m 24s |
| photo-k2-curve-shadow-01 | curve-shadow | 115 | 114 | 114 | 1 | 0 | 100% | 100% | 100% | 1m 58s | 1m 58s |
| photo-l2-flat-01 | flat | 98 | 98 | 98 | 0 | 0 | 100% | 100% | 100% | 2m 44s | 2m 44s |
| photo-l2-shadow-01 | shadow | 98 | 98 | 98 | 0 | 0 | 100% | 100% | 100% | 2m 2s | 2m 2s |
| photo-n2-flat-01 | flat | 153 | 153 | 149 | 4 | 4 | 97% | 98% | 97% | 2m 21s | 2m 21s |
| photo-n2-stand-01 | stand | 153 | 153 | 153 | 0 | 0 | 100% | 100% | 100% | 2m 2s | 2m 2s |
| photo-o2-flat-01 | flat | 160 | 162 | 148 | 12 | 14 | 92% | 93% | 93% | 2m 4s | 2m 4s |
| photo-o2-curve-01 | curve | 160 | 160 | 156 | 4 | 4 | 98% | 98% | 100% | 1m 32s | 1m 32s |
| photo-r2-flat-01 | flat | 148 | 149 | 144 | 4 | 5 | 97% | 97% | 99% | 1m 51s | 1m 51s |
| photo-r2-angle-01 | angle | 148 | 148 | 148 | 0 | 0 | 100% | 100% | 100% | 1m 51s | 1m 52s |

## Original piano and smoke fixtures

The dense chord study and three-voice counterpoint each span three systems. The smoke set exercises tilted accidentals, mixed rhythms, faint ledger lines, and two-staff chords. Both sets use original compositions with reference MusicXML and reproducible image-generation recipes.

| Suite | Exports | Exact notes | Exact-note F1 | Pitch F1 | Rhythm F1 | Recognition median / p90 | Through-export median / p90 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| [Original multi-system piano](../complex/README.md) | 2/2 | 355/355 | 100% | 100% | 100% | 50s / 52s | 50s / 52s |
| [Four-page smoke fixture](../heldout/README.md) | 4/4 | 49/49 | 100% | 100% | 100% | 7s / 11s | 7s / 11s |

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
| Java decoder source | `37ea97dbbfc37663d6a90ee3116a4df4cf84c1598eab01235b8338a41f923c3b` |
| Interpreter JAR | `b3a6916a1a030a0f0eb3bd4d596027033af7c28aa3b6bd8e2fad48c794c02c88` |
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
