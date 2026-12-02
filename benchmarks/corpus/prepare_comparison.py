"""Freeze a matched OLiMPiC sample with published Sheetly and Audiveris exports."""
import argparse
from concurrent.futures import ThreadPoolExecutor
import json
from pathlib import Path
import tarfile
from urllib.error import HTTPError

from prepare import OLIMPIC, OLIMPIC_SHA, digest, download, rank, save_case, verify_archive

REVISION = "7890bd8028f5e82cad0566d4ba5dca8b5c670aeb"
SOURCE = f"https://raw.githubusercontent.com/officalsheetly/omr-benchmark/{REVISION}/olimpic60"
ENGINES = ("sheetly", "audiveris")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("olimpic_archive", type=Path)
    args = parser.parse_args()
    verify_archive(args.olimpic_archive)

    samples = download(f"{SOURCE}/samples.txt").decode().splitlines()
    candidates = [sample for sample in samples if sample and not sample.startswith("#")]
    selected = sorted(candidates, key=lambda sample: rank(f"comparison:{sample}"))[:12]
    if len(selected) != 12 or len({sample.split("/")[0] for sample in selected}) != 12:
        raise ValueError("Expected 12 distinct piano works")
    args.output.mkdir(parents=True, exist_ok=False)
    corpus = args.output / "corpus"
    corpus.mkdir()
    cases = []
    prefix = "olimpic-1.0-scanned/"
    with tarfile.open(args.olimpic_archive) as archive:
        official = archive.extractfile(prefix + "samples.test.txt").read().decode().splitlines()
        for sample in selected:
            sample_path = f"samples/{sample}"
            if sample_path not in official:
                raise ValueError(f"Not in the official test split: {sample}")
            score, system = sample.split("/")
            name = f"{score}-{system}"
            stem = prefix + sample_path
            cases.append(save_case(corpus, (name, "piano-scan-first-system", score, "scanned test",
                                           stem + ".png", stem + ".musicxml"),
                                   "olimpic", lambda source: archive.extractfile(source).read()))

    def fetch_prediction(item):
        engine, sample = item
        name = sample.replace("/", "-") + ".musicxml"
        url = f"{SOURCE}/{engine}/{name}"
        try:
            data = download(url)
        except HTTPError as error:
            if engine == "audiveris" and error.code == 404:
                return engine, name, {"source": url, "status": "unavailable"}
            raise
        (args.output / engine / name).write_bytes(data)
        return engine, name, {"source": url, "sha256": digest(data), "status": "available"}

    for engine in ENGINES:
        (args.output / engine).mkdir()
    with ThreadPoolExecutor(max_workers=6) as workers:
        exports = list(workers.map(fetch_prediction, ((engine, sample) for engine in ENGINES
                                                      for sample in selected)))
    manifest = {"schema": 1, "cases": cases, "sources": {"olimpic": {
        "archive": OLIMPIC, "sha256": OLIMPIC_SHA, "license": "CC BY-SA 4.0",
        "attribution": "Mayer, Straka, Hajič and Pecina, OLiMPiC and OpenScore Lieder",
    }}, "comparison": {
        "selection": "12 lowest score-reader-corpus-v1 SHA-256 ranks among the pinned first systems",
        "publisher": SOURCE, "revision": REVISION,
        "predictions": {engine: {name: info for source, name, info in exports if source == engine}
                        for engine in ENGINES},
    }}
    (corpus / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
