#!/usr/bin/env python3
"""Post-hoc diagnostic: compare boundary heuristics, not held-out accuracy."""
import argparse
import collections
import heapq
import json
import random
import subprocess
from pathlib import Path

import build

POLICIES = ('all_splits', 'unique_only', 'dominant_frequency')
PROBES = [('你好','像'),('你好','运'),('你好','久'),('我','国'),('了','机'),
          ('谢谢','你'),('今天','晚上'),('天气','预报'),('我们','可以')]

def add(heaps, left, right, score, words):
    heap = heaps.setdefault(left, [])
    item = (score, words[right], right)
    if len(heap) < build.MAX_CANDIDATES:
        heapq.heappush(heap, item)
    elif item > heap[0]:
        heapq.heapreplace(heap, item)

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--cache', type=Path, required=True)
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    manifest = build.sources(args.cache)
    words = build.read_words(args.cache / manifest['vocabulary']['file'])
    variants = {p: {} for p in POLICIES}
    counts = collections.Counter()
    proc = subprocess.Popen([str(args.out.resolve() / 'export-grammar'),
                             str(args.cache / manifest['grammar']['file'])],
                            stdout=subprocess.PIPE, text=True, encoding='ascii')
    try:
        for line in proc.stdout:
            hx, raw = line.split()
            key = build.decode(bytes.fromhex(hx))
            if not build.han(key):
                continue
            splits = [(key[:i], key[i:]) for i in range(1, len(key))
                      if key[:i] in words and key[i:] in words]
            if not splits:
                continue
            score = int(raw)
            for left, right in splits:
                add(variants['all_splits'], left, right, score, words)
            if len(splits) == 1:
                left, right = splits[0]
                add(variants['unique_only'], left, right, score, words)
                add(variants['dominant_frequency'], left, right, score, words)
            else:
                ordered = sorted(splits, key=lambda pair: words[pair[0]] * words[pair[1]], reverse=True)
                best, runner = ordered[:2]
                if words[best[0]] * words[best[1]] >= 4 * words[runner[0]] * words[runner[1]]:
                    add(variants['dominant_frequency'], *best, score, words)
                    counts['dominant_ambiguous_keys_retained'] += 1
                else:
                    counts['dominant_ambiguous_keys_rejected'] += 1
        if proc.wait():
            raise RuntimeError('export failed')
    except BaseException:
        proc.kill()
        proc.wait()
        raise
    ranked = {p: {c: [(w, s) for s, _, w in sorted(h, reverse=True)]
                  for c, h in sorted(heaps.items())}
              for p, heaps in variants.items()}
    # Detect regressions in this independent policy comparison's baseline.
    with (args.out / 'ranked-pairs.tsv').open(encoding='utf-8') as audit:
        expected = collections.defaultdict(list)
        for line in audit:
            context, word, score = line.rstrip().split(chr(9))
            expected[context].append((word, int(score)))
    assert ranked['all_splits'] == dict(expected)
    head = sorted(words, key=lambda word: (-words[word], word))[:1000]
    summary = {}
    for policy, entries in ranked.items():
        top10 = {c: [w for w, _ in items[:10]] for c, items in entries.items()}
        summary[policy] = {
            'contexts': len(entries),
            'pairs': sum(map(len, entries.values())),
            'top_1000_context_coverage': sum(w in entries for w in head) / len(head),
            'examples': {c: top10.get(c, []) for c in build.EXAMPLES},
            'diagnostic_top10_probe_presence': {f'{c} → {w}': w in top10.get(c, []) for c, w in PROBES},
        }
    rng = random.Random(4706)
    contexts = rng.sample(sorted(ranked['all_splits']), 100)
    summary['random_context_audit'] = {
        c: {p: [w for w, _ in ranked[p].get(c, [])[:10]] for p in POLICIES}
        for c in contexts}
    summary['counts'] = counts
    (args.out / "boundary-comparison.json").write_text(json.dumps(summary, ensure_ascii=False, indent=2) + chr(10))
    lines = ['# Boundary-policy diagnostic', '',
             'Post-hoc comparison prompted by the first run; this is not held-out prediction accuracy.', '',
             '- all_splits: keep every vocabulary-valid split.',
             '- unique_only: keep a key only when exactly one vocabulary-valid split exists.',
             '- dominant_frequency: keep a unique split, or the split whose Essay frequency product is at least 4 times that of its runner-up. This is a heuristic, not recovered segmentation.', '',
             '| Policy | Contexts | Pairs | Top 1,000 coverage |',
             '| --- | ---: | ---: | ---: |']
    for p in POLICIES:
        s = summary[p]
        lines.append(f'| {p} | {s["contexts"]:,} | {s["pairs"]:,} | {s["top_1000_context_coverage"]:.1%} |')
    lines += ['', '| Context | All splits | Unique only | Dominant frequency |',
              '| --- | --- | --- | --- |']
    for c in build.EXAMPLES:
        rows = ['、'.join(summary[p]['examples'][c]) or '—' for p in POLICIES]
        lines.append('| ' + c + ' | ' + ' | '.join(rows) + ' |')
    lines += ['', '## Diagnostic probes', '',
              'These probes illustrate observed failure modes and ordinary relations; they do not define a general accuracy score.', '',
              '| Pair present in top 10 | All | Unique | Dominant |',
              '| --- | --- | --- | --- |']
    for c, w in PROBES:
        key = f'{c} → {w}'
        rows = ['yes' if summary[p]['diagnostic_top10_probe_presence'][key] else 'no' for p in POLICIES]
        lines.append('| ' + key + ' | ' + ' | '.join(rows) + ' |')
    lines += ['', '## Limits', '',
              'Frequency products favor common words and may discard valid rare word boundaries. Unique-only filtering also removes genuine alternate continuations. Neither policy can identify a uniquely valid vocabulary split that is nevertheless a fragment of a single lexical word. Model wording and segmentation quality still need review. See boundary-comparison.json for a deterministic 100-context audit. No alternate policy is installed in the APK.', '']
    (args.out / "BOUNDARY-COMPARISON.md").write_text(chr(10).join(lines), encoding="utf-8")
    print(json.dumps({p: {k: v for k, v in summary[p].items() if k not in ('examples',)} for p in POLICIES}, ensure_ascii=False, indent=2))

if __name__ == '__main__':
    main()
