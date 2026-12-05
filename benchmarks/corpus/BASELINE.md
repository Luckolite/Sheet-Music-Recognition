# Score Reader benchmark results

## Latest regression results

December 5, 2026, standalone source `5b939646868cf94e62396c8139a077ba07acf82f`.
**30/30 MusicXML exports.** This run covers 24 historical piano and paired phone-photo pages and six original fixtures. The historical piano set includes development cases. The synthetic sets are small, focused regression checks.

| Input | MusicXML exports | Exact notes | Exact-note F1 | Pitch F1 | Rhythm F1 | Recognition median / p90 | Through-export median / p90 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Historical piano, all full pages | 12/12 | 2,396/4,235 | 55.2% | 58.3% | 62.4% | 144.6 / 193.8 s | 144.8 / 194.3 s |
| Historical piano, light | 4/4 | 452/977 | 44.3% | 47.5% | 48.7% | 137.6 / 180.7 s | 138.1 / 181.2 s |
| Historical piano, medium | 4/4 | 707/1,388 | 49.3% | 54.4% | 53.7% | 138.6 / 165.2 s | 138.8 / 165.3 s |
| Historical piano, dense | 4/4 | 1,237/1,870 | 65.7% | 67.1% | 76.5% | 152.1 / 336.3 s | 152.3 / 336.6 s |
| Flat phone photos | 6/6 | 813/835 | 97.2% | 97.5% | 97.8% | 151.2 / 170.6 s | 151.4 / 170.9 s |
| Challenging phone photos | 6/6 | 830/835 | 99.5% | 99.5% | 99.9% | 115.9 / 131.6 s | 116.5 / 131.7 s |
| Tilted photos (subset) | 2/2 | 309/309 | 100.0% | 100.0% | 100.0% | 111.5 / 113.7 s | 112.1 / 114.7 s |

## Note counts and precision

| Input | Reference | Predicted | Exact | Missed | Extra | Exact precision | Exact recall | Page-average exact F1 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Historical piano full pages | 4,235 | 4,446 | 2,396 | 1,839 | 2,050 | 53.9% | 56.6% | 54.1% |
| Flat phone photos | 835 | 837 | 813 | 22 | 24 | 97.1% | 97.4% | 97.5% |
| Challenging phone photos | 835 | 834 | 830 | 5 | 4 | 99.5% | 99.4% | 99.5% |
| Original multi-system piano | 355 | 355 | 355 | 0 | 0 | 100.0% | 100.0% | 100.0% |
| Four-page smoke fixture | 49 | 49 | 49 | 0 | 0 | 100.0% | 100.0% | 100.0% |
| All measured pages | 6,309 | 6,521 | 4,443 | 1,866 | 2,078 | 68.1% | 70.4% | 81.1% |

## Historical piano by page

The 12 scans are full pages with four samples in each reference note-count band.

| Page | Density | Reference | Predicted | Exact | Missed | Extra | Exact F1 | Pitch F1 | Rhythm F1 | Recognition | Through export |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| polish-008 | light | 277 | 332 | 49 | 228 | 283 | 16.1% | 21.3% | 17.7% | 145.0 s | 145.3 s |
| polish-012 | light | 257 | 254 | 189 | 68 | 65 | 74.0% | 75.5% | 78.3% | 196.0 s | 196.5 s |
| polish-016 | dense | 535 | 533 | 320 | 215 | 213 | 59.9% | 60.7% | 72.7% | 412.0 s | 412.2 s |
| polish-024 | medium | 373 | 451 | 168 | 205 | 283 | 40.8% | 48.8% | 46.8% | 132.0 s | 132.3 s |
| polish-025 | dense | 403 | 431 | 226 | 177 | 205 | 54.2% | 57.8% | 69.8% | 159.8 s | 160.0 s |
| polish-041 | medium | 305 | 303 | 258 | 47 | 45 | 84.9% | 85.9% | 89.1% | 173.8 s | 174.0 s |
| polish-062 | light | 219 | 245 | 86 | 133 | 159 | 37.1% | 41.8% | 47.8% | 130.2 s | 130.8 s |
| polish-077 | medium | 334 | 348 | 111 | 223 | 237 | 32.6% | 40.2% | 33.7% | 144.9 s | 145.1 s |
| polish-090 | dense | 410 | 421 | 332 | 78 | 89 | 79.9% | 81.8% | 82.8% | 129.1 s | 129.6 s |
| polish-094 | dense | 522 | 513 | 359 | 163 | 154 | 69.4% | 69.6% | 80.8% | 144.3 s | 144.5 s |
| polish-105 | light | 224 | 234 | 128 | 96 | 106 | 55.9% | 56.8% | 57.6% | 100.2 s | 100.3 s |
| polish-110 | medium | 376 | 381 | 170 | 206 | 211 | 44.9% | 48.1% | 50.7% | 132.3 s | 132.4 s |

