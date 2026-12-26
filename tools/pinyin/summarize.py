import argparse
from collections import defaultdict
import json
from pathlib import Path
import statistics


def summarize(report):
    records = report["records"]
    groups = defaultdict(list)
    for row in records:
        for category in ("all", row["category"]):
            groups[(row["schema"], row["split"], category)].append(row)
    metrics = []
    for (schema, split, category), rows in sorted(groups.items()):
        found = [row["rank"] for row in rows if row["rank"] > 0]
        metrics.append(dict(schema=schema, split=split, category=category, cases=len(rows),
                            top1=sum(row["rank"] == 1 for row in rows),
                            top3=sum(1 <= row["rank"] <= 3 for row in rows),
                            top9=len(found), missing=len(rows) - len(found),
                            mean_selection_index_when_found=statistics.mean(found) if found else None,
                            median_elapsed_ms=statistics.median(row["elapsed_ms"] for row in rows)))
    indexed = {(row["schema"], row["id"]): row for row in records}
    changes = []
    for row in records:
        if row["schema"] != "aeix_pinyin":
            continue
        baseline = indexed[("aeix_pinyin_baseline", row["id"])]
        if row["rank"] != baseline["rank"] or row["candidates"] != baseline["candidates"]:
            changes.append(dict(id=row["id"], split=row["split"], category=row["category"], input=row["input"],
                                expected=row["expected"], before_rank=baseline["rank"], after_rank=row["rank"],
                                before_candidates=baseline["candidates"], after_candidates=row["candidates"]))
    return dict(format=1, dataset_sha256=report["dataset_sha256"], librime=report["librime"],
                metrics=metrics, changes=changes,
                interpretation="Exact candidate matches within the first nine; selection index is conditional on a hit. Mixed outputs model a decoder commit followed by a literal suffix, not a UI test. Timings are emulator diagnostics.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("report", type=Path)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    result = summarize(json.loads(args.report.read_text(encoding="utf-8")))
    args.output.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    for row in result["metrics"]:
        if row["category"] == "all":
            print(f"{row['schema']} {row['split']}: top1={row['top1']}/{row['cases']}, top3={row['top3']}/{row['cases']}, top9={row['top9']}/{row['cases']}")
