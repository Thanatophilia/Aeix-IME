#!/usr/bin/env python3
"""Build a held-out character n-gram feasibility sample from pinned Wikimedia text."""
import argparse
import collections
import gzip
import hashlib
import json
import urllib.request
from pathlib import Path


HERE = Path(__file__).resolve().parent
TOP_K = (1, 3, 5, 10)
MIN_FREQUENCIES = (1, 2, 5, 10)
DISPLAY_CANDIDATES = 5
SAMPLE_CONTEXTS_1 = ['我', '你', '他', '天', '中', '谢', '好', '一']
SAMPLE_CONTEXTS_2 = ['我们', '你好', '今天', '天气', '中国', '手机', '世界', '输入']

def sha256(path):
    digest = hashlib.sha256()
    with path.open('rb') as source:
        for block in iter(lambda: source.read(1 << 20), b''):
            digest.update(block)
    return digest.hexdigest()

def fetch(manifest, cache):
    path = cache / manifest['file']
    if not path.exists():
        request = urllib.request.Request(manifest['url'], headers={'User-Agent':'Aeix-Wikimedia-character-evaluation'})
        with urllib.request.urlopen(request, timeout=300) as response, path.open('wb') as output:
            while block := response.read(1 << 20):
                output.write(block)
    if path.stat().st_size != manifest['bytes'] or sha256(path) != manifest['sha256']:
        raise ValueError('Pinned Wikimedia Parquet shard failed its size/SHA-256 check')
    return path

def is_han(char):
    value = ord(char)
    return 0x3400 <= value <= 0x9fff or 0x20000 <= value <= 0x2fa1f

def han_runs(text, converter):
    simplified = converter.convert(text)
    start = None
    for index, char in enumerate(simplified):
        if is_han(char):
            if start is None:
                start = index
        elif start is not None:
            yield simplified[start:index]
            start = None
    if start is not None:
        yield simplified[start:]

def page_partition(page_id):
    bucket = hashlib.sha256(page_id.encode('utf-8')).digest()[0] % 5
    return 'validation' if bucket == 0 else 'training' if bucket == 1 else None

def page_rows(path, phase):
    import pyarrow.parquet as parquet

    source = parquet.ParquetFile(path)
    rows_seen = 0
    for batch_number, batch in enumerate(source.iter_batches(batch_size=1024, columns=['id', 'text']), start=1):
        columns = batch.to_pydict()
        rows_seen += batch.num_rows
        if batch_number % 25 == 0:
            print(f'{phase}: scanned {rows_seen:,} pages', flush=True)
        yield from zip(columns['id'], columns['text'])

def add_training(text, converter, bigrams, trigrams, totals):
    totals['pages'] += 1
    for run in han_runs(text, converter):
        totals['han_characters'] += len(run)
        for index in range(1, len(run)):
            bigrams[run[index - 1]][run[index]] += 1
            if index >= 2:
                trigrams[(run[index - 2], run[index - 1])][run[index]] += 1

def add_validation(text, converter, bigrams, trigrams, totals):
    han_characters = 0
    for run in han_runs(text, converter):
        han_characters += len(run)
        for index in range(1, len(run)):
            bigrams[run[index - 1]][run[index]] += 1
            if index >= 2:
                trigrams[(run[index - 2], run[index - 1])][run[index]] += 1
    totals['han_characters'] += han_characters
    return han_characters

def candidate_map(counts, min_frequency):
    result = {}
    for context, values in counts.items():
        candidates = tuple(candidate for candidate, count in values.most_common(10)
                           if count >= min_frequency)
        if candidates:
            result[context] = candidates
    return result

