#!/usr/bin/env python3
"""Evaluate an AIXPRED2 phrase index on held-out dialogue utterances."""
import argparse
import json
from pathlib import Path

import build_phrase_index as phrase

COMMON_CONTEXTS = [
    "我", "你", "我们", "今天", "天气", "今天天气", "什么", "不是", "好的", "谢谢",
    "在", "可以", "怎么", "然后", "但是", "明天", "你最近", "哈哈", "没事", "怎么样",
    "为什么", "吃饭", "睡觉", "上班", "回家",
]
OLD_WIKIMEDIA_EXAMPLES = {
    "我们": ["的", "可", "不", "在", "是"],
    "你好": ["吗", "好", "嘢", "运", "售"],
    "今天": ["的", "仍", "要", "在", "是"],
    "天气": ["预", "系", "图", "的", "恶"],
    "手机": ["游", "的", "应", "上", "版"],
}


def evaluate_split(reader, path, dictionary, max_token_chars):
    total = 0
    covered = 0
    hits = {1: 0, 3: 0, 5: 0}
    utterances = 0
    with open(path, encoding="utf-8") as stream:
        for line in stream:
            text = line.rstrip("\n")
            if not text:
                continue
            utterances += 1
            for run in phrase.han_runs(text):
                if len(run) < 2:
                    continue
                tokens = phrase.segment(run, dictionary, max_token_chars)
                char_pos = 0
                for index, token in enumerate(tokens):
                    if index > 0 and char_pos >= 1:
                        total += 1
                        candidates = reader.next_candidates(run[:char_pos])
                        if candidates:
                            covered += 1
                            for k in hits:
                                if token in candidates[:k]:
                                    hits[k] += 1
                    char_pos += len(token)

    def rate(value, denominator):
        return value / denominator if denominator else 0.0

    return {
        "utterances": utterances,
        "positions": total,
        "covered": covered,
        "coverage": rate(covered, total),
        "top1": rate(hits[1], total),
        "top3": rate(hits[3], total),
        "top5": rate(hits[5], total),
        "covered_top1": rate(hits[1], covered),
        "covered_top3": rate(hits[3], covered),
        "covered_top5": rate(hits[5], covered),
    }


def pct(value):
    return f"{value * 100:.2f}%"


