import argparse
import csv
import hashlib
import json
from pathlib import Path
import re


def flypy(syllable):
    value = re.sub(r"^([jqxy])u$", r"\1v", syllable)
    value = re.sub(r"^([aoe])([ioun])$", r"\1\1\2", value)
    value = re.sub(r"^([aoe])(ng)?$", r"\1\1\2", value)
    rules = [(r"iu$", "Q"), (r"(.)ei$", r"\1W"), (r"uan$", "R"), (r"[uv]e$", "T"),
             (r"un$", "Y"), (r"^sh", "U"), (r"^ch", "I"), (r"^zh", "V"), (r"uo$", "O"),
             (r"ie$", "P"), (r"i?ong$", "S"), (r"ing$|uai$", "K"), (r"(.)ai$", r"\1D"),
             (r"(.)en$", r"\1F"), (r"(.)eng$", r"\1G"), (r"[iu]ang$", "L"),
             (r"(.)ang$", r"\1H"), (r"ian$", "M"), (r"(.)an$", r"\1J"), (r"(.)ou$", r"\1Z"),
             (r"[iu]a$", "X"), (r"iao$", "N"), (r"(.)ao$", r"\1C"), (r"ui$", "V"), (r"in$", "B")]
    for pattern, replacement in rules:
        value = re.sub(pattern, replacement, value)
    value = value.lower()
    if not re.fullmatch(r"[a-z]{2}", value):
        raise ValueError(f"Cannot encode Xiaohe syllable: {syllable} -> {value}")
    return value


def load_cases(source):
    rows = list(csv.DictReader(source.read_text(encoding="utf-8").splitlines(), delimiter="\t"))
    if len(rows) != 200:
        raise ValueError(f"Expected 200 cases, found {len(rows)}")
    cases = []
    counts = {}
    for index, row in enumerate(rows):
        category = row["category"]
        if category not in {"daily", "phrase", "sentence", "name", "spelling", "mixed", "typo"}:
            raise ValueError(f"Unknown category: {category}")
        expected = row["expected"]
        syllables = row["syllables"].split()
        if len(expected) != len(syllables) or not all(re.fullmatch(r"[a-z]+", item) for item in syllables):
            raise ValueError(f"Invalid reading: {row}")
        counts[category] = counts.get(category, 0) + 1
        cases.append(dict(id=f"p{index + 1:03}", category=category,
                          split="heldout" if counts[category] % 5 == 0 else "development",
                          expected=expected, full=row["full_override"] or "".join(syllables),
                          flypy="".join(flypy(item) for item in syllables), literal=row["literal"]))
    return cases


def prepare(source, destination):
    cases = load_cases(source)
    destination.mkdir(parents=True, exist_ok=True)
    payload = dict(format=1, provenance="Original Aeix test sentences; not a representative population sample",
                   source_sha256=hashlib.sha256(source.read_bytes()).hexdigest(), cases=cases)
    (destination / "cases.json").write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    baseline = source.parent / "aeix_pinyin-0.8.37.1.schema.yaml"
    (destination / "baseline.schema.yaml").write_bytes(baseline.read_bytes())
    print(f"Prepared {len(cases)} cases: {sum(case['split'] == 'heldout' for case in cases)} held out")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", type=Path, default=Path("data/pinyin/cases.tsv"))
    parser.add_argument("--output", type=Path, default=Path("app/src/androidTest/assets/pinyin"))
    arguments = parser.parse_args()
    prepare(arguments.source, arguments.output)
