# Real-score baseline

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

[Reproduce the benchmarks and scoring](README.md)