def score(validation, ranked, fallback=None):
    positions = covered = 0
    hits = collections.Counter()
    for context, expected_counts in validation.items():
        candidates = ranked.get(context)
        if candidates is None and fallback is not None:
            fallback_key = context[-1]
            candidates = fallback.get(fallback_key)
        total = sum(expected_counts.values())
        positions += total
        if not candidates:
            continue
        covered += total
        for k in TOP_K:
            predicted = set(candidates[:k])
            hits[k] += sum(count for character, count in expected_counts.items()
                           if character in predicted)
    return {
        'test_positions': positions,
        'covered_positions': covered,
        'context_coverage': covered / positions if positions else 0,
        'top_k_hits_over_all_positions': {
            str(k): hits[k] / positions if positions else 0 for k in TOP_K},
        'top_k_hits_when_context_covered': {
            str(k): hits[k] / covered if covered else 0 for k in TOP_K},
    }

def top_examples(index, contexts):
    output = {}
    for context in contexts:
        key = tuple(context) if len(context) == 2 else context
        output[context] = [[candidate, count]
                           for candidate, count in index.get(key, collections.Counter()).most_common(12)]
    return output

def ranked_examples(index, contexts):
    return {context: list(index.get(tuple(context) if len(context) == 2 else context, ()))
            for context in contexts}

