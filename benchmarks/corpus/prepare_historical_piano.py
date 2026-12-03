#!/usr/bin/env python3
"""Extract the frozen historical piano cases from the upstream Parquet archive."""

import argparse
import json
from pathlib import Path

import pyarrow.parquet as pq

from run import check_corpus, hash_file


MANIFEST = Path(__file__).with_name("polish-historical-manifest.json")


def prepare(output: Path, archive: Path) -> None:
    manifest_bytes = MANIFEST.read_bytes()
    manifest = json.loads(manifest_bytes)
    source = manifest["sources"]["polish-historical"]
    if hash_file(archive) != source["archiveSha256"]:
        raise ValueError("Parquet archive does not match the frozen historical piano benchmark")

    table = pq.read_table(archive, columns=["image", "transcription_xml"])
    output.mkdir(parents=True, exist_ok=False)
    for case in manifest["cases"]:
        row = int(case["image"]["source"].rsplit("#row=", 1)[1])
        image = table["image"][row].as_py()["bytes"]
        musicxml = table["transcription_xml"][row].as_py().encode("utf-8")
        (output / case["image"]["file"]).write_bytes(image)
        (output / case["reference"]["file"]).write_bytes(musicxml)

    prepared_manifest = output / "manifest.json"
    prepared_manifest.write_bytes(manifest_bytes)
    for case, _, notes in check_corpus(prepared_manifest, set()):
        if len(notes) != case["referenceNoteCount"]:
            raise ValueError(f"Reference note count changed on {case['id']}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("archive", type=Path)
    args = parser.parse_args()
    prepare(args.output, args.archive)
