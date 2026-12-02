"""Run Score Reader or score another engine's MusicXML on the same corpus."""
import argparse
from collections import defaultdict
from hashlib import sha256
from importlib import metadata
import json
import os
from pathlib import Path
import platform
from statistics import median, mean, quantiles
import subprocess
import sys
from time import perf_counter
from xml.etree import ElementTree
from zipfile import ZipFile

BENCHMARKS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(BENCHMARKS))
from heldout.run import compare, score_notes, summarize


def hash_file(path):
    with path.open("rb") as stream:
        digest = sha256()
        for block in iter(lambda: stream.read(1 << 20), b""):
            digest.update(block)
        return digest.hexdigest()


def write_json(path, value):
    pending = path.with_suffix(".tmp")
    pending.write_text(json.dumps(value, indent=2, allow_nan=False) + "\n", encoding="utf-8")
    pending.replace(path)


def load_score(path):
    if path.suffix == ".mxl":
        with ZipFile(path) as archive:
            container = ElementTree.fromstring(archive.read("META-INF/container.xml"))
            for rootfile in container.findall(".//{*}rootfile"):
                root = ElementTree.fromstring(archive.read(rootfile.attrib["full-path"]))
                if root.tag == "score-partwise":
                    return root
    else:
        root = ElementTree.parse(path).getroot()
        if root.tag == "score-partwise":
            return root
    raise ValueError(f"No partwise MusicXML found in {path}")


def load_notes(path):
    root = load_score(path)
    # A grand staff can be one two-staff part or two consecutive one-staff parts.
    # Match physical staff order across those equivalent export layouts.
    offset = 0
    staff_offsets = {}
    for part_number, part in enumerate(root.findall("part"), 1):
        staff_offsets[part_number] = offset
        declarations = [int(element.text) for element in part.findall("./measure/attributes/staves")]
        assigned = [int(element.text) for element in part.findall("./measure/note/staff")]
        offset += max([1, *declarations, *assigned])
    return [
        dict(note, part=1, staff=staff_offsets[note["part"]] + note["staff"])
        for note in score_notes(root)
    ]


def check_corpus(manifest_path, selected):
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    cases = manifest["cases"]
    ids = {row["id"] for row in cases}
    if manifest["schema"] != 1 or len(ids) != len(cases) or not selected <= ids:
        raise ValueError("Invalid manifest or unknown case ID")
    for row in cases:
        if selected and row["id"] not in selected:
            continue
        paths = {}
        for role in ("image", "reference"):
            entry = row[role]
            if Path(entry["file"]).name != entry["file"]:
                raise ValueError(f"Expected a filename for {role} in {row['id']}")
            paths[role] = manifest_path.parent / entry["file"]
            if hash_file(paths[role]) != entry["sha256"]:
                raise ValueError(f"Input checksum mismatch: {paths[role]}")
        truth = load_notes(paths["reference"])
        if not truth:
            raise ValueError(f"Empty reference: {paths['reference']}")
        yield row, paths["image"], truth


def read_engine(threads):
    from score_reader import Interpreter, __version__, write_musicxml

    start = perf_counter()
    engine = Interpreter(threads=threads)
    startup = perf_counter() - start
    with ZipFile(engine.jar) as archive:
        decoder = archive.read("io/github/luckolite/interpreter/native-decoder-sha256.txt").decode().strip()
    java = Path(os.environ["JAVA_HOME"]) / "bin" / "java" if "JAVA_HOME" in os.environ else "java"
    java_version = subprocess.check_output([java, "-version"], stderr=subprocess.STDOUT, text=True).strip()
    packages = {}
    for name in ("numpy", "Pillow", "ai-edge-litert", "tensorflow", "pypdfium2", "rapidocr", "onnxruntime"):
        try:
            packages[name] = metadata.version(name)
        except metadata.PackageNotFoundError:
            continue
    return engine, write_musicxml, {
        "packageVersion": __version__, "decoderSourceSha256": decoder, "jarSha256": hash_file(Path(engine.jar)),
        "modelSha256": engine.model_sha256, "interpreterStartupSeconds": startup,
        "python": sys.version, "java": java_version, "javaOptions": os.environ.get("JAVA_TOOL_OPTIONS"),
        "platform": platform.platform(), "processor": platform.processor(), "logicalCpus": os.cpu_count(),
        "packages": packages, "threads": threads,
    }