def compressed_index_size(index):
    compact = {''.join(context) if isinstance(context, tuple) else context: candidates[:DISPLAY_CANDIDATES]
               for context, candidates in sorted(index.items(), key=lambda row: row[0])}
    raw = json.dumps(compact, ensure_ascii=False, separators=(',', ':')).encode('utf-8')
    return {f'top{DISPLAY_CANDIDATES}_json_bytes': len(raw),
            f'top{DISPLAY_CANDIDATES}_gzip_bytes': len(gzip.compress(raw, mtime=0))}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--cache', type=Path, required=True)
    parser.add_argument('--out', type=Path, required=True)
    parser.add_argument('--shard', type=int, default=0, choices=range(6))
    args = parser.parse_args()
    args.cache.mkdir(parents=True, exist_ok=True)
    args.out.mkdir(parents=True, exist_ok=True)
    manifest = json.loads((HERE / 'wikimedia_sources.json').read_text())
    shard = manifest['shards'][args.shard]
    manifest = {**manifest, **shard}
    manifest['url'] = (f"https://huggingface.co/datasets/{manifest['dataset']}/resolve/"
                       f"{manifest['revision']}/{manifest['config']}/{manifest['file']}?download=true")
    manifest['shard_index'] = args.shard
    path = fetch(manifest, args.cache)
    from opencc import OpenCC
    converter = OpenCC('t2s')
    bigrams = collections.defaultdict(collections.Counter)
    trigrams = collections.defaultdict(collections.Counter)
    train = collections.Counter()
    rows = page_rows(path, 'training')
    for page_id, text in rows:
        if page_partition(page_id) == 'training':
            add_training(text, converter, bigrams, trigrams, train)
    validation = collections.Counter()
    validation_bigrams = collections.defaultdict(collections.Counter)
    validation_trigrams = collections.defaultdict(collections.Counter)
    for page_id, text in page_rows(path, 'validation'):
        if page_partition(page_id) == 'validation':
            add_validation(text, converter, validation_bigrams, validation_trigrams, validation)
            validation['pages'] += 1
    pruning = {}
    pruned_examples = {}
    for min_frequency in MIN_FREQUENCIES:
        bigram_ranked = candidate_map(bigrams, min_frequency)
        trigram_ranked = candidate_map(trigrams, min_frequency)
        pruning[str(min_frequency)] = {
            'bigram_contexts': len(bigram_ranked),
            'trigram_contexts': len(trigram_ranked),
            'bigram': score(validation_bigrams, bigram_ranked),
            'trigram': score(validation_trigrams, trigram_ranked),
            'trigram_backoff': score(validation_trigrams, trigram_ranked, bigram_ranked),
            'index_size_proxy': {
                'bigram': compressed_index_size(bigram_ranked),
                'trigram': compressed_index_size(trigram_ranked),
            },
        }
        if min_frequency == 10:
            pruned_examples = {
                'bigram': ranked_examples(bigram_ranked, SAMPLE_CONTEXTS_1),
                'trigram': ranked_examples(trigram_ranked, SAMPLE_CONTEXTS_2),
            }
    results = {
        'source': manifest,
        'shard': {
            'bytes': path.stat().st_size,
            'sha256': sha256(path),
            'parquet_rows': parquet.ParquetFile(path).metadata.num_rows,
            'training_pages': train['pages'],
            'training_han_characters': train['han_characters'],
            'validation_pages': validation['pages'],
            'validation_han_characters': validation['han_characters'],
        },
        'training_unique_contexts': {
            'bigram': len(bigrams),
            'trigram': len(trigrams),
            'trigram_backoff': len(trigrams) + len(bigrams),
        },
        'min_frequency_sweep': pruning,
        'validation': {model: pruning['1'][model] for model in ('bigram', 'trigram', 'trigram_backoff')},
        'index_size_proxy': pruning['1']['index_size_proxy'],
        'examples': {
            'bigram': top_examples(bigrams, SAMPLE_CONTEXTS_1),
            'trigram': top_examples(trigrams, SAMPLE_CONTEXTS_2),
        },
        'pruned_examples_min_frequency_10': pruned_examples,
        'evaluation_limits': [
            'This uses a deterministic 20% sample of one Parquet shard for training and a disjoint 20% for validation; it is not the complete Chinese Wikipedia snapshot.',
            'The validation split holds out article ids, but is still the same Wikipedia domain and does not measure IME usage or writing quality.',
            'Character bigrams/trigrams avoid segmentation but can predict characters inside words; results do not represent next-word accuracy.',
            f'Top-{DISPLAY_CANDIDATES} JSON/gzip sizes contain candidate strings without counts and are format proxies, not APK delta or SQLite measurements.',
            'Bigram scoring includes the second character in each Han run; trigram and backoff scoring use only positions with two preceding Han characters.',
            'CC BY-SA 3.0 and GFDL source obligations need review before redistributing a derived index.',
        ],
    }
    (args.out / 'wikimedia-char-results.json').write_text(json.dumps(results, ensure_ascii=False, indent=2) + '\n')
    report = [
        '# Simplified character n-gram feasibility',
        '',
        f"Source: Wikimedia Wikipedia 2023-11-01 Chinese dataset. Shard {args.shard + 1} of 6 is evaluated. The data card lists CC BY-SA 3.0 and GFDL 1.3.",
        '',
        f"Shard: {manifest['file']} ({path.stat().st_size:,} bytes), SHA-256 {manifest['sha256']}.",
        '',
        f"Pages: {train['pages']:,} train / {validation['pages']:,} validation. Training characters: {train['han_characters']:,}; validation characters: {validation['han_characters']:,}.",
        '',
        'A stable SHA-256 hash of each page id assigns 20% of pages to training and a disjoint 20% to validation; the other 60% are skipped. Training uses OpenCC t2s conversion and counts only adjacent Han characters inside each uninterrupted Han run.',
        '',
        f'| Model | Contexts | Context coverage | Top-1 | Top-3 | Top-5 | Top-10 | Top-{DISPLAY_CANDIDATES} index gzip proxy |',
        '| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |',
    ]
    result_metrics = results['validation']
    for model in ('bigram', 'trigram', 'trigram_backoff'):
        metric = result_metrics[model]
        size_key = 'bigram' if model == 'bigram' else 'trigram'
        size = results['index_size_proxy'][size_key][f'top{DISPLAY_CANDIDATES}_gzip_bytes']
        if model == 'trigram_backoff':
            size += results['index_size_proxy']['bigram'][f'top{DISPLAY_CANDIDATES}_gzip_bytes']
        hits = metric['top_k_hits_over_all_positions']
        context_key = f'{size_key}_contexts' if model != 'trigram_backoff' else 'trigram_contexts'
        report.append(
            f"| {model} | {pruning['1'][context_key]:,} | "
            f"{metric['context_coverage']:.1%} | {hits['1']:.1%} | {hits['3']:.1%} | "
            f"{hits['5']:.1%} | {hits['10']:.1%} | {size:,} bytes |")
    report += ['', '## Frequency pruning', '',
               '| Minimum count | Trigram contexts | Trigram coverage | Trigram top-5 | Backoff coverage | Backoff top-5 | Top-5 index gzip proxy |',
               '| ---: | ---: | ---: | ---: | ---: | ---: | ---: |']
    for minimum, item in pruning.items():
        backoff_size = (item['index_size_proxy']['trigram'][f'top{DISPLAY_CANDIDATES}_gzip_bytes'] +
                        item['index_size_proxy']['bigram'][f'top{DISPLAY_CANDIDATES}_gzip_bytes'])
        report.append(
            f"| {minimum} | {item['trigram_contexts']:,} | "
            f"{item['trigram']['context_coverage']:.1%} | "
            f"{item['trigram']['top_k_hits_over_all_positions']['5']:.1%} | "
            f"{item['trigram_backoff']['context_coverage']:.1%} | "
            f"{item['trigram_backoff']['top_k_hits_over_all_positions']['5']:.1%} | "
            f"{backoff_size:,} bytes |")
    report += ['', '## Common contexts', '']
    for model in ('bigram', 'trigram'):
        report.append(f"### {model}")
        for context, candidates in results['examples'][model].items():
            shown = '、'.join(f'{word}（{count}）' for word, count in candidates) or '—'
            report.append(f'- {context} → {shown}')
        report.append('')
    report += ['', f'### Examples after count threshold 10 (top {DISPLAY_CANDIDATES})']
    for model in ('bigram', 'trigram'):
        report.append(f'#### {model}')
        for context, candidates in results['pruned_examples_min_frequency_10'][model].items():
            report.append(f'- {context} → {"、".join(candidates[:DISPLAY_CANDIDATES]) or "—"}')
        report.append('')
    report += [
        '## Interpretation',
        '',
        f"This held-out article split tests whether character-level statistics generalize to unseen Wikipedia pages, not whether users will like the predictions. A candidate ranked highly can still be an awkward continuation. Bigram scoring includes the second character in each Han run; trigram and backoff use only positions with two preceding characters. The index-size column stores the top {DISPLAY_CANDIDATES} candidate strings without counts and is a JSON gzip proxy, not a packaged database estimate. Frequency thresholds are exploratory choices measured on the same validation split; the chosen threshold needs an independent final test.",
        '',
        'The full snapshot contains 1,384,748 pages across six files and 2.79 GB of uncompressed text. This sampled single-shard run is only a first feasibility slice; repeat across all shards before deciding size, coverage or production quality.',
        '',
        'The source is explicitly licensed CC BY-SA 3.0 and GFDL 1.3. Keep source attribution and review both terms before distributing derived data; do not mark the model as BSD-only.',
        '',
        'Exact source and OpenCC versions are in wikimedia_sources.json. No APK code or data was changed.',
        '',
    ]
    (args.out / 'WIKIMEDIA-CHAR-REPORT.md').write_text('\n'.join(report), encoding='utf-8')
    print(json.dumps({
        'training_pages': train['pages'],
        'validation_pages': validation['pages'],
        'training_unique_contexts': results['training_unique_contexts'],
        'validation': results['validation'],
        'index_size_proxy': results['index_size_proxy'],
        'frequency_sweep': {key: {
            'trigram_contexts': value['trigram_contexts'],
            'trigram_context_coverage': value['trigram']['context_coverage'],
            'trigram_top5': value['trigram']['top_k_hits_over_all_positions']['5'],
            'trigram_gzip_bytes': value['index_size_proxy']['trigram'][f'top{DISPLAY_CANDIDATES}_gzip_bytes'],
            'backoff_context_coverage': value['trigram_backoff']['context_coverage'],
            'backoff_top5': value['trigram_backoff']['top_k_hits_over_all_positions']['5'],
        } for key, value in pruning.items()},
    }, ensure_ascii=False, indent=2))

if __name__ == '__main__':
    main()
