"""Freeze additional scanned piano systems without reusing a benchmark work."""

import argparse
from collections import defaultdict
import json
from pathlib import Path, PurePosixPath
import tarfile

from prepare import OLIMPIC, digest, save_case, verify_archive


ROOT = Path(__file__).resolve().parent
PREFIX = "olimpic-1.0-scanned/"
SEED = "score-reader-piano-holdout-v1"
SYSTEMS_PER_GROUP = 12


def rank(value, seed):
    return digest(f"{seed}:{value}".encode())


def existing_works(prior_manifests):
    return {
        row["work"]
        for path in (ROOT / "manifest.json", ROOT / "comparison-manifest.json", *prior_manifests)
        for row in json.loads(path.read_text(encoding="utf-8"))["cases"]
        if row["source"] == "olimpic"
    }


def choose_cases(samples, excluded, seed):
    first_systems = defaultdict(list)
    interior_systems = defaultdict(list)
    for sample in samples:
        directory, work, system = PurePosixPath(sample).parts
        if directory != "samples" or work in excluded:
            continue
        group = first_systems if system == "p1-s1" else interior_systems
        group[work].append(sample)

    selected = set(excluded)
    for group, condition in ((interior_systems, "interior system"), (first_systems, "first system")):
        works = sorted(group.keys() - selected, key=lambda work: rank(work, seed))[:SYSTEMS_PER_GROUP]
        if len(works) != SYSTEMS_PER_GROUP:
            raise ValueError(f"Too few unused works for {condition}")
        selected.update(works)
        for work in works:
            sample = min(group[work], key=lambda item: rank(item, seed))
            identifier = f"holdout-{work}-{PurePosixPath(sample).name}"
            cohort = "piano-holdout-first" if condition == "first system" else "piano-holdout-interior"
            yield (identifier, cohort, work, condition, PREFIX + sample + ".png", PREFIX + sample + ".musicxml")


def locked_manifest_bytes(result, expected_path):
    contents = expected_path.read_bytes()
    if json.loads(contents) != result:
        raise ValueError("Reconstructed corpus differs from the expected manifest")
    return contents


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("olimpic_archive", type=Path, help=f"Official scanned release from {OLIMPIC}")
    parser.add_argument("--seed", default=SEED, help="Fixed selection seed recorded in the output manifest")
    parser.add_argument("--exclude-manifest", action="append", default=[], type=Path,
                        help="Exclude works from this earlier corpus manifest. Repeat for multiple manifests.")
    parser.add_argument("--expected-manifest", type=Path,
                        help="Verify the reconstruction and preserve the frozen manifest bytes")
    args = parser.parse_args()
    verify_archive(args.olimpic_archive)

    with tarfile.open(args.olimpic_archive) as archive:
        # Index once, then extract in archive order to avoid repeatedly inflating the same blocks.
        index = {member.name: member for member in archive.getmembers()}
        samples = archive.extractfile(index[PREFIX + "samples.test.txt"]).read().decode().splitlines()
        cases = list(choose_cases((sample for sample in samples if sample),
                                  existing_works(args.exclude_manifest), args.seed))
        names = sorted({name for case in cases for name in case[-2:]}, key=lambda name: index[name].offset_data)
        contents = {name: archive.extractfile(index[name]).read() for name in names}

    args.output.mkdir(parents=True, exist_ok=False)
    baseline = json.loads((ROOT / "manifest.json").read_text(encoding="utf-8"))
    rows = [save_case(args.output, case, "olimpic", contents.__getitem__) for case in cases]
    result = {"schema": 1, "seed": args.seed, "sources": {"olimpic": baseline["sources"]["olimpic"]},
              "cases": sorted(rows, key=lambda row: rank(row["id"], args.seed))}
    output_manifest = args.output / "manifest.json"
    if args.expected_manifest is None:
        output_manifest.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    else:
        output_manifest.write_bytes(locked_manifest_bytes(result, args.expected_manifest))


if __name__ == "__main__":
    main()