def format_candidates(candidates):
    return "、".join(candidates) if candidates else "（无）"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--index", type=Path, required=True)
    parser.add_argument("--dictionary", type=Path, required=True)
    parser.add_argument("--dev", type=Path)
    parser.add_argument("--test", type=Path)
    parser.add_argument("--sources-report", type=Path, required=True)
    parser.add_argument("--build-report", type=Path, required=True)
    parser.add_argument("--out-md", type=Path, required=True)
    parser.add_argument("--out-json", type=Path, required=True)
    args = parser.parse_args()

    reader = phrase.IndexReader(args.index)
    dictionary = phrase.load_dictionary(args.dictionary, reader.max_token_chars)
    sources = json.loads(args.sources_report.read_text(encoding="utf-8"))
    build = json.loads(args.build_report.read_text(encoding="utf-8"))

    metrics = {}
    for name, path in (("dev", args.dev), ("test", args.test)):
        if path is not None and path.is_file():
            metrics[name] = evaluate_split(reader, path, dictionary, reader.max_token_chars)
    samples = []
    for context in COMMON_CONTEXTS:
        samples.append({"context": context, "candidates": reader.next_candidates(context)})
    old_vs_new = []
    for context, old_candidates in OLD_WIKIMEDIA_EXAMPLES.items():
        old_vs_new.append({
            "context": context,
            "old": old_candidates,
            "new": reader.next_candidates(context),
        })

    result = {
        "format": "AIXPRED2 phrase evaluation",
        "index_bytes": args.index.stat().st_size,
        "index_sha256": build["index"]["sha256"],
        "model": build,
        "metrics": metrics,
        "samples": samples,
        "old_vs_new": old_vs_new,
    }
    args.out_json.parent.mkdir(parents=True, exist_ok=True)
    args.out_json.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    lines = [
        "# Dialogue phrase prediction model evaluation",
        "",
        "The new pack uses a word/phrase-level n-gram model (AIXPRED2) trained on openly licensed",
        "conversational text. It predicts complete words or phrases (1–4 Han characters) using up to",
        "four trailing Han characters of context, with longest-context-first backoff.",
        "",
        "## Sources and licenses",
        "",
        "| Source | License | Source link |",
        "| --- | --- | --- |",
    ]
    for source in sources["sources"]:
        lines.append(f"| {source['name']} | {source['license']} | {source['source']} |")
    lines.append(f"| {sources['dictionary']['name']} (build-time segmentation) | {sources['dictionary']['license']} | {sources['dictionary']['source']} |")
    lines += [
        "",
        "Every source file is downloaded by pinned URL and SHA-256. Traditional characters are",
        "converted with OpenCC `t2s`; utterances longer than 200 characters are skipped. Tatoeba",
        "sentences are split deterministically 80/10/10 by sentence ID; KdConv and CPED use their",
        "published train/dev/test files.",
        "",
        "## Corpus split",
        "",
        "| Source | Train utts | Dev utts | Test utts | Train chars | Dev chars | Test chars |",
        "| --- | ---: | ---: | ---: | ---: | ---: | ---: |",
    ]
    for source in sources["sources"]:
        s = source["splits"]
        lines.append(
            f"| {source['name']} | {s['train']['utterances']:,} | {s['dev']['utterances']:,} | "
            f"{s['test']['utterances']:,} | {s['train']['chars']:,} | {s['dev']['chars']:,} | {s['test']['chars']:,} |"
        )
    t = sources["totals"]
    lines.append(
        f"| **Total** | **{t['train']['utterances']:,}** | **{t['dev']['utterances']:,}** | "
        f"**{t['test']['utterances']:,}** | **{t['train']['chars']:,}** | **{t['dev']['chars']:,}** | **{t['test']['chars']:,}** |"
    )
    lines += [
        "",
        "## Model",
        "",
        f"- Format: `AIXPRED2` phrase candidates; file `{args.index.name}`, {args.index.stat().st_size:,} bytes, SHA-256 `{build['index']['sha256']}`.",
        f"- Parameters: max context {build['parameters']['max_context']} Han characters, minimum count {build['parameters']['min_count']}, top {build['parameters']['top_k']} candidates, token length ≤ {build['parameters']['max_token_chars']}.",
        f"- Tables: {build['index']['scalars']:,} scalars, {build['index']['tokens']:,} candidate tokens, {build['index']['contexts']:,} contexts ({build['contexts_by_length']}).",
        f"- Build verification: all {build['verified_contexts']:,} contexts matched the in-memory index and {build['sample_fixtures']} fixtures matched the binary reader.",
        "",
        "## Held-out metrics",
        "",
        "Positions are next-token prediction opportunities after the first token of each Han run on the held-out split. A hit means the actual segmented token appears in the model's ranked candidates; metrics use the same longest-context-first lookup as the app.",
        "",
        "| Split | Utterances | Positions | Coverage | Top-1 | Top-3 | Top-5 | Covered Top-5 |",
        "| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |",
    ]
    for name in ("dev", "test"):
        if name in metrics:
            m = metrics[name]
            lines.append(
                f"| {name} | {m['utterances']:,} | {m['positions']:,} | {pct(m['coverage'])} | "
                f"{pct(m['top1'])} | {pct(m['top3'])} | {pct(m['top5'])} | {pct(m['covered_top5'])} |"
            )
    lines += [
        "",
        "## Sample predictions",
        "",
        "| Context | Candidates |",
        "| --- | --- |",
    ]
    for sample in samples:
        lines.append(f"| {sample['context']} | {format_candidates(sample['candidates'])} |")
    lines += [
        "",
        "## Comparison with the built-in Wikipedia character model",
        "",
        "The built-in model predicts only single characters from Wikipedia text. The examples below",
        "show the old top-5 candidates from `WIKIMEDIA-MERGED-REPORT.md` next to the new phrase model.",
        "",
        "| Context | Built-in Wikipedia model | New dialogue phrase model |",
        "| --- | --- | --- |",
    ]
    for item in old_vs_new:
        lines.append(f"| {item['context']} | {format_candidates(item['old'])} | {format_candidates(item['new'])} |")
    lines += [
        "",
        "## Limits",
        "",
        "- The dialogue corpora are much smaller than Wikipedia and cover film/TV dialogue, open-domain chat and everyday example sentences; other domains (work, technical, regional slang) remain underrepresented.",
        "- Word boundaries come from maximum-matching with the Rime `pinyin_simp` dictionary; unknown words fall back to single characters.",
        "- Metrics are token-level on held-out corpus splits, not real user chat or real-device keystroke measurements.",
        "- The pack is optional: the built-in Wikipedia model remains available and is the fallback if a pack is deleted.",
        "- Pack redistribution requires preserving `NOTICE.txt`, `LICENSE-APACHE-2.0.txt` and `LICENSE-CC-BY-2.0-FR.txt`; no original sentences are included in the index.",
        "",
    ]
    args.out_md.parent.mkdir(parents=True, exist_ok=True)
    args.out_md.write_text("\n".join(lines), encoding="utf-8")
    print(json.dumps({"metrics": metrics, "old_vs_new": old_vs_new}, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
