# Score Reader benchmark results

## Latest published measurement

Score Reader exported all 48 inputs across the mixed corpus and the matched
piano suite. [Tested source](https://github.com/Luckolite/Sheet-Music-Recognition/commit/a0e22911abeab775ed778605dcc1dd6d008db779)

| Suite | MusicXML exports | Exact notes | Exact-note F1 |
| --- | ---: | ---: | ---: |
| Mixed engraved, camera and piano | 36/36 | 3,226/3,898 | 82.2% |
| Matched first-system piano scans | 12/12 | 390/596 | 65.8% |

| Mixed-suite input | MusicXML exports | Exact notes | Exact-note F1 |
| --- | ---: | ---: | ---: |
| Engraved string parts | 12/12 | 1,493/1,595 | 93.4% |
| Flat phone photos | 6/6 | 746/835 | 88.6% |
| Challenging phone photos | 6/6 | 676/835 | 80.7% |
| Scanned piano systems | 12/12 | 311/633 | 48.2% |

The two angle photos are part of the challenging-photo row and scored 90.0%
F1. Each row pools notes across its inputs. Strict matching requires the
correct staff, measure, pitch, written onset and duration. In one matched
piano system, the reader emitted both printed A4 voices with timing errors.

[Reproduce the benchmarks and scoring](README.md)
