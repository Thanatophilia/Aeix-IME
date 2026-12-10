#!/usr/bin/env python3
"""Merge pinned character counts exactly; score a previously unused page split."""
import argparse
import collections
import contextlib
import gzip
import hashlib
import io
import json
from pathlib import Path
import urllib.request

HERE = Path(__file__).resolve().parent
BUCKETS = 32
TOP_K = (1, 3, 5)
MIN_FREQUENCY = 2
DISPLAY_CANDIDATES = 5
KINDS = ('bigram', 'trigram')
MODEL_NAMES = (*KINDS, 'trigram_backoff')
EXAMPLES = {'bigram': ('我', '你', '他', '天', '中', '谢', '好', '一'),
            'trigram': ('我们', '你好', '今天', '天气', '中国', '手机', '世界', '输入')}


def sha256(path):
    digest = hashlib.sha256()
    with path.open('rb') as source:
        for block in iter(lambda: source.read(1 << 20), b''):
            digest.update(block)
    return digest.hexdigest()


def manifest_for(base, index):
    shard = base['shards'][index]
    return {**shard, 'shard_index': index,
            'url': (f"https://huggingface.co/datasets/{base['dataset']}/resolve/"
                    f"{base['revision']}/{base['config']}/{shard['file']}?download=true")}


def fetch(manifest, cache):
    path = cache / manifest['file']
    if not path.exists():
        request = urllib.request.Request(manifest['url'], headers={'User-Agent': 'Aeix-Wikimedia-merge'})
        with urllib.request.urlopen(request, timeout=600) as response, path.open('wb') as output:
            while block := response.read(1 << 20):
                output.write(block)
    if path.stat().st_size != manifest['bytes'] or sha256(path) != manifest['sha256']:
        raise ValueError(f"SHA-256/size mismatch for {manifest['file']}")
    return path


def page_partition(page_id):
    bucket = hashlib.sha256(page_id.encode('utf-8')).digest()[0] % 5
    return {0: 'validation', 1: 'training', 2: 'test'}.get(bucket)


def is_han(char):
    value = ord(char)
    return 0x3400 <= value <= 0x9fff or 0x20000 <= value <= 0x2fa1f


def han_runs(text, converter):
    start = None
    simplified = converter.convert(text)
    for index, char in enumerate(simplified):
        if is_han(char):
            if start is None:
                start = index
        elif start is not None:
            yield simplified[start:index]
            start = None
    if start is not None:
        yield simplified[start:]


def page_rows(path, phase):
    import pyarrow.parquet as parquet
    source = parquet.ParquetFile(path)
    seen = 0
    for number, batch in enumerate(source.iter_batches(batch_size=1024, columns=['id', 'text']), 1):
        columns = batch.to_pydict()
        seen += batch.num_rows
        if number % 25 == 0:
            print(f'{phase}: scanned {seen:,} pages', flush=True)
        yield from zip(columns['id'], columns['text'])


def count_text(text, converter, bigrams, trigrams):
    characters = 0
    for run in han_runs(text, converter):
        characters += len(run)
        for index in range(1, len(run)):
            bigrams[(run[index - 1], run[index])] += 1
            if index >= 2:
                trigrams[(run[index - 2:index], run[index])] += 1
    return characters


def context_bucket(context):
    return int.from_bytes(hashlib.sha256(context.encode('utf-8')).digest()[:2], 'big') % BUCKETS


@contextlib.contextmanager
def gzip_text(path):
    with path.open('wb') as raw:
        with gzip.GzipFile(filename='', mode='wb', fileobj=raw, compresslevel=6, mtime=0) as zipped:
            with io.TextIOWrapper(zipped, encoding='utf-8', newline='\n') as text:
                yield text


def bucket_path(root, phase, kind, shard, bucket):
    return root / f'{phase}-{kind}-{shard:02d}-{bucket:02d}.tsv.gz'


def write_shard_buckets(root, phase, kind, shard, counts):
    with contextlib.ExitStack() as stack:
        handles = [stack.enter_context(gzip_text(bucket_path(root, phase, kind, shard, bucket)))
                   for bucket in range(BUCKETS)]
        # Keep frequency-one entries: another shard can raise them above the global threshold.
        for (context, candidate), frequency in counts.items():
            handles[context_bucket(context)].write(f'{context}\t{candidate}\t{frequency}\n')


def read_bucket(root, phase, kind, bucket, shard_count):
    counts = collections.defaultdict(collections.Counter)
    for shard in range(shard_count):
        with gzip.open(bucket_path(root, phase, kind, shard, bucket), 'rt', encoding='utf-8') as source:
            for line in source:
                context, candidate, frequency = line.rstrip('\n').split('\t')
                counts[context][candidate] += int(frequency)
    return counts


def candidates_for(counts):
    ranked = sorted(counts.items(), key=lambda item: (-item[1], item[0]))
    return tuple(candidate for candidate, frequency in ranked
                 if frequency >= MIN_FREQUENCY)[:DISPLAY_CANDIDATES]


