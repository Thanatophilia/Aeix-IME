#!/usr/bin/env python3
"""Merge model-pack manifests into one remote model list."""
import argparse
import json
from pathlib import Path


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("manifests", nargs="+", type=Path)
    args = parser.parse_args()
    models = []
    seen = set()
    for path in args.manifests:
        manifest = json.loads(path.read_text(encoding="utf-8"))
        if manifest.get("format") != 1:
            raise SystemExit(f"unsupported manifest format: {path}")
        for model in manifest.get("models", []):
            model_id = model.get("id")
            if not model_id or model_id == "builtin" or model_id in seen:
                raise SystemExit(f"invalid or duplicate model id: {model_id!r}")
            seen.add(model_id)
            models.append(model)
    if not models:
        raise SystemExit("no models to merge")
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(
        json.dumps({"format": 1, "models": models}, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    print(json.dumps({"models": [model["id"] for model in models], "out": str(args.out)}, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
