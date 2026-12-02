"""Build a fixed benchmark sample from public scores, before running any engine."""
import argparse
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor
import csv
from hashlib import sha256
from io import StringIO
import json
from pathlib import Path
import tarfile
from urllib.request import urlopen

SCANNER_REVISION = "5fb88a39ed0ab88bf3bad31f7b640443ab908431"
SCANNER = f"https://huggingface.co/datasets/gregology/sheet-music-scanner-eval/resolve/{SCANNER_REVISION}"
OLIMPIC = ("https://github.com/ufal/olimpic-icdar24/releases/download/datasets/"
           "olimpic-1.0-scanned.2024-02-12.tar.gz")
OLIMPIC_SHA = "a84091b50154251b66d37b50806f98d8a6d758b4195d2aa9805d1b9cb78e6993"
SEED = "score-reader-corpus-v1"


def digest(data):
    return sha256(data).hexdigest()


def verify_archive(path):
    with path.open("rb") as stream:
        hasher = sha256()
        for block in iter(lambda: stream.read(1 << 20), b""):
            hasher.update(block)
    if hasher.hexdigest() != OLIMPIC_SHA:
        raise ValueError("OLiMPiC release archive hash mismatch")


def rank(value):
    return digest(f"{SEED}:{value}".encode())


def download(url):
    for attempt in range(3):
        try:
            with urlopen(url, timeout=90) as response:
                return response.read()
        except OSError:
            if attempt == 2:
                raise


def scanner_cases():
    survey = csv.DictReader(StringIO(download(f"{SCANNER}/survey/index.tsv").decode()), delimiter="\t")
    by_part = defaultdict(list)
    for row in survey:
        if not row["left out"]:
            by_part[row["part"]].append(row)
    selected_works = set()
    for part in ("Violin 1", "Violin 2", "Viola", "Violoncello"):
        rows = sorted(by_part[part], key=lambda row: rank(row["page"]))
        count = 0
        for row in rows:
            if row["score"] in selected_works:
                continue
            selected_works.add(row["score"])
            name = row["page"]
            yield (f"engraved-{name}", "engraved", row["score"], part,
                   f"survey/{name}.png", f"survey/{name}.musicxml")
            count += 1
            if count == 3:
                break
        if count != 3:
            raise ValueError(f"Insufficient surveyed works for {part}")

    photos = defaultdict(dict)
    for line in download(f"{SCANNER}/photos/metadata.jsonl").decode().splitlines():
        row = json.loads(line)
        if row["music"] == "real":
            photos[row["sheet"]].setdefault(row["condition"], []).append(row)
    conditions = ("angle", "curve", "shadow", "curve-shadow", "stand", "angle")
    sheets = sorted(photos, key=rank)[:len(conditions)]
    for sheet, condition in zip(sheets, conditions):
        for variant in ("flat", condition):
            row = min(photos[sheet][variant], key=lambda row: row["file_name"])
            name = row["file_name"]
            yield (f"photo-{Path(name).stem}", f"photo-{variant}", row["what"], variant,
                   f"photos/{name}", f"photos/{row['truth']}")


def piano_cases(archive):
    prefix = "olimpic-1.0-scanned/"
    groups = defaultdict(list)
    for sample in archive.extractfile(prefix + "samples.test.txt").read().decode().splitlines():
        if sample:
            score = sample.split("/")[1]
            groups[score].append(sample)
    for score in sorted(groups, key=rank)[:12]:
        sample = min(groups[score], key=rank)
        yield (f"scan-{score}-{Path(sample).name}", "piano-scan-system", score, "scanned test",
               prefix + sample + ".png", prefix + sample + ".musicxml")


def save_case(output, case, origin, read):
    name, cohort, work, condition, image, reference = case
    paths = {}
    for role, source in (("image", image), ("reference", reference)):
        data = read(source)
        target = f"{name}{Path(source).suffix}"
        (output / target).write_bytes(data)
        paths[role] = {"file": target, "source": source, "sha256": digest(data)}
    return {"id": name, "cohort": cohort, "work": work, "condition": condition,
            "source": origin, **paths}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("olimpic_archive", type=Path, help=f"Official scanned release from {OLIMPIC}")
    args = parser.parse_args()
    verify_archive(args.olimpic_archive)

    args.output.mkdir(parents=True, exist_ok=False)
    cases = list(scanner_cases())
    with ThreadPoolExecutor(max_workers=6) as workers:
        rows = list(workers.map(
            lambda case: save_case(args.output, case, "scanner", lambda path: download(f"{SCANNER}/{path}")),
            cases,
        ))
    with tarfile.open(args.olimpic_archive) as archive:
        for case in piano_cases(archive):
            rows.append(save_case(args.output, case, "olimpic", lambda path: archive.extractfile(path).read()))
    if len(rows) != 36 or len({row["id"] for row in rows}) != len(rows):
        raise ValueError("Expected 36 distinct inputs")
    result = {"schema": 1, "seed": SEED, "sources": {
        "scanner": {"base": SCANNER, "attribution": "Greg Clarke, Sheet Music Scanner test set",
                    "license": "CC BY 4.0"},
        "olimpic": {"archive": OLIMPIC, "sha256": OLIMPIC_SHA,
                    "attribution": "Mayer, Straka, Hajič and Pecina, OLiMPiC and OpenScore Lieder",
                    "license": "CC BY-SA 4.0"},
    }, "cases": sorted(rows, key=lambda row: rank(row["id"]))}
    (args.output / "manifest.json").write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
