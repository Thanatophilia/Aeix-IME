#!/usr/bin/env python3
"""Inspect pinned high-frequency character n-gram shards; no APK integration."""
import argparse
import collections
import gzip
import hashlib
import json
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
HAN_CONTEXTS = {
    2: ['我', '你', '他', '天', '中', '謝', '好', '一'],
    3: ['我想', '我們', '你好', '今天', '天氣', '中國', '手機', '世界'],
}

def sha256(data):
    return hashlib.sha256(data).hexdigest()

def fetch(sample, cache):
    relative = Path(sample['file'])
    path = cache / f'{relative.parent.name}-{relative.name}'
    if not path.exists():
        request = urllib.request.Request(sample['url'], headers={'User-Agent':'Aeix-character-ngram-evaluation'})
        with urllib.request.urlopen(request, timeout=120) as response, path.open('wb') as output:
            while block := response.read(1 << 20):
                output.write(block)
    data = path.read_bytes()
    if len(data) != sample['size'] or sha256(data) != sample['sha256']:
        raise ValueError(f"pinned shard failed integrity check: {sample['file']}")
    return path, data

def is_han(value):
    return bool(value) and all(
        0x3400 <= ord(char) <= 0x9fff or 0x20000 <= ord(char) <= 0x2fa1f
        for char in value)

def inspect(sample, data):
    candidates = collections.defaultdict(list)
    previous_score = None
    rows = 0
    seen = set()
    for raw in data.decode('utf-8').splitlines():
        fields = raw.split('\t')
        if len(fields) != 2:
            raise ValueError(f"invalid record: {raw!r}")
        key, score_text = fields
        score = int(score_text)
        if len(key) != sample['key_characters'] or not is_han(key) or score <= 0:
            raise ValueError(f"invalid character n-gram: {raw!r}")
        if key in seen:
            raise ValueError(f"duplicate key: {key}")
        if previous_score is not None and score > previous_score:
            raise ValueError("shard is not sorted by descending score")
        previous_score = score
        seen.add(key)
        rows += 1
        context, candidate = key[:-1], key[-1]
        candidates[context].append((candidate, score))
    if rows != 100_000:
        raise ValueError(f"expected 100000 sorted rows, got {rows}")
    examples = {}
    for context in sample['contexts']:
        examples[context] = candidates.get(context, [])[:16]
    return {
        'file': sample['file'],
        'sha256': sample['sha256'],
        'rows': rows,
        'bytes': len(data),
        'gzip_bytes': len(gzip.compress(data, mtime=0)),
        'represented_contexts': len(candidates),
        'median_candidates_per_represented_context': sorted(map(len, candidates.values()))[len(candidates)//2],
        'contexts': len(candidates),
        'examples': examples,
        'minimum_score_in_prefix': previous_score,
    }

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--cache', type=Path, required=True)
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    args.cache.mkdir(parents=True, exist_ok=True)
    args.out.mkdir(parents=True, exist_ok=True)
    manifest = json.loads((HERE / 'character_sources.json').read_text())
    results = []
    for sample in manifest['samples']:
        path, data = fetch(sample, args.cache)
        result = inspect(sample, data)
        result['gzip_bytes'] = len(gzip.compress(data, mtime=0))
        results.append(result)
    output = {
        'source': manifest,
        'samples': results,
        'limits': [
            'Only frequency-ranked first shards were queried; no full-table coverage or Android performance is claimed.',
            'Results are traditional character continuations, not word-level candidates.',
            'No held-out accuracy corpus was used.',
            'The source README claims a Wikipedia dump as input but does not publish the raw dump or enough preprocessing inputs to reproduce these shards end to end.',
            'Data licensing must be reviewed separately from the BSD-licensed source code.',
        ],
    }
    (args.out / 'character-ngram-results.json').write_text(json.dumps(output, ensure_ascii=False, indent=2) + '\n')
    report = [
        '# Character n-gram candidate',
        '',
        'Pinned sample inspection only; not a production data decision.',
        '',
        f"Source commit: {manifest['commit']}",
        '',
        '| N-gram | Rows inspected | Raw bytes | gzip bytes | Contexts represented | Median outputs per context |",
        '| --- | ---: | ---: | ---: | ---: | ---: |',
    ]
    for result in results:
        report.append(
            f"| {result['file']} | {result['rows']:,} | {result['bytes']:,} | "
            f"{result['gzip_bytes']:,} | {result['represented_contexts']:,} | "
            f"{result['median_candidates_per_represented_context']:,} |")
    for result in results:
        report += ['', f"## {result['file']}"]
        for context, values in result['examples'].items():
            shown = '、'.join(f'{word}（{score}）' for word, score in values) or '—'
            report.append(f'- {context} → {shown}')
    report += [
        '',
        'The two-character table predicts one following character from one-character context. The three-character table predicts one following character from the last two committed characters. This matches a next-character interaction and avoids word-boundary reconstruction.',
        '',
        'Only the first globally ranked 100,000 records from each table are included in this check. The full reported corpus contains 4,790,668 bigrams and 52,780,764 trigrams. Prefix-shard size is not a complete APK-size estimate, and context coverage cannot be inferred without inspecting all shards.',
        '',
        'The README states that the source is Chinese Wikipedia and that simplified text was converted to Taiwan Traditional Chinese. Conversion back to Simplified Chinese is lossy. The repository declares BSD 3-Clause for code, but that does not settle rights in the Wikipedia-derived counts. The original dump and intermediate preprocessing files are absent, and the checked-in extraction script only writes trigrams. Treat this as a quality/format reference; do not package it.',
        '',
        'Next: source or regenerate a reproducible Simplified Chinese text corpus with documented CC BY-SA attribution, split it into train/validation text, count character bigrams/trigrams, then inspect top-k quality and Android size/latency before integration.',
        '',
        f"Exact source metadata and input hashes: character_sources.json. Source README: {manifest['readme']}",
        '',
    ]
    (args.out / 'CHARACTER-NGRAM-REPORT.md').write_text('\n'.join(report), encoding='utf-8')
    print(json.dumps({'samples': results}, ensure_ascii=False, indent=2))

if __name__ == '__main__':
    main()
