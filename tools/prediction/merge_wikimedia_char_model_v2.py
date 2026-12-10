#!/usr/bin/env python3
"""Exact external-memory merge of all pinned Wikimedia character shards."""
import argparse
import collections
import gzip
import hashlib
import io
import json
from pathlib import Path
import urllib.request

import pyarrow.parquet as parquet
from opencc import OpenCC

HERE = Path(__file__).resolve().parent
BUCKETS = 32
TOP_K = (1, 3, 5, 10)
MIN_FREQUENCY = 2
DISPLAY_CANDIDATES = 5
SAMPLE_CONTEXTS_1 = ['我', '你', '他', '天', '中', '谢', '好', '一']
SAMPLE_CONTEXTS_2 = ['我们', '你好', '今天', '天气', '中国', '手机', '世界', '输入']


def sha256(path):
    value = hashlib.sha256()
    with path.open('rb') as source:
        for block in iter(lambda: source.read(1 << 20), b''):
            value.update(block)
    return value.hexdigest()


def manifest_for(base, index):
    shard = base['shards'][index]
    return {**base, **shard, 'shard_index': index,
            'url': (f"https://huggingface.co/datasets/{base['dataset']}/resolve/"
                    f"{base['revision']}/{base['config']}/{shard['file']}?download=true")}


def fetch(manifest, cache):
    path = cache / manifest['file']
    if not path.exists():
        request = urllib.request.Request(manifest['url'], headers={'User-Agent': 'Aeix-Wikimedia-external-merge'})
        with urllib.request.urlopen(request, timeout=600) as response, path.open('wb') as output:
            while block := response.read(1 << 20):
                output.write(block)
    if path.stat().st_size != manifest['bytes'] or sha256(path) != manifest['sha256']:
        raise ValueError(f"SHA-256/size mismatch for {manifest['file']}")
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
    source = parquet.ParquetFile(path)
    seen = 0
    for number, batch in enumerate(source.iter_batches(batch_size=1024, columns=['id', 'text']), start=1):
        columns = batch.to_pydict()
        seen += batch.num_rows
        if number % 25 == 0:
            print(f'{phase}: scanned {seen:,} pages', flush=True)
        yield from zip(columns['id'], columns['text'])


def count_text(text, converter, bigrams, trigrams, character_total):
    for run in han_runs(text, converter):
        character_total[0] += len(run)
        for index in range(1, len(run)):
            bigrams[(run[index - 1], run[index])] += 1
            if index >= 2:
                trigrams[(run[index - 2] + run[index - 1], run[index])] += 1


def context_bucket(context):
    return int.from_bytes(hashlib.sha256(context.encode('utf-8')).digest()[:2], 'big') % BUCKETS


def gzip_text(path):
    raw = path.open('wb')
    compressed = gzip.GzipFile(filename='', mode='wb', fileobj=raw, compresslevel=6, mtime=0)
    return io.TextIOWrapper(compressed, encoding='utf-8', newline='\n')


def write_shard_buckets(scratch, kind, shard_index, counts):
    handles = []
    try:
        for bucket in range(BUCKETS):
            handles.append(gzip_text(scratch / f'{kind}-{shard_index:02d}-{bucket:02d}.tsv.gz'))
        for (context, candidate), frequency in counts.items():
            bucket = context_bucket(context)
            handles[bucket].write(f'{context}\t{candidate}\t{frequency}\n')
    finally:
        for handle in handles:
            handle.close()


def read_merged_bucket(scratch, kind, bucket):
    counts = collections.defaultdict(collections.Counter)
    for shard in range(6):
        path = scratch / f'{kind}-{shard:02d}-{bucket:02d}.tsv.gz'
        with gzip.open(path, 'rt', encoding='utf-8') as source:
            for line in source:
                context, candidate, frequency = line.rstrip('\n').split('\t')
                counts[context][candidate] += int(frequency)
    index = {}
    for context, candidates in counts.items():
        top = tuple(candidate for candidate, frequency in candidates.most_common(10)
                    if frequency >= MIN_FREQUENCY)[:DISPLAY_CANDIDATES]
        if top:
            index[context] = top
    return index


