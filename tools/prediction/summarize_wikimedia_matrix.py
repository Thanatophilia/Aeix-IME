#!/usr/bin/env python3
"""Summarize downloaded per-shard Wikimedia reports without rewriting them."""
import argparse
import json
import re
from pathlib import Path

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--input', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    reports = sorted(args.input.glob('wikimedia-character-model-feasibility-shard-*/wikimedia-char-results.json'))
    if len(reports) != 6:
        raise SystemExit(f'expected six shard results, found {len(reports)}')
    values = [json.loads(path.read_text()) for path in reports]
    rows = []
    for value in values:
        result = value['min_frequency_sweep']['2']
        rows.append({
            'shard': value['source']['shard_index'],
            'file': value['source']['file'],
            'bytes': value['shard']['bytes'],
            'training_pages': value['shard']['training_pages'],
            'validation_pages': value['shard']['validation_pages'],
            'training_han_characters': value['shard']['training_han_characters'],
            'validation_han_characters': value['shard']['validation_han_characters'],
            'trigram_contexts': result['trigram_contexts'],
            'trigram_backoff_coverage': result['trigram_backoff']['context_coverage'],
            'trigram_backoff_top5': result['trigram_backoff']['top_k_hits_over_all_positions']['5'],
            'top5_gzip_bytes': (result['index_size_proxy']['trigram']['top5_gzip_bytes'] +
                                result['index_size_proxy']['bigram']['top5_gzip_bytes']),
        })
    total = {
        'shards': 6,
        'source_bytes': sum(row['bytes'] for row in rows),
        'training_pages': sum(row['training_pages'] for row in rows),
        'validation_pages': sum(row['validation_pages'] for row in rows),
        'training_han_characters': sum(row['training_han_characters'] for row in rows),
        'validation_han_characters': sum(row['validation_han_characters'] for row in rows),
        'sum_of_per_shard_top5_gzip_proxies': sum(row['top5_gzip_bytes'] for row in rows),
        'trigram_backoff_top5_min': min(row['trigram_backoff_top5'] for row in rows),
        'trigram_backoff_top5_max': max(row['trigram_backoff_top5'] for row in rows),
        'trigram_backoff_top5_mean': sum(row['trigram_backoff_top5'] for row in rows) / len(rows),
        'trigram_backoff_coverage_min': min(row['trigram_backoff_coverage'] for row in rows),
        'trigram_backoff_coverage_max': max(row['trigram_backoff_coverage'] for row in rows),
    }
    output = {'total': total, 'shards': rows, 'limits': [
        'Per-shard metrics use separate models and separate validation articles; they are not an exact merged-corpus score.',
        'Summing per-shard compressed indexes overcounts contexts shared between shards; a merged model needs a separate external-memory aggregation pass.',
        'The source contains CC BY-SA 3.0 and GFDL 1.3 obligations; no derived data is packaged.',
    ]}
    args.output.write_text(json.dumps(output, ensure_ascii=False, indent=2) + '\n')
    lines = ['# Six-shard Wikimedia character evaluation', '',
             'Each shard was evaluated independently with the same disjoint article hashing, OpenCC conversion, trigram plus bigram backoff, and frequency threshold 2.', '',
             '| Shard | Train pages | Validation pages | Trigram contexts | Backoff coverage | Backoff top-5 | Top-5 gzip proxy |',
             '| ---: | ---: | ---: | ---: | ---: | ---: | ---: |']
    for row in rows:
        lines.append(f"| {row['shard'] + 1} | {row['training_pages']:,} | {row['validation_pages']:,} | {row['trigram_contexts']:,} | {row['trigram_backoff_coverage']:.1%} | {row['trigram_backoff_top5']:.1%} | {row['top5_gzip_bytes']:,} bytes |")
    lines += ['', '## Aggregate bounds', '',
              f"- Parquet bytes across six shards: {total['source_bytes']:,}",
              f"- Training pages: {total['training_pages']:,}; validation pages: {total['validation_pages']:,}",
              f"- Training Han characters: {total['training_han_characters']:,}; validation Han characters: {total['validation_han_characters']:,}",
              f"- Sum of per-shard top-5 gzip proxies: {total['sum_of_per_shard_top5_gzip_proxies']:,} bytes (upper bound before deduplicating shared contexts)",
              f"- Backoff top-5 across shards: {total['trigram_backoff_top5_min']:.1%}–{total['trigram_backoff_top5_max']:.1%}, mean {total['trigram_backoff_top5_mean']:.1%}",
              f"- Backoff coverage across shards: {total['trigram_backoff_coverage_min']:.1%}–{total['trigram_backoff_coverage_max']:.1%}", '',
              'These are per-shard bounds, not a merged-model accuracy score. A final model must aggregate counts across all shards, split articles into train/validation at the global page-id level, and run an independent final test. Review the license obligations before distribution.', '']
    args.output.with_suffix('.md').write_text('\n'.join(lines), encoding='utf-8')

if __name__ == '__main__':
    main()
