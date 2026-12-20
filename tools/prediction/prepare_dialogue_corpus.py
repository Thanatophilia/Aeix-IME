#!/usr/bin/env python3
"""Download pinned dialogue corpora, normalize text, and write train/dev/test splits."""
import argparse
import bz2
import csv
import hashlib
import json
import re
import urllib.request
from pathlib import Path

MAX_UTTERANCE_CHARS = 200


def is_han(character):
    return "\u3400" <= character <= "\u9fff" or "\U00020000" <= character <= "\U0002fa1f"


def sha256_file(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def download(url, destination, expected_sha256):
    destination = Path(destination)
    destination.parent.mkdir(parents=True, exist_ok=True)
    if destination.is_file() and sha256_file(destination) == expected_sha256:
        print(f"cached {destination.name}", flush=True)
        return destination
    partial = destination.with_name(destination.name + ".part")
    request = urllib.request.Request(url, headers={"User-Agent": "Aeix-IME-model-pipeline"})
    digest = hashlib.sha256()
    total = 0
    with urllib.request.urlopen(request, timeout=120) as response, partial.open("wb") as output:
        while True:
            chunk = response.read(1 << 20)
            if not chunk:
                break
            output.write(chunk)
            digest.update(chunk)
            total += len(chunk)
    actual = digest.hexdigest()
    if actual != expected_sha256:
        partial.unlink(missing_ok=True)
        raise SystemExit(f"sha256 mismatch for {url}: expected {expected_sha256}, got {actual}")
    partial.replace(destination)
    print(f"downloaded {destination.name} ({total} bytes)", flush=True)
    return destination


def extract_entries(source, path):
    """Yield (entry_id_or_None, raw_text) for one pinned source file."""
    source_format = source["format"]
    if source_format == "tatoeba":
        with bz2.open(path, "rt", encoding="utf-8") as stream:
            for line in stream:
                fields = line.rstrip("\n").split("\t")
                if len(fields) >= 3:
                    yield fields[0], fields[2]
    elif source_format == "kdconv":
        dialogs = json.loads(Path(path).read_text(encoding="utf-8"))
        for dialog in dialogs:
            for message in dialog.get("messages", []):
                text = message.get("message")
                if isinstance(text, str):
                    yield None, text
    elif source_format == "cped":
        with open(path, encoding="utf-8-sig", newline="") as stream:
            for row in csv.DictReader(stream):
                text = row.get("Utterance")
                if isinstance(text, str):
                    yield None, text
    else:
        raise SystemExit(f"unsupported source format: {source_format}")


def auto_split(source_id, entry_id):
    digest = hashlib.sha256(f"{source_id}:{entry_id}".encode("utf-8")).hexdigest()
    bucket = int(digest[:8], 16) % 10
    if bucket == 0:
        return "test"
    if bucket == 1:
        return "dev"
    return "train"


def normalize(text, converter):
    converted = converter.convert(text)
    return re.sub(r"\s+", " ", converted).strip()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--sources", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--cache", type=Path, required=True)
    parser.add_argument("--notices", type=Path, default=Path(__file__).resolve().parent / "notices")
    parser.add_argument("--max-utterance-chars", type=int, default=MAX_UTTERANCE_CHARS)
    args = parser.parse_args()

    try:
        from opencc import OpenCC
    except ImportError as error:
        raise SystemExit("opencc-python-reimplemented is required (pip install opencc-python-reimplemented==0.1.7)") from error
    converter = OpenCC("t2s")

    manifest = json.loads(args.sources.read_text(encoding="utf-8"))
    if manifest.get("format") != 1:
        raise SystemExit("unsupported dialogue source manifest format")
    args.out.mkdir(parents=True, exist_ok=True)
    args.cache.mkdir(parents=True, exist_ok=True)

    dictionary = manifest["dictionary"]
    dictionary_path = download(
        dictionary["url"],
        args.cache / f"dictionary-{dictionary['sha256'][:12]}-{Path(dictionary['url']).name}",
        dictionary["sha256"],
    )
    (args.out / "rime_pinyin_simp.dict.yaml").write_bytes(dictionary_path.read_bytes())

    buckets = {"train": [], "dev": [], "test": []}
    report = {"format": 1, "dictionary": {
        "name": dictionary["name"], "sha256": dictionary["sha256"], "license": dictionary["license"],
        "source": dictionary["source"],
    }, "sources": []}
    totals = {split: {"utterances": 0, "chars": 0} for split in buckets}

    for source in manifest["sources"]:
        source_stats = {
            "id": source["id"], "name": source["name"], "license": source["license"],
            "source": source["source"], "files": [],
            "splits": {split: {"utterances": 0, "chars": 0} for split in buckets},
            "skipped_no_han": 0, "skipped_long": 0, "skipped_empty": 0,
        }
        for file_entry in source["files"]:
            url = file_entry["url"]
            cache_name = f"{source['id']}-{file_entry['sha256'][:12]}-{Path(url).name}"
            path = download(url, args.cache / cache_name, file_entry["sha256"])
            source_stats["files"].append({
                "url": url, "sha256": file_entry["sha256"], "bytes": path.stat().st_size,
                "split": file_entry["split"],
            })
            for entry_id, raw_text in extract_entries(source, path):
                text = normalize(raw_text, converter)
                if not text:
                    source_stats["skipped_empty"] += 1
                    continue
                if len(text) > args.max_utterance_chars:
                    source_stats["skipped_long"] += 1
                    continue
                if not any(is_han(character) for character in text):
                    source_stats["skipped_no_han"] += 1
                    continue
                split = file_entry["split"]
                if split == "auto":
                    if entry_id is None:
                        raise SystemExit(f"auto split requires entry IDs: {source['id']}")
                    split = auto_split(source["id"], entry_id)
                buckets[split].append(text)
                source_stats["splits"][split]["utterances"] += 1
                source_stats["splits"][split]["chars"] += len(text)
        for split, counts in source_stats["splits"].items():
            totals[split]["utterances"] += counts["utterances"]
            totals[split]["chars"] += counts["chars"]
        report["sources"].append(source_stats)
        print(f"{source['id']}: {source_stats['splits']}", flush=True)
    report["totals"] = totals

    for split, lines in buckets.items():
        destination = args.out / f"{split}.txt"
        destination.write_text("".join(line + "\n" for line in lines), encoding="utf-8")
        print(f"wrote {destination} ({len(lines)} utterances)", flush=True)

    notices = {
        "NOTICE.txt": args.notices / "dialogue-phrase-NOTICE.txt",
        "LICENSE-APACHE-2.0.txt": args.notices / "Apache-2.0.txt",
        "LICENSE-CC-BY-2.0-FR.txt": args.notices / "CC-BY-2.0-FR.txt",
    }
    for destination_name, source_path in notices.items():
        (args.out / destination_name).write_bytes(source_path.read_bytes())
    (args.out / "sources-report.json").write_text(
        json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    print(json.dumps({"totals": totals, "out": str(args.out)}, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