def merge_kind(scratch, kind):
    merged = {}
    for bucket in range(BUCKETS):
        merged.update(read_merged_bucket(scratch, kind, bucket))
        print(f'merged {kind} bucket {bucket + 1}/{BUCKETS}', flush=True)
    return merged


def write_index_gzip(index, path):
    raw_bytes = 2
    with path.open('wb') as target, gzip.GzipFile(filename='', mode='wb', fileobj=target, mtime=0) as compressed:
        compressed.write(b'{')
        for number, context in enumerate(sorted(index)):
            if number:
                compressed.write(b',')
            encoded = json.dumps(context, ensure_ascii=False).encode('utf-8') + b':' + json.dumps(index[context], ensure_ascii=False).encode('utf-8')
            compressed.write(encoded)
            raw_bytes += len(encoded) + (1 if number else 0)
        compressed.write(b'}')
    return {'raw_bytes': raw_bytes, 'gzip_bytes': path.stat().st_size}


def score_validation(cache, manifests, converter, bigram, trigram):
    positions = collections.Counter()
    hits = {name: collections.Counter() for name in ('bigram', 'trigram', 'trigram_backoff')}
    totals = collections.Counter()
    for manifest in manifests:
        path = fetch(manifest, cache)
        for page_id, text in page_rows(path, f"validation shard {manifest['shard_index'] + 1}"):
            if page_partition(page_id) != 'validation':
                continue
            totals['pages'] += 1
            for run in han_runs(text, converter):
                totals['han_characters'] += len(run)
                for index in range(1, len(run)):
                    previous = run[index - 1]
                    expected = run[index]
                    candidates = bigram.get(previous, ())
                    positions['bigram'] += 1
                    for k in TOP_K:
                        if expected in candidates[:k]:
                            hits['bigram'][k] += 1
                    if index < 2:
                        continue
                    context = run[index - 2:index]
                    candidates = trigram.get(context, ())
                    positions['trigram'] += 1
                    for k in TOP_K:
                        if expected in candidates[:k]:
                            hits['trigram'][k] += 1
                    fallback = candidates or bigram.get(previous, ())
                    positions['trigram_backoff'] += 1
                    for k in TOP_K:
                        if expected in fallback[:k]:
                            hits['trigram_backoff'][k] += 1
    result = {'pages': totals['pages'], 'han_characters': totals['han_characters']}
    for name, total in positions.items():
        result[name] = {
            'test_positions': total,
            'context_coverage': 1.0 if name in ('bigram', 'trigram_backoff') else None,
            'top_k_hits_over_all_positions': {str(k): hits[name][k] / total for k in TOP_K},
            'hits': {str(k): hits[name][k] for k in TOP_K},
        }
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--cache', type=Path, required=True)
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    args.cache.mkdir(parents=True, exist_ok=True)
    args.out.mkdir(parents=True, exist_ok=True)
    scratch = args.out / 'count-buckets'
    scratch.mkdir(exist_ok=True)
    base = json.loads((HERE / 'wikimedia_sources.json').read_text())
    manifests = [manifest_for(base, index) for index in range(6)]
    converter = OpenCC('t2s')
    training = collections.Counter()
    for manifest in manifests:
        path = fetch(manifest, args.cache)
        bigrams = collections.Counter()
        trigrams = collections.Counter()
        characters = [0]
        pages = 0
        for page_id, text in page_rows(path, f"training shard {manifest['shard_index'] + 1}"):
            if page_partition(page_id) != 'training':
                continue
            pages += 1
            count_text(text, converter, bigrams, trigrams, characters)
        write_shard_buckets(scratch, 'bigram', manifest['shard_index'], bigrams)
        write_shard_buckets(scratch, 'trigram', manifest['shard_index'], trigrams)
        training['pages'] += pages
        training['han_characters'] += characters[0]
        print(f"wrote shard {manifest['shard_index'] + 1}: {pages:,} pages", flush=True)
    bigram = merge_kind(scratch, 'bigram')
    trigram = merge_kind(scratch, 'trigram')
    validation = score_validation(args.cache, manifests, converter, bigram, trigram)
    bigram_size = write_index_gzip(bigram, args.out / 'merged-bigram-top5.json.gz')
    trigram_size = write_index_gzip(trigram, args.out / 'merged-trigram-top5.json.gz')
    result = {
        'source': base,
        'training': dict(training),
        'validation': validation,
        'contexts': {'bigram': len(bigram), 'trigram': len(trigram)},
        'index_size': {'bigram': bigram_size, 'trigram': trigram_size,
                       'backoff_gzip_bytes': bigram_size['gzip_bytes'] + trigram_size['gzip_bytes']},
        'examples': {
            'bigram': {context: list(bigram.get(context, ())) for context in SAMPLE_CONTEXTS_1},
            'trigram': {context: list(trigram.get(context, ())) for context in SAMPLE_CONTEXTS_2},
        },
        'limits': [
            'The global validation split is disjoint by page id, but the source is still Wikimedia text and does not measure IME usage.',
            'Threshold 2 and top 5 are fixed research parameters; they were explored on shard reports and need an independent final test.',
            'The source carries CC BY-SA 3.0 and GFDL 1.3 obligations; no model is packaged into the APK.',
        ],
    }
    (args.out / 'WIKIMEDIA-MERGED-REPORT.json').write_text(json.dumps(result, ensure_ascii=False, indent=2) + '\n')
    report = ['# Merged Wikimedia character model', '',
              'All six pinned shards are counted separately, partitioned into 32 deterministic context buckets, and merged bucket by bucket. Global article IDs determine disjoint training and validation sets.', '',
              f"Training pages: {training['pages']:,}; Han characters: {training['han_characters']:,}.",
              f"Validation pages: {validation['pages']:,}; Han characters: {validation['han_characters']:,}.", '',
              '| Model | Contexts | Top-1 | Top-3 | Top-5 | Top-10 | gzip bytes |',
              '| --- | ---: | ---: | ---: | ---: | ---: | ---: |']
    for name, size in (('bigram', bigram_size), ('trigram', trigram_size)):
        metric = validation[name]
        hit = metric['top_k_hits_over_all_positions']
        report.append(f"| {name} | {len(bigram if name == 'bigram' else trigram):,} | {hit['1']:.1%} | {hit['3']:.1%} | {hit['5']:.1%} | {hit['10']:.1%} | {size['gzip_bytes']:,} |")
    hit = validation['trigram_backoff']['top_k_hits_over_all_positions']
    report.append(f"| trigram_backoff | {len(trigram):,} + {len(bigram):,} | {hit['1']:.1%} | {hit['3']:.1%} | {hit['5']:.1%} | {hit['10']:.1%} | {bigram_size['gzip_bytes'] + trigram_size['gzip_bytes']:,} |")
    report += ['', '## Examples', '']
    for name, values in result['examples'].items():
        report.append(f'### {name}')
        for context, candidates in values.items():
            report.append(f"- {context} → {'、'.join(candidates) or '—'}")
    report += ['', '## Limits', '', 'The merged files are research artifacts. Source attribution and CC BY-SA/GFDL review are required before distribution. The Android APK is unchanged.', '']
    (args.out / 'WIKIMEDIA-MERGED-REPORT.md').write_text('\n'.join(report), encoding='utf-8')
    print(json.dumps({'training': dict(training), 'validation': validation, 'contexts': result['contexts'], 'index_size': result['index_size']}, ensure_ascii=False, indent=2), flush=True)


if __name__ == '__main__':
    main()