def recognize(engine, writer, source, output, name, repeats):
    timings = {"recognitionSeconds": [], "throughExportSeconds": []}
    previous = None
    for _ in range(repeats):
        start = perf_counter()
        document = engine.interpret_document(source)
        timings["recognitionSeconds"].append(perf_counter() - start)
        path = output / f"{name}.musicxml"
        writer(document, path)
        timings["throughExportSeconds"].append(perf_counter() - start)
        notes = load_notes(path)
        if previous is not None and notes != previous:
            raise ValueError("Written notes changed between repeated reads")
        previous = notes
    return notes, timings


def aggregate(rows):
    summary = summarize(rows)
    summary["inputs"] = len(rows)
    summary["successful"] = sum(row["status"] == "ok" for row in rows)
    summary["pageMacroF1"] = mean(2 * row["exact"]["matched"] /
                                  (row["referenceNotes"] + row["predictedNotes"]) for row in rows)
    for key in ("recognitionSeconds", "throughExportSeconds"):
        values = [median(row[key]) for row in rows if row.get(key) and row["status"] == "ok"]
        if values:
            summary[key] = {"samples": len(values), "median": median(values),
                            "p90": quantiles(values, n=10, method="inclusive")[8]
                            if len(values) > 1 else values[0]}
    return summary


def summarized_cohorts(rows):
    groups = defaultdict(list)
    pairs = defaultdict(dict)
    for row in rows:
        groups[row["cohort"]].append(row)
        if row["cohort"].startswith("photo-"):
            if row["condition"] != "flat":
                groups["photo-challenge"].append(row)
            pairs[row["work"]]["flat" if row["condition"] == "flat" else "challenge"] = (
                2 * row["exact"]["matched"] / (row["referenceNotes"] + row["predictedNotes"])
            )
    changes = [pair["challenge"] - pair["flat"] for pair in pairs.values() if len(pair) == 2]
    return {name: aggregate(group) for name, group in sorted(groups.items())}, {
        "pairs": len(changes), "meanExactF1Change": mean(changes) if changes else None,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--predictions", type=Path, help="External .musicxml or .mxl files named by case ID")
    parser.add_argument("--label", default="Score Reader")
    parser.add_argument("--source-revision", help="Pinned source revision or release identifier")
    parser.add_argument("--case", action="append", default=[], help="Run selected case IDs only")
    parser.add_argument("--repeats", type=int, default=1)
    parser.add_argument("--warmup", type=Path, help="Unscored image for recognition and OCR startup")
    parser.add_argument("--threads", type=int, default=2)
    args = parser.parse_args()
    if args.repeats < 1 or args.threads < 1:
        parser.error("Repeats and threads must be positive")
    if args.predictions and (args.warmup or args.repeats != 1):
        parser.error("Warmup and repeated timing require a recognition run")
    cases = list(check_corpus(args.manifest, set(args.case)))
    if not cases:
        parser.error("No cases in manifest")
    args.output.mkdir(parents=True, exist_ok=False)
    run = {"label": args.label, "sourceRevision": args.source_revision,
           "manifestSha256": hash_file(args.manifest), "runnerSha256": hash_file(Path(__file__)),
           "scorerSha256": hash_file(BENCHMARKS / "heldout" / "run.py"), "repeats": args.repeats}
    if not args.predictions:
        engine, writer, environment = read_engine(args.threads)
        run.update(environment)
        if args.warmup:
            start = perf_counter()
            engine.interpret_document(args.warmup)
            run["warmup"] = {"sha256": hash_file(args.warmup), "seconds": perf_counter() - start}
    write_json(args.output / "run.json", run)
    rows = []
    for case, source, truth in cases:
        name = case["id"]
        row = {key: case[key] for key in ("id", "cohort", "condition", "work")}
        predicted = []
        try:
            if args.predictions:
                path = args.predictions / f"{name}.musicxml"
                if not path.is_file():
                    path = path.with_suffix(".mxl")
                predicted = load_notes(path)
                row["predictionSha256"] = hash_file(path)
            else:
                predicted, timings = recognize(engine, writer, source, args.output, name, args.repeats)
                row.update(timings)
                row["predictionSha256"] = hash_file(args.output / f"{name}.musicxml")
            row["status"] = "ok" if predicted else "empty"
        except Exception as error:
            row.update(status="error", error=f"{type(error).__name__}: {error}")
        row.update(compare(truth, predicted))
        rows.append(row)
        write_json(args.output / f"{name}.metrics.json", row)
        print(f"{len(rows)}/{len(cases)} {name} {row['status']} "
              f"{row['exact']['matched']}/{row['referenceNotes']} exact", flush=True)
    cohorts, paired = summarized_cohorts(rows)
    write_json(args.output / "results.json", {
        "run": run, "cohorts": cohorts, "photoPairs": paired, "cases": rows,
    })


if __name__ == "__main__":
    main()
