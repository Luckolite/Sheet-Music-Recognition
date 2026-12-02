"""Compare paired corpus results and surface exact-note and export regressions."""
import argparse
import json
from pathlib import Path
import sys

from run import summarize, write_json


IDENTITY = ("manifestSha256", "runnerSha256", "scorerSha256")
METRICS = ("pitch", "rhythm", "exact")
BUILD_FIELDS = ("label", "sourceRevision", "jarSha256", "modelSha256")
RUNTIME_FIELDS = ("modelSha256", "packages", "python", "java", "threads")


def index_cases(report):
    case_map = {row["id"]: row for row in report["cases"]}
    if not case_map or len(case_map) != len(report["cases"]):
        raise ValueError("Each result must contain unique case IDs")
    return case_map


def scores(rows):
    return dict(summarize(rows), cases=len(rows),
                exports=sum(row["status"] == "ok" for row in rows))


def case_stats(row):
    return dict(status=row["status"], predictedNotes=row["predictedNotes"],
                predictionSha256=row.get("predictionSha256"),
                **{key: row[key]["matched"] for key in METRICS})


def runtime(run):
    environment = {key: run.get(key) for key in RUNTIME_FIELDS}
    if environment['java']:
        environment['java'] = '\n'.join(
            line for line in environment['java'].splitlines()
            if not line.startswith('Picked up JAVA_TOOL_OPTIONS:')
        )
    return environment


def compare(baseline, candidate, *, require_matched_runtime=False):
    before, after = baseline["run"], candidate["run"]
    for key in IDENTITY:
        if not before.get(key) or before[key] != after.get(key):
            raise ValueError(f"Benchmark identity differs in {key}")
    baseline_runtime, candidate_runtime = runtime(before), runtime(after)
    differences = [key for key in RUNTIME_FIELDS
                   if not baseline_runtime[key] or baseline_runtime[key] != candidate_runtime[key]]
    if require_matched_runtime and differences:
        raise ValueError('Benchmark runtime missing or differs in ' + ', '.join(differences))
    initial, current = index_cases(baseline), index_cases(candidate)
    if set(initial) != set(current):
        raise ValueError("Results cover different case IDs")
    fields = ("cohort", "condition", "work", "referenceNotes")
    if any(initial[case][key] != current[case][key] for case in initial for key in fields):
        raise ValueError("Case metadata or reference note counts differ")

    changes = []
    regressions = []
    for case, original in initial.items():
        revised = current[case]
        prior, new = case_stats(original), case_stats(revised)
        if prior == new:
            continue
        reference = original["referenceNotes"]
        reasons = []
        if prior["status"] == "ok" and new["status"] != "ok":
            reasons.append("lostExport")
        if new["exact"] < prior["exact"]:
            reasons.append("fewerExactNotes")
        if new["exact"] * (reference + prior["predictedNotes"]) < (
                prior["exact"] * (reference + new["predictedNotes"])):
            reasons.append("lowerExactF1")
        change = dict(id=case, cohort=original["cohort"], referenceNotes=reference,
                      baseline=prior, candidate=new)
        changes.append(change)
        if reasons:
            regressions.append(dict(id=case, reasons=reasons))

    return dict(
        identity={key: before[key] for key in IDENTITY},
        runtime=dict(baseline=baseline_runtime, candidate=candidate_runtime, differences=differences),
        baseline=dict(build={key: before.get(key) for key in BUILD_FIELDS},
                      **scores(list(initial.values())), cohorts=baseline["cohorts"]),
        candidate=dict(build={key: after.get(key) for key in BUILD_FIELDS},
                       **scores(list(current.values())), cohorts=candidate["cohorts"]),
        changes=changes, regressions=regressions,
    )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("baseline", type=Path, help="Baseline results.json")
    parser.add_argument("candidate", type=Path, help="Candidate results.json")
    parser.add_argument("--output", type=Path, help="Write the report to this JSON file")
    parser.add_argument("--fail-on-regression", action="store_true")
    parser.add_argument("--require-matched-runtime", action="store_true",
                        help="Require the same model, packages, Python, Java and thread count")
    args = parser.parse_args()

    try:
        report = compare(json.loads(args.baseline.read_text(encoding="utf-8")),
                         json.loads(args.candidate.read_text(encoding="utf-8")),
                         require_matched_runtime=args.require_matched_runtime)
    except (OSError, ValueError, KeyError) as error:
        parser.error(str(error))
    if args.output:
        write_json(args.output, report)
    else:
        print(json.dumps(report, indent=2, allow_nan=False))
    return int(args.fail_on_regression and bool(report["regressions"]))


if __name__ == "__main__":
    sys.exit(main())