def merge_kind(root, kind, shard_count):
    index = {}
    for bucket in range(BUCKETS):
        counts = read_bucket(root, 'training', kind, bucket, shard_count)
        for context, candidates in counts.items():
            if top := candidates_for(candidates):
                index[context] = top
        print(f'merged {kind} bucket {bucket + 1}/{BUCKETS}', flush=True)
    return index


def score_bucket(truth, index, fallback=None):
    totals = collections.Counter()
    for context, expected in truth.items():
        candidates = index.get(context, ())
        if not candidates and fallback is not None:
            candidates = fallback.get(context[-1], ())
        for candidate, frequency in expected.items():
            totals['positions'] += frequency
            totals['covered'] += frequency if candidates else 0
            for k in TOP_K:
                totals[f'hit_{k}'] += frequency if candidate in candidates[:k] else 0
    return totals


def score_test(root, bigram, trigram, shard_count):
    totals = {name: collections.Counter() for name in MODEL_NAMES}
    for kind, index in (('bigram', bigram), ('trigram', trigram)):
        for bucket in range(BUCKETS):
            truth = read_bucket(root, 'test', kind, bucket, shard_count)
            totals[kind].update(score_bucket(truth, index))
            if kind == 'trigram':
                totals['trigram_backoff'].update(score_bucket(truth, index, bigram))
    result = {}
    for name, counts in totals.items():
        positions = counts['positions']
        result[name] = {
            'test_positions': positions, 'covered_positions': counts['covered'],
            'context_coverage': counts['covered'] / positions if positions else 0.0,
            'top_k_hits_over_all_positions': {
                str(k): counts[f'hit_{k}'] / positions if positions else 0.0 for k in TOP_K},
            'hits': {str(k): counts[f'hit_{k}'] for k in TOP_K},
        }
    return result


def write_index_gzip(index, path):
    raw_bytes = 2
    with path.open('wb') as target, gzip.GzipFile(filename='', mode='wb', fileobj=target, mtime=0) as zipped:
        zipped.write(b'{')
        for number, context in enumerate(sorted(index)):
            if number:
                zipped.write(b',')
            encoded = (json.dumps(context, ensure_ascii=False) + ':' +
                       json.dumps(index[context], ensure_ascii=False)).encode('utf-8')
            zipped.write(encoded)
            raw_bytes += len(encoded) + bool(number)
        zipped.write(b'}')
    return {'raw_bytes': raw_bytes, 'gzip_bytes': path.stat().st_size, 'sha256': sha256(path)}


