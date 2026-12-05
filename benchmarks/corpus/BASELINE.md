# Score Reader benchmark results

## Latest regression results

December 5, 2026, standalone source `5b939646868cf94e62396c8139a077ba07acf82f`.
The panel covers 24 historical piano and paired phone-photo pages, including development cases.

| Input | MusicXML exports | Exact notes | Exact-note F1 | Pitch F1 | Rhythm F1 | Recognition median / p90 | Through-export median / p90 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Historical piano, all full pages | 12/12 | 2,396/4,235 | 55.2% | 58.3% | 62.4% | 144.6 / 193.8 s | 144.8 / 194.3 s |
| Historical piano, light | 4/4 | 452/977 | 44.3% | 47.5% | 48.7% | 137.6 / 180.7 s | 138.1 / 181.2 s |
| Historical piano, medium | 4/4 | 707/1,388 | 49.3% | 54.4% | 53.7% | 138.6 / 165.2 s | 138.8 / 165.3 s |
| Historical piano, dense | 4/4 | 1,237/1,870 | 65.7% | 67.1% | 76.5% | 152.1 / 336.3 s | 152.3 / 336.6 s |
| Flat phone photos | 6/6 | 813/835 | 97.2% | 97.5% | 97.8% | 151.2 / 170.6 s | 151.4 / 170.9 s |
| Challenging phone photos | 6/6 | 830/835 | 99.5% | 99.5% | 99.9% | 115.9 / 131.6 s | 116.5 / 131.7 s |
| Tilted photos (subset) | 2/2 | 309/309 | 100.0% | 100.0% | 100.0% | 111.5 / 113.7 s | 112.1 / 114.7 s |

Exact-note F1 matches physical staff, measure, pitch, written onset and duration. Pitch F1 ignores duration. Rhythm F1 ignores pitch. The tilted photos also count in the challenging row.

Times are wall-clock per page on a shared Windows i9-10900K CPU host with LiteRT 2.3.0 and two inference threads per job. Up to five jobs ran concurrently, with one unscored warmup per job and one measured read per page. Recognition includes image preparation, inference, OCR and notation decoding. Through-export also includes writing MusicXML.

[Reproduce the historical piano panel](README.md#historical-piano-full-pages) · [Prepare the paired photo inputs](README.md#reproduce-the-corpus-and-run-it) · [Original full-page piano results](../complex/README.md)
