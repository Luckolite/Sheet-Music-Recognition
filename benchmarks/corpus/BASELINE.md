# Score Reader benchmark results

## Latest regression results

The December 4, 2026 run exported all 24 inputs from the frozen historical piano and paired phone-photo panels. It used the staged standalone interpreter revision `d731ff1b5b1fb6613e45c694450382930512f3cf`. Some inputs were used during development, so these scores describe performance on this regression panel.

| Input | MusicXML exports | Exact notes | Exact-note F1 | Pitch F1 | Rhythm F1 | Recognition median / p90 | Through export median / p90 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Historical piano full pages | 12/12 | 2,174/4,235 | 50.1% | 53.5% | 58.3% | 171.3 / 257.0 s | 171.6 / 257.2 s |
| Historical piano, light | 4/4 | 447/977 | 43.8% | 47.2% | 48.0% | 200.3 / 245.0 s | 200.5 / 245.2 s |
| Historical piano, medium | 4/4 | 695/1,388 | 48.5% | 53.6% | 53.1% | 151.3 / 177.8 s | 151.4 / 178.1 s |
| Historical piano, dense | 4/4 | 1,032/1,870 | 54.7% | 56.8% | 68.0% | 165.6 / 370.4 s | 165.9 / 370.7 s |
| Flat phone photos | 6/6 | 746/835 | 88.6% | 89.4% | 90.3% | 151.5 / 212.9 s | 152.1 / 213.0 s |
| Challenging phone photos | 6/6 | 707/835 | 84.8% | 85.6% | 90.3% | 132.5 / 156.5 s | 132.6 / 157.2 s |
| Tilted photos (subset) | 2/2 | 283/309 | 91.6% | 92.6% | 95.8% | 144.7 / 162.1 s | 145.4 / 163.3 s |

Each row pools notes across its inputs. Exact-note F1 matches staff, measure, written onset, pitch and duration. Pitch F1 ignores duration. Rhythm F1 ignores pitch. The two tilted photos are included in the challenging row.

Timing is wall-clock seconds per input on a shared Windows CPU host with LiteRT 2.3.0. Five workers ran concurrently with two inference threads each, one warmup per worker and one measured read per input. Those observations reflect the host load during the run.

[Reproduce the historical piano panel](README.md#historical-piano-full-pages) · [Prepare the paired photo inputs](README.md#reproduce-the-corpus-and-run-it)

## Earlier measurements

| Suite | MusicXML exports | Exact notes | Exact-note F1 | Recognition median / p90 | Through export median / p90 |
| --- | ---: | ---: | ---: | ---: | ---: |
| Mixed engraved, camera and piano | 36/36 | 3,226/3,898 | 82.2% | 77.5 / 115.5 s | 77.5 / 115.5 s |
| Matched first-system piano scans | 12/12 | 390/596 | 65.8% | 26.2 / 33.5 s | 26.2 / 33.5 s |
| Historical piano full pages | 12/12 | 1,942/4,235 | 44.7% | 171.8 / 197.3 s | 171.9 / 197.4 s |

| Mixed-suite input | MusicXML exports | Exact notes | Exact-note F1 | Recognition median / p90 | Through export median / p90 |
| --- | ---: | ---: | ---: | ---: | ---: |
| Engraved string parts | 12/12 | 1,493/1,595 | 93.4% | 82.3 / 89.5 s | 82.4 / 89.6 s |
| Flat phone photos | 6/6 | 746/835 | 88.6% | 120.8 / 146.1 s | 120.8 / 146.1 s |
| Challenging phone photos | 6/6 | 676/835 | 80.7% | 102.5 / 112.0 s | 102.5 / 112.1 s |
| Scanned piano systems | 12/12 | 311/633 | 48.2% | 22.9 / 29.0 s | 22.9 / 29.1 s |
| Dense full-page inputs (150+ notes, subset) | 9/9 | 1,295/1,441 | 89.7% | 97.0 / 128.9 s | 97.1 / 129.0 s |

Each row pools notes across its inputs. Exact matches require the correct
staff, measure, pitch, written onset and duration. The dense subset reuses
engraved pages and photo captures from the mixed suite. The two angle photos are
in the challenging row and scored 90.0% exact-note F1. [Tested source](https://github.com/Luckolite/Sheet-Music-Recognition/commit/a0e22911abeab775ed778605dcc1dd6d008db779)

Timing is wall-clock seconds per input on a shared Windows i9-10900K CPU host with
TensorFlow 2.15.1. Three jobs ran in parallel, with two inference threads per job and one measured read per
input after warmup. Recognition includes image preparation, inference, OCR and
decoding. Through-export timing also includes writing MusicXML. A scan of one
piano system contains a single row of music.

The historical piano suite uses full pages, with four cases in each of three
note-density bands. Its timing comes from one warmed serial pass on Windows
with LiteRT 2.3.0 and two inference threads. Other work ran on the host, so the
latencies are exploratory. [Reproduce the historical panel](README.md#historical-piano-full-pages) ·
[Tested source](https://github.com/Luckolite/Sheet-Music-Recognition/commit/1349474c021c261b66268650355c346abf776b88)

[Full-page piano results and timings](../complex/README.md) ·
[Reproduce the real-score benchmarks](README.md)
