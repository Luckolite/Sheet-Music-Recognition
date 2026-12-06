# Full-page piano benchmark

Two original piano pieces, each engraved as a 12-measure, three-system grand
staff at 2,100 × 2,970 pixels. The chord study contains stacked chord tones, accidentals and ledger
lines. The counterpoint page places two independently moving voices on the
upper staff over a moving bass, with eighth notes and longer notes
sounding at the same time.

## Latest verified results

December 6, 2026, standalone source `c382daa1f14b0f144d9d670b834fcea0a4eedac0`. **2/2 exports, 355/355 exact notes.**

| Page | Coverage | Reference | Predicted | Exact | Missed | Extra | Exact F1 | Pitch F1 | Rhythm F1 | Recognition | Through export |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Grand-staff chord study | Stacked chords, accidentals, ledger lines | 200 | 200 | 200 | 0 | 0 | 100% | 100% | 100% | 1m 3s | 1m 3s |
| Three-voice counterpoint | Two upper voices and moving bass | 155 | 155 | 155 | 0 | 0 | 100% | 100% | 100% | 1m 7s | 1m 8s |

Suite exact-note F1 was 100%, pitch F1 was 100%, and rhythm F1 was 100%. Median recognition took 1m 5s and median through-export took 1m 5s. The [run report](../corpus/BASELINE.md#timing-and-runtime) gives the timing method and exact runtime.

## Reproduce

Install Score Reader and the pinned fixture-rendering dependencies. Run from
the repository root with fresh output directories.

```sh
python -m pip install "verovio==6.3.0" "resvg-py==0.3.0" "Pillow==12.2.0"
python benchmarks/complex/generate.py build/complex-inputs
python benchmarks/corpus/run.py build/complex-inputs/manifest.json build/complex-results --threads 2 --source-revision REV --warmup benchmarks/heldout/clean-melody.png
```

The [frozen manifest](manifest.json) records the generated image and reference
hashes. The [generator](generate.py) contains both compositions, released under
the [project license](../../LICENSE), and uses Bravura glyphs
([font notice](../../training/fonts/BRAVURA-OFL.txt)).

[Real-score corpus and timings](../corpus/BASELINE.md) ·
[Four-page smoke benchmark](../heldout/README.md)
