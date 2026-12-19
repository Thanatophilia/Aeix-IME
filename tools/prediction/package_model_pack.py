#!/usr/bin/env python3
"""Package verified AIXPRED1 assets into an importable/downloadable .aixmodel pack."""
import argparse
import hashlib
import json
import re
import zipfile
from pathlib import Path

PACK_FORMAT = 1
REQUIRED_FILES = ("merged-bigram-top5.aixp", "merged-trigram-top5.aixp", "NOTICE.txt")
OPTIONAL_FILES = ("model-source-report.json",)
MODEL_ID = re.compile(r"[a-z0-9][a-z0-9._-]{0,63}")
ENTRY_NAME = re.compile(r"[A-Za-z0-9][A-Za-z0-9._-]{0,127}")


def file_info(path: Path) -> dict:
    data = path.read_bytes()
    return {"name": path.name, "sha256": hashlib.sha256(data).hexdigest(), "sizeBytes": len(data)}


def build_pack(
    index_dir: Path,
    out_dir: Path,
    model_id: str,
    name: str,
    version: str,
    description: str,
    license_name: str,
    repo: str,
    release_tag: str,
) -> dict:
    if not MODEL_ID.fullmatch(model_id) or model_id == "builtin":
        raise SystemExit(f"invalid model id: {model_id}")
    if not name.strip() or not version.strip():
        raise SystemExit("model name and version are required")
    files = []
    for file_name in REQUIRED_FILES + OPTIONAL_FILES:
        path = index_dir / file_name
        if path.is_file():
            if not ENTRY_NAME.fullmatch(file_name):
                raise SystemExit(f"invalid entry name: {file_name}")
            files.append(file_info(path))
        elif file_name in REQUIRED_FILES:
            raise SystemExit(f"missing required model file: {file_name}")
    manifest = {
        "format": PACK_FORMAT,
        "id": model_id,
        "name": name,
        "version": version,
        "description": description,
        "license": license_name,
        "files": files,
    }
    out_dir.mkdir(parents=True, exist_ok=True)
    pack_name = f"aeix-model-{model_id}.aixmodel"
    pack_path = out_dir / pack_name
    with zipfile.ZipFile(pack_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as archive:
        def add(entry_name: str, data: bytes) -> None:
            entry = zipfile.ZipInfo(entry_name, date_time=(1980, 1, 1, 0, 0, 0))
            entry.compress_type = zipfile.ZIP_DEFLATED
            entry.external_attr = 0o644 << 16
            archive.writestr(entry, data)

        add("manifest.json", (json.dumps(manifest, ensure_ascii=False, indent=2) + "\n").encode("utf-8"))
        for file_entry in files:
            add(file_entry["name"], (index_dir / file_entry["name"]).read_bytes())
    with zipfile.ZipFile(pack_path) as archive:
        names = archive.namelist()
        expected = {"manifest.json"} | {entry["name"] for entry in files}
        if set(names) != expected or len(names) != len(expected):
            raise SystemExit("pack archive entries do not match its manifest")
        if json.loads(archive.read("manifest.json").decode("utf-8")) != manifest:
            raise SystemExit("pack manifest verification failed")
        for file_entry in files:
            data = archive.read(file_entry["name"])
            if len(data) != file_entry["sizeBytes"] or hashlib.sha256(data).hexdigest() != file_entry["sha256"]:
                raise SystemExit(f"pack file verification failed: {file_entry['name']}")
    pack_hash = hashlib.sha256(pack_path.read_bytes()).hexdigest()
    pack_size = pack_path.stat().st_size
    remote = {
        "format": PACK_FORMAT,
        "models": [
            {
                "id": model_id,
                "name": name,
                "version": version,
                "description": description,
                "license": license_name,
                "sizeBytes": pack_size,
                "sha256": pack_hash,
                "url": f"https://github.com/{repo}/releases/download/{release_tag}/{pack_name}",
            }
        ],
    }
    (out_dir / "manifest.json").write_text(
        json.dumps(remote, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    print(json.dumps(
        {"pack": pack_name, "packBytes": pack_size, "packSha256": pack_hash, "manifest": remote},
        ensure_ascii=False, indent=2
    ))
    return remote


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--index-dir", type=Path, required=True)
    parser.add_argument("--out-dir", type=Path, required=True)
    parser.add_argument("--id", required=True)
    parser.add_argument("--name", required=True)
    parser.add_argument("--version", required=True)
    parser.add_argument("--description", default="")
    parser.add_argument("--license", dest="license_name", required=True)
    parser.add_argument("--repo", default="Thanatophilia/Aeix-IME")
    parser.add_argument("--release-tag", default="model-packs")
    args = parser.parse_args()
    build_pack(
        args.index_dir,
        args.out_dir,
        args.id,
        args.name,
        args.version,
        args.description,
        args.license_name,
        args.repo,
        args.release_tag,
    )


if __name__ == "__main__":
    main()
