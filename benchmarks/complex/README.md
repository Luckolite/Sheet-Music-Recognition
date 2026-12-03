# Full-page piano benchmark

Two original piano pieces, each engraved as a 12-measure, three-system grand
staff at 2,100 × 2,970 pixels. The chord study contains stacked chord tones, accidentals and ledger
lines. The counterpoint page places two independently moving voices on the
upper staff over a moving bass, with beamed eighth notes and longer notes
sounding at the same time.

## Latest verified results

| Page | Exact notes | Exact-note F1 | Recognition | Through MusicXML export |
| --- | ---: | ---: | ---: | ---: |
| Grand-staff chord study | 200/200 | 100.0% | 56.3 s | 56.4 s |
| Three-voice counterpoint | 155/155 | 100.0% | 58.8 s | 58.9 s |

One serial run on a shared Windows i9-10900K CPU host with LiteRT 2.3.0,
two inference threads and one unscored warmup. Times are wall-clock seconds
per page. Exact-note F1 matches physical staff, measure, pitch, written onset
and duration.
[Tested source](https://github.com/Luckolite/Sheet-Music-Recognition/commit/4ea925d98c74ec8a53e440029a237818915fccfa)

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