## Paired phone photos by page

The panel pairs one flat and one challenging capture of each of six printed
pages. The angled captures also appear in the tilted summary row.

| Page | Capture | Reference | Predicted | Exact | Missed | Extra | Exact F1 | Pitch F1 | Rhythm F1 | Recognition | Through export |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| photo-i2-flat-01 | flat | 161 | 161 | 161 | 0 | 0 | 100.0% | 100.0% | 100.0% | 173.6 s | 174.1 s |
| photo-i2-angle-01 | angle | 161 | 161 | 161 | 0 | 0 | 100.0% | 100.0% | 100.0% | 108.7 s | 108.8 s |
| photo-k2-flat-01 | flat | 115 | 114 | 113 | 2 | 1 | 98.7% | 98.7% | 98.7% | 153.0 s | 153.2 s |
| photo-k2-curve-shadow-01 | curve-shadow | 115 | 114 | 114 | 1 | 0 | 99.6% | 99.6% | 99.6% | 131.8 s | 131.8 s |
| photo-l2-flat-01 | flat | 98 | 98 | 98 | 0 | 0 | 100.0% | 100.0% | 100.0% | 167.7 s | 167.7 s |
| photo-l2-shadow-01 | shadow | 98 | 98 | 98 | 0 | 0 | 100.0% | 100.0% | 100.0% | 131.4 s | 131.5 s |
| photo-n2-flat-01 | flat | 153 | 153 | 149 | 4 | 4 | 97.4% | 98.0% | 97.4% | 149.3 s | 149.6 s |
| photo-n2-stand-01 | stand | 153 | 153 | 153 | 0 | 0 | 100.0% | 100.0% | 100.0% | 117.6 s | 117.7 s |
| photo-o2-flat-01 | flat | 160 | 162 | 148 | 12 | 14 | 91.9% | 92.5% | 93.2% | 128.9 s | 129.0 s |
| photo-o2-curve-01 | curve | 160 | 160 | 156 | 4 | 4 | 97.5% | 97.5% | 100.0% | 106.3 s | 106.4 s |
| photo-r2-flat-01 | flat | 148 | 149 | 144 | 4 | 5 | 97.0% | 97.0% | 99.0% | 127.7 s | 127.7 s |
| photo-r2-angle-01 | angle | 148 | 148 | 148 | 0 | 0 | 100.0% | 100.0% | 100.0% | 114.2 s | 115.3 s |

## Original piano and smoke fixtures

The dense chord study and three-voice counterpoint each span three systems.
The smoke set exercises tilted accidentals, mixed rhythms, faint ledger lines,
and two-staff chords. Both sets use original compositions with reference
MusicXML and reproducible image-generation recipes.

| Suite | Exports | Exact notes | Exact F1 | Pitch F1 | Rhythm F1 | Recognition median / p90 | Through-export median / p90 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| [Original multi-system piano](../complex/README.md) | 2/2 | 355/355 | 100.0% | 100.0% | 100.0% | 58.7 / 58.8 s | 59.9 / 60.4 s |
| [Four-page smoke fixture](../heldout/README.md) | 4/4 | 49/49 | 100.0% | 100.0% | 100.0% | 7.9 / 13.1 s | 8.1 / 13.2 s |

## How to read the numbers

Exact matching requires the same physical staff, measure ordinal, written onset,
pitch, and written duration. Pitch F1 omits duration. Rhythm F1 omits pitch.
The scorer counts a substitution as a missed reference note and an extra
prediction. Precision uses predicted notes as its denominator and recall uses
reference notes. The summary F1 pools notes within each suite. Page-average
exact F1 gives every page equal weight. Failed exports leave the reference
notes in the denominator and contribute zero matches.

The 100% rows describe the written notes in those specific samples. Notation
marks and playback have separate evaluation methods. See the
[scoring guide](README.md#reading-the-scores).

## Timing and runtime

The measured host was a shared Windows i9-10900K CPU with 20 logical CPUs.
The run used Python 3.10.5, OpenJDK 21.0.10, LiteRT 2.3.0, RapidOCR 3.9.2, and
ONNX Runtime 1.23.2. Up to five jobs ran concurrently, with two inference threads
and one unscored warmup per job. Every page had one measured read. Recognition
includes image preparation, inference, OCR, and notation decoding. Through-export
also includes MusicXML writing. Median and p90 summarize successful page reads
and describe this shared-host schedule.

| Artifact | SHA-256 |
| --- | --- |
| Java decoder source | `fd88d38cafeec8de685c849b8d2a098d94fa676d2f3c87480846a06f313d3932` |
| Interpreter JAR | `188df78c55e372701296f40422a480e3147af6f24e7b10a8dca82768fe31c036` |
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
