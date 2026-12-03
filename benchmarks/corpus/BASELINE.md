# Score Reader benchmark results

## Latest published measurement

[Tested Score Reader source](https://github.com/Luckolite/Sheet-Music-Recognition/commit/96d6603e1252d3b6c2c9f4cb88e1f3f3ba43c424) exported all 96 inputs across the four reproducible suites.

| Suite | MusicXML exports | Exact notes | Exact-note F1 |
| --- | ---: | ---: | ---: |
| Mixed engraved, camera and piano | 36/36 | 3,066/3,898 | 77.2% |
| Matched first-system piano scans | 12/12 | 390/596 | 65.8% |
| Piano scan split 1 | 24/24 | 936/1,371 | 67.2% |
| Piano scan split 2 | 24/24 | 770/1,458 | 51.7% |

| Mixed-suite input | MusicXML exports | Exact notes | Exact-note F1 |
| --- | ---: | ---: | ---: |
| Engraved string parts | 12/12 | 1,493/1,595 | 93.4% |
| Flat phone photos | 6/6 | 631/835 | 70.7% |
| Challenging phone photos | 6/6 | 631/835 | 75.3% |
| Scanned piano systems | 12/12 | 311/633 | 48.2% |

The two angle photos are part of the challenging-photo row and scored 90.0%
F1. That pair gives limited coverage of camera angles. The piano splits
include cases examined during development. Each row pools notes across its
inputs. Strict matching requires the correct staff, measure, pitch, written
onset and duration. Timing was collected on a shared host.

On the same 12 matched piano systems, Audiveris 5.11.0 scored 52.1% and Sheetly
scored 81.8% exact-note F1 using their published MusicXML and the same scorer.
[Reproduce the benchmarks and scoring](README.md)

<details>
<summary>Earlier measurements and baseline</summary>

Score Reader 0.1.9 source [a1d801ae](https://github.com/Luckolite/Sheet-Music-Recognition/commit/a1d801ae88a606c30fde923a1e7254ff71711e44)
was run on the frozen 36-input corpus. The strict results pool notes within
each row. An export failure counts as zero matches.

| Input | Usable exports | Reference notes | Exact matches | Exact-note F1 |
| --- | ---: | ---: | ---: | ---: |
| Engraved string parts | 11/12 | 1,595 | 749 | 49.2% |
| Flat phone photos | 0/6 | 835 | 0 | 0.0% |
| Challenging phone photos | 1/6 | 835 | 151 | 30.6% |
| Scanned piano systems | 10/12 | 633 | 219 | 37.2% |

Ten photos stopped in Java on out-of-page measure bounds. Four more inputs
failed MusicXML export when the decoded note clock exceeded the page clock.
The paired photo sample is small. The only successful camera export was the
music-stand capture, which matched 151 of 153 notes.

## Same 12 piano systems, three engines

These are first systems from 12 different OLiMPiC test works, with 596
reference notes. Score Reader was run locally. The Sheetly benchmark
published both other engines' raw exports. The same strict scorer and
MusicDiff procedure were used on all three.

| Engine | Usable exports | Exact matches | Exact-note F1 | Mean OMR-NED ↓ |
| --- | ---: | ---: | ---: | ---: |
| Score Reader | 11/12 | 277 | 49.1% | 0.5900 |
| Audiveris 5.11.0 | 9/12 | 253 | 52.1% | 0.5005 |
| Sheetly | 12/12 | 482 | 81.8% | 0.2384 |

## Targeted replays after the fixes

Two viola pages whose alto clefs were missed improved from 0 exact notes to
130/163 and 116/131. Two camera samples that crashed now export, with 25/161
and 35/148 exact notes. Three previously failed piano export cases produced
57/67, 6/66 and 10/44 exact notes. The passing engraved control retained
170/170 exact notes in the crash-fix replay.

These are targeted checks. The full corpus results above measure the frozen
baseline. The Windows test used a Core i9-10900K with two inference threads
and a two-processor JVM limit. It used one timed read per input while other
workloads were active, so comparative latency requires an isolated run.

## Same corpus after recognition and export fixes

The candidate used the same frozen inputs and note scorer. [Candidate source 5881dea8](https://github.com/Luckolite/Sheet-Music-Recognition/commit/5881dea8cc9064764b6e45556b665c7d1968e84c)

| Input | MusicXML exports | Reference notes | Exact matches | Exact-note F1 |
| --- | ---: | ---: | ---: | ---: |
| Engraved string parts | 11/12 → 12/12 | 1,595 | 749 → 1,462 | 49.2% → 91.5% |
| Flat phone photos | 0/6 → 6/6 | 835 | 0 → 400 | 0.0% → 41.5% |
| Challenging phone photos | 1/6 → 6/6 | 835 | 151 → 198 | 30.6% → 22.0% |
| Scanned piano systems | 10/12 → 12/12 | 633 | 219 → 263 | 37.2% → 40.7% |
| All 36 inputs | 22/36 → 36/36 | 3,898 | 1,119 → 2,323 | 37.0% → 56.5% |

Challenging photos produced 771 extra notes, up from 2 on the baseline.
Two of the newly exported photos matched zero notes. The previously readable
music-stand photo retained 151/153 exact matches, and every input retained or
increased its exact-match count. The camera sample is small and paired across
capture conditions. Timing was measured while other work was running.

On the separate 12 piano systems, the candidate exported 12/12
with 334/596 notes matched exactly, 55.9% exact-note F1,
and mean OMR-NED 0.5305. Audiveris retained a lower
notation edit distance on this sample. Sheetly led on both metrics.

## Controlled 72-case comparison

The three suites below use frozen images and references. The two revisions
used the same model, TensorFlow Lite and OCR dependencies, Java and Python
versions, two inference threads, and the strict note scorer.

| Suite | Cases | MusicXML exports | Exact matches | Exact-note F1 |
| --- | ---: | ---: | ---: | ---: |
| Mixed engraved, camera and piano | 36 | 36 → 36 | 2,323 → 2,932 | 56.5% → 73.4% |
| Matched first-system piano scans | 12 | 12 → 12 | 334 → 390 | 55.9% → 65.8% |
| Independent first and interior piano systems | 24 | 23 → 24 | 696 → 781 | 51.0% → 55.8% |

The newer revision exported all 72 inputs without a per-input exact-note
regression. The mixed suite reached 92.5% for engraved pages and 48.2% for
scanned piano systems. The independent scan suite includes works inspected
while developing the fixes. Use a disjoint selection to measure generalization.
Timing was collected while other work was running. [Baseline revision](https://github.com/Luckolite/Sheet-Music-Recognition/commit/5881dea8cc9064764b6e45556b665c7d1968e84c) · [Candidate revision](https://github.com/Luckolite/Sheet-Music-Recognition/commit/17a2b03a013186eb92d8096b938e564feb03059d)

## Separate piano generalization check

The next timing candidate raised the earlier piano holdout from 55.8%
to 63.6% exact-note F1, with 886 exact matches and all 24 exports. It produced
the same predictions as the previous revision on a fresh 24-work selection,
where both scored 45.6% exact-note F1 and exported 21 systems. That fresh
selection scores first systems at 47.4% and interior systems at 44.7%.
[Timing candidate revision](https://github.com/Luckolite/Sheet-Music-Recognition/commit/39c163f4)

## Final matched-runtime comparison

| Suite | MusicXML exports | Exact notes | Exact-note F1 |
| --- | ---: | ---: | ---: |
| Mixed engraved, camera and piano | 36/36 | 2,932 → 2,932 | 73.4% → 73.4% |
| Matched first-system piano scans | 12/12 | 390 → 390 | 65.8% → 65.8% |
| First independent piano split | 24/24 | 886 → 921 | 63.6% → 66.2% |
| Second independent piano split | 21/24 → 24/24 | 639 → 747 | 45.6% → 50.1% |

The final candidate exported all 96 inputs with zero per-input exact-note or
export losses. All gains on the second independent split came from three
export failures examined while developing the fixes. Mean OMR-NED on the
12 matched systems was 0.451, with all 12 exports scored using MusicDiff 5.2.
[Tested candidate](https://github.com/Luckolite/Sheet-Music-Recognition/commit/102a94bed3b997501a12937868c2ed55f0e4700c)

[Reproduce the benchmarks and scoring](README.md)

</details>
