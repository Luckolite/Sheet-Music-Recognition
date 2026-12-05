# Full-page piano benchmark

Two original piano pieces, each engraved as a 12-measure, three-system grand
staff at 2,100 × 2,970 pixels. The chord study contains stacked chord tones, accidentals and ledger
lines. The counterpoint page places two independently moving voices on the
upper staff over a moving bass, with eighth notes and longer notes
sounding at the same time.

## Latest verified results

December 5, 2026, standalone source `5b939646868cf94e62396c8139a077ba07acf82f`.

| Page | Exact notes | Exact-note F1 | Recognition | Through MusicXML export |
| --- | ---: | ---: | ---: | ---: |
| Grand-staff chord study | 200/200 | 100.0% | 58.5 s | 60.5 s |
| Three-voice counterpoint | 155/155 | 100.0% | 58.8 s | 59.2 s |

Times are wall-clock per page on a shared Windows i9-10900K CPU host with LiteRT 2.3.0 and two inference threads per job. Up to five jobs ran concurrently, with one unscored warmup per job and one measured read per page. Recognition includes image preparation, inference, OCR and notation decoding. Through-export also includes writing MusicXML. Exact-note F1 matches physical staff, measure, pitch, written onset and duration.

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
