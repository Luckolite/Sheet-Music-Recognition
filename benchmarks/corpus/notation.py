"""Apply the published MusicDiff OMR-NED metric to saved benchmark exports."""
import argparse
from collections import defaultdict
from contextlib import redirect_stdout
from importlib.metadata import version
from io import StringIO
import json
from pathlib import Path
from statistics import mean
from xml.etree import ElementTree

import musicdiff
from music21 import converter
from music21.exceptions21 import Music21Exception

from run import check_corpus, hash_file, load_score, write_json


def notation_score(path):
    root = load_score(path)
    # The attributes affect playback only. Some Music21 versions reject valid
    # fractional percentages before MusicDiff can compare the written symbols.
    for grace in root.iter("grace"):
        grace.attrib.pop("steal-time-previous", None)
        grace.attrib.pop("steal-time-following", None)
    return converter.parseData(ElementTree.tostring(root, encoding="unicode"), format="musicxml")


def read_score(prediction, truth):
    output = StringIO()
    with redirect_stdout(output):
        cost = musicdiff.diff(notation_score(prediction), notation_score(truth),
                              visualize_diffs=False, print_omr_ned_output=True)
    if cost is None:
        raise ValueError("MusicDiff could not parse an export or reference")
    metrics = json.loads(output.getvalue())
    return {
        "omrNed": float(metrics["OMR-NED"]),
        "edits": int(metrics["OMR-ED"]),
        "referenceSymbols": int(metrics["numSymbolsInGroundTruth"]),
        "predictionSymbols": int(metrics["numSymbolsInPredicted"]),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("note_results", type=Path, help="Receipt covering evaluated input IDs and output hashes")
    parser.add_argument("predictions", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    receipt = json.loads(args.note_results.read_text(encoding="utf-8"))
    manifest_hash = hash_file(args.manifest)
    if manifest_hash != receipt["run"]["manifestSha256"]:
        raise ValueError("The note results used a different benchmark manifest")
    note_rows = {row["id"]: row for row in receipt["cases"]}
    if not note_rows:
        raise ValueError("No note results to compare")
    cohorts = defaultdict(list)
    rows = []
    for case, _, _ in check_corpus(args.manifest, set(note_rows)):
        name = case["id"]
        note_row = note_rows[name]
        row = {key: case[key] for key in ("id", "cohort")}
        if note_row["status"] != "ok":
            row.update(status=note_row["status"], omrNed=1.0)
        else:
            path = args.predictions / f"{name}.musicxml"
            if not path.is_file():
                path = path.with_suffix(".mxl")
            if hash_file(path) != note_row["predictionSha256"]:
                raise ValueError(f"Prediction hash mismatch: {name}")
            try:
                row.update(read_score(path, args.manifest.parent / case["reference"]["file"]), status="ok")
            except (ValueError, Music21Exception) as error:
                row.update(status="musicdiff-error", error=str(error), omrNed=1.0)
        rows.append(row)
        cohorts[case["cohort"]].append(row)
        print(f"{len(rows)}/{len(note_rows)} {name} OMR-NED {row['omrNed']:.4f}", flush=True)
    write_json(args.output, {
        "manifestSha256": manifest_hash, "noteResultsSha256": hash_file(args.note_results),
        "versions": {name: version(name) for name in ("musicdiff", "music21", "converter21")},
        "cohorts": {name: {"meanOmrNed": mean(row["omrNed"] for row in cases),
                           "inputs": len(cases),
                           "scored": sum(row["status"] == "ok" for row in cases)}
                    for name, cases in sorted(cohorts.items())},
        "cases": rows,
    })


if __name__ == "__main__":
    main()