def count_shard(base, shard_index, cache, out, converter):
    manifest = manifest_for(base, shard_index)
    path = fetch(manifest, cache)
    metadata = {'shard': manifest, 'dataset_revision': base['revision'],
                'normalization': base['opencc']}
    for phase in ('training', 'test'):
        bigrams, trigrams = collections.Counter(), collections.Counter()
        totals = collections.Counter({'pages': 0, 'han_characters': 0})
        for page_id, text in page_rows(path, f'{phase} shard {shard_index + 1}'):
            if page_partition(page_id) == phase:
                totals['pages'] += 1
                totals['han_characters'] += count_text(text, converter, bigrams, trigrams)
        write_shard_buckets(out, phase, 'bigram', shard_index, bigrams)
        write_shard_buckets(out, phase, 'trigram', shard_index, trigrams)
        metadata[phase] = dict(totals)
        print(f"wrote {phase} shard {shard_index + 1}: {totals['pages']:,} pages", flush=True)
        del bigrams, trigrams
    (out / f'shard-{shard_index:02d}.json').write_text(
        json.dumps(metadata, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')


def merge_all(base, counts, out):
    shard_count = len(base['shards'])
    training, testing = collections.Counter(), collections.Counter()
    for index in range(shard_count):
        metadata = json.loads((counts / f'shard-{index:02d}.json').read_text(encoding='utf-8'))
        if (metadata['shard'] != manifest_for(base, index) or
                metadata['dataset_revision'] != base['revision'] or
                metadata['normalization'] != base['opencc']):
            raise ValueError(f'Mismatched shard metadata: {index}')
        training.update(metadata['training'])
        testing.update(metadata['test'])
    bigram = merge_kind(counts, 'bigram', shard_count)
    trigram = merge_kind(counts, 'trigram', shard_count)
    metrics = score_test(counts, bigram, trigram, shard_count)
    sizes = {kind: write_index_gzip(index, out / f'merged-{kind}-top5.json.gz')
             for kind, index in (('bigram', bigram), ('trigram', trigram))}
    source_keys = ('dataset', 'revision', 'config', 'split', 'dataset_examples_total',
                   'dataset_text_license', 'dataset_card', 'upstream_source', 'opencc', 'shards')
    result = {
        'source': {key: base[key] for key in source_keys if key in base},
        'parameters': {'minimum_global_frequency': MIN_FREQUENCY, 'candidates_per_context': DISPLAY_CANDIDATES,
                       'tie_break': 'ascending Unicode code point',
                       'page_partition': 'SHA256(UTF-8 page id).digest()[0] % 5: 1=training, 0=validation (unused), 2=final test, 3/4=unused'},
        'training': dict(training), 'test': {**dict(testing), **metrics},
        'contexts': {'bigram': len(bigram), 'trigram': len(trigram)},
        'index_size': {**sizes, 'backoff_gzip_bytes': sum(size['gzip_bytes'] for size in sizes.values())},
        'examples': {kind: {context: list(index.get(context, ())) for context in EXAMPLES[kind]}
                     for kind, index in (('bigram', bigram), ('trigram', trigram))},
        'limits': [
            'Only the approximately 20% training page split contributes counts; all six physical shards are read. This is not training on 100% of the corpus.',
            'Frequency 2 and top 5 were chosen using earlier validation results. Final test page ids belong to a different, previously unused split.',
            'Page ids are disjoint; near-duplicate article text has not been deduplicated across splits.',
            'Wikimedia encyclopedia text does not measure messaging quality or Android runtime latency.',
            'Candidate frequencies are corpus occurrence counts. Predictions are single characters, not whole-word completions.',
            'Preserve Wikimedia attribution and license information before distributing a derived index. No model is added to the APK by this evaluation.',
        ],
    }
    (out / 'WIKIMEDIA-MERGED-REPORT.json').write_text(
        json.dumps(result, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    report = ['# Wikimedia 六分片全局字符联想评估', '',
              '六个数据文件全部读取；仅约 20% 的训练文章贡献计数。先跨片合并原始频次，再按全局频次 ≥2 保留每个上下文前 5 个字。频次相同时按 Unicode 顺序排序。', '',
              f"训练：{training['pages']:,} 篇文章，{training['han_characters']:,} 个汉字。",
              f"独立测试：{testing['pages']:,} 篇文章，{testing['han_characters']:,} 个汉字。",
              '文章 ID 经 SHA-256 固定分组；测试文章未参与训练和先前阈值调参。', '',
              '| 模型 | 上下文数 | 有候选覆盖率 | Top-1 | Top-3 | Top-5 | gzip 字节 |',
              '| --- | ---: | ---: | ---: | ---: | ---: | ---: |']
    for name in MODEL_NAMES:
        metric = metrics[name]
        hit = metric['top_k_hits_over_all_positions']
        contexts = len(bigram) if name == 'bigram' else len(trigram)
        size = sizes[name]['gzip_bytes'] if name in KINDS else result['index_size']['backoff_gzip_bytes']
        report.append(f"| {name} | {contexts:,} | {metric['context_coverage']:.2%} | {hit['1']:.2%} | {hit['3']:.2%} | {hit['5']:.2%} | {size:,} |")
    report += ['', '覆盖率表示测试位置能查到至少一个候选；命中率的分母包含无候选的位置。二字模型为空时回退到一字模型，不填充非空但不足五项的列表。bigram 在连续汉字段第 2 字起评估，trigram 和回退模型从第 3 字起评估，分母略有不同。', '',
               '## 样例', '']
    for kind, contexts in result['examples'].items():
        for context, candidates in contexts.items():
            report.append(f"- {kind}：{context} → {'、'.join(candidates) or '—'}")
    report += ['', '## 边界', ''] + [f'- {limit}' for limit in result['limits']]
    report += ['', f"来源：[固定版本数据卡]({base['dataset_card']})。", '']
    (out / 'WIKIMEDIA-MERGED-REPORT.md').write_text('\n'.join(report), encoding='utf-8')
    print(json.dumps({key: result[key] for key in ('training', 'test', 'contexts', 'index_size')},
                     ensure_ascii=False, indent=2), flush=True)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--phase', choices=('count', 'merge'), required=True)
    parser.add_argument('--cache', type=Path)
    parser.add_argument('--counts', type=Path)
    parser.add_argument('--out', type=Path, required=True)
    parser.add_argument('--shard-index', type=int)
    args = parser.parse_args()
    base = json.loads((HERE / 'wikimedia_sources.json').read_text(encoding='utf-8'))
    args.out.mkdir(parents=True, exist_ok=True)
    if args.phase == 'count':
        if args.cache is None or args.shard_index not in range(len(base['shards'])):
            parser.error('count requires --cache and a valid --shard-index')
        from opencc import OpenCC
        args.cache.mkdir(parents=True, exist_ok=True)
        count_shard(base, args.shard_index, args.cache, args.out, OpenCC('t2s'))
    else:
        if args.counts is None:
            parser.error('merge requires --counts')
        merge_all(base, args.counts, args.out)


if __name__ == '__main__':
    main()
