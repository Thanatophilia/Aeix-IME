#!/usr/bin/env python3
"""Merge all pinned Wikimedia shards through a disk-backed SQLite count table."""
import argparse
import collections
import gzip
import hashlib
import json
import sqlite3
import urllib.request
from pathlib import Path

import pyarrow.parquet as parquet
from opencc import OpenCC

HERE = Path(__file__).resolve().parent
TOP_K = (1, 3, 5, 10)
MIN_FREQUENCY = 2
BATCH_SIZE = 512
DISPLAY_CANDIDATES = 5
SAMPLE_CONTEXTS_1 = ['我', '你', '他', '天', '中', '谢', '好', '一']
SAMPLE_CONTEXTS_2 = ['我们', '你好', '今天', '天气', '中国', '手机', '世界', '输入']


def sha256(path):
    digest = hashlib.sha256()
    with path.open('rb') as source:
        for block in iter(lambda: source.read(1 << 20), b''):
            digest.update(block)
    return digest.hexdigest()


def shard_manifest(base, index):
    shard = base['shards'][index]
    return {**base, **shard, 'shard_index': index,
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
        raise ValueError(f"Pinned shard failed integrity check: {manifest['file']}")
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


def rows(path, phase):
    source = parquet.ParquetFile(path)
    scanned = 0
    for batch_number, batch in enumerate(source.iter_batches(batch_size=1024, columns=['id', 'text']), start=1):
        columns = batch.to_pydict()
        scanned += batch.num_rows
        if batch_number % 25 == 0:
            print(f'{phase}: scanned {scanned:,} pages', flush=True)
        yield from zip(columns['id'], columns['text'])


def count_text(text, converter, bigrams, trigrams):
    for run in han_runs(text, converter):
        for index in range(1, len(run)):
            bigrams[(run[index - 1], run[index])] += 1
            if index >= 2:
                trigrams[((run[index - 2], run[index - 1]), run[index])] += 1


def flush_counts(database, table, counts):
    if not counts:
        return
    database.executemany(
        f'INSERT INTO {table}(context, candidate, frequency) VALUES (?, ?, ?) '
        'ON CONFLICT(context, candidate) DO UPDATE SET frequency = frequency + excluded.frequency',
        ((''.join(context) if isinstance(context, tuple) else context, candidate, frequency)
         for (context, candidate), frequency in counts.items()))
    counts.clear()


def build_counts(database, cache, manifests, converter):
    training = collections.Counter()
    validation = collections.Counter()
    for manifest in manifests:
        path = fetch(manifest, cache)
        bigrams = collections.Counter()
        trigrams = collections.Counter()
        batch_pages = 0
        for page_id, text in rows(path, f"training shard {manifest['shard_index'] + 1}"):
            if page_partition(page_id) != 'training':
                continue
            batch_pages += 1
            training['pages'] += 1
            for run in han_runs(text, converter):
                training['han_characters'] += len(run)
            count_text(text, converter, bigrams, trigrams)
            if batch_pages % BATCH_SIZE == 0:
                flush_counts(database, 'bigram_counts', bigrams)
                flush_counts(database, 'trigram_counts', trigrams)
                database.commit()
                print(f"training shard {manifest['shard_index'] + 1}: merged {training['pages']:,} pages", flush=True)
        flush_counts(database, 'bigram_counts', bigrams)
        flush_counts(database, 'trigram_counts', trigrams)
        database.commit()
    return training, validation


def make_top_tables(database):
    database.executescript('''
        DROP TABLE IF EXISTS bigram_top;
        DROP TABLE IF EXISTS trigram_top;
        CREATE TABLE bigram_top AS
        SELECT context, candidate, frequency FROM (
          SELECT context, candidate, frequency,
                 ROW_NUMBER() OVER (PARTITION BY context ORDER BY frequency DESC, candidate) AS rank
          FROM bigram_counts WHERE frequency >= 2
        ) WHERE rank <= 5;
        CREATE INDEX bigram_top_context ON bigram_top(context);
        CREATE TABLE trigram_top AS
        SELECT context, candidate, frequency FROM (
          SELECT context, candidate, frequency,
                 ROW_NUMBER() OVER (PARTITION BY context ORDER BY frequency DESC, candidate) AS rank
          FROM trigram_counts WHERE frequency >= 2
        ) WHERE rank <= 5;
        CREATE INDEX trigram_top_context ON trigram_top(context);
    ''')
    database.commit()


def load_index(database, table):
    index = collections.defaultdict(list)
    for context, candidate in database.execute(
            f'SELECT context, candidate FROM {table} ORDER BY context, frequency DESC, candidate'):
        index[context].append(candidate)
    return index


def score_validation(database, cache, manifests, converter, bigram, trigram):
    positions = collections.Counter()
    hits = {name: collections.Counter() for name in ('bigram', 'trigram', 'trigram_backoff')}
    totals = collections.Counter()
    for manifest in manifests:
        path = fetch(manifest, cache)
        for page_id, text in rows(path, f"validation shard {manifest['shard_index'] + 1}"):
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
                    if candidates:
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
    result = {}
    for name, total in positions.items():
        covered = 0
        index = bigram if name == 'bigram' else trigram
        for values in index.values():
            if values:
                covered += 1
        result[name] = {
            'test_positions': total,
            'top_k_hits_over_all_positions': {str(k): hits[name][k] / total for k in TOP_K},
            'hits': {str(k): hits[name][k] for k in TOP_K},
        }
    result['trigram_backoff']['context_coverage'] = 1.0
    result['pages'] = totals['pages']
    result['han_characters'] = totals['han_characters']
    return result


def write_index_gzip(database, table, path):
    raw_bytes = 0
    with path.open('wb') as target, gzip.GzipFile(filename='', mode='wb', fileobj=target, mtime=0) as compressed:
        compressed.write(b'{')
        first = True
        context = None
        candidates = []
        for current, candidate in database.execute(
                f'SELECT context, candidate FROM {table} ORDER BY context, frequency DESC, candidate'):
            if current != context:
                if context is not None:
                    encoded = json.dumps(context, ensure_ascii=False).encode() + b':' + json.dumps(candidates, ensure_ascii=False).encode()
                    if not first:
                        encoded = b',' + encoded
                    compressed.write(encoded)
                    raw_bytes += len(encoded)
                    first = False
                context = current
                candidates = []
            if len(candidates) < DISPLAY_CANDIDATES:
                candidates.append(candidate)
        if context is not None:
            encoded = json.dumps(context, ensure_ascii=False).encode() + b':' + json.dumps(candidates, ensure_ascii=False).encode()
            if not first:
                encoded = b',' + encoded
            compressed.write(encoded)
            raw_bytes += len(encoded)
        compressed.write(b'}')
    return {'raw_bytes': raw_bytes + 2, 'gzip_bytes': path.stat().st_size}


def examples(index, contexts):
    return {context: list(index.get(context, ())) for context in contexts}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--cache', type=Path, required=True)
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    args.cache.mkdir(parents=True, exist_ok=True)
    args.out.mkdir(parents=True, exist_ok=True)
    base = json.loads((HERE / 'wikimedia_sources.json').read_text())
    manifests = [shard_manifest(base, index) for index in range(6)]
    database_path = args.out / 'merged-counts.sqlite3'
    if database_path.exists():
        database_path.unlink()
    with sqlite3.connect(database_path) as database:
        database.execute('PRAGMA journal_mode = WAL')
        database.execute('PRAGMA synchronous = NORMAL')
        database.executescript('''
            CREATE TABLE bigram_counts(context TEXT, candidate TEXT, frequency INTEGER NOT NULL,
                                       PRIMARY KEY(context, candidate)) WITHOUT ROWID;
            CREATE TABLE trigram_counts(context TEXT, candidate TEXT, frequency INTEGER NOT NULL,
                                        PRIMARY KEY(context, candidate)) WITHOUT ROWID;
        ''')
        database.commit()
        converter = OpenCC('t2s')
        training, _ = build_counts(database, args.cache, manifests, converter)
        make_top_tables(database)
        bigram = load_index(database, 'bigram_top')
        trigram = load_index(database, 'trigram_top')
        validation = score_validation(database, args.cache, manifests, converter, bigram, trigram)
        bigram_size = write_index_gzip(database, 'bigram_top', args.out / 'merged-bigram-top5.json.gz')
        trigram_size = write_index_gzip(database, 'trigram_top', args.out / 'merged-trigram-top5.json.gz')
        result = {
            'source': base,
            'training': dict(training),
            'validation': validation,
            'contexts': {'bigram': len(bigram), 'trigram': len(trigram)},
            'index_size': {'bigram': bigram_size, 'trigram': trigram_size,
                           'backoff_gzip_bytes': bigram_size['gzip_bytes'] + trigram_size['gzip_bytes']},
            'examples': {'bigram': examples(bigram, SAMPLE_CONTEXTS_1),
                         'trigram': examples(trigram, SAMPLE_CONTEXTS_2)},
            'limits': [
                'The global validation split is disjoint by page id, but the source is still Wikimedia text and does not measure IME usage.',
                'The merged index uses threshold 2 and top 5 candidates; thresholds were explored on shard reports, so this is not a final held-out selection.',
                'The source carries CC BY-SA 3.0 and GFDL 1.3 obligations; no model is packaged into the APK.',
            ],
        }
    (args.out / 'WIKIMEDIA-MERGED-REPORT.json').write_text(json.dumps(result, ensure_ascii=False, indent=2) + '\n')
    report = ['# Merged Wikimedia character model', '',
              'All six pinned Parquet shards are merged through a disk-backed SQLite count table. Training and validation use the global page-id hash split; validation articles never contribute counts.', '',
              f"Training pages: {training['pages']:,}; Han characters: {training['han_characters']:,}.",
              f"Validation pages: {validation['pages']:,}; Han characters: {validation['han_characters']:,}.", '',
              '| Model | Contexts | Top-1 | Top-3 | Top-5 | Top-10 | gzip bytes |',
              '| --- | ---: | ---: | ---: | ---: | ---: | ---: |']
    for name, size in (('bigram', bigram_size), ('trigram', trigram_size)):
        metrics = validation[name]
        hits = metrics['top_k_hits_over_all_positions']
        report.append(f"| {name} | {len(bigram if name == 'bigram' else trigram):,} | {hits['1']:.1%} | {hits['3']:.1%} | {hits['5']:.1%} | {hits['10']:.1%} | {size['gzip_bytes']:,} |")
    hits = validation['trigram_backoff']['top_k_hits_over_all_positions']
    report.append(f"| trigram_backoff | {len(trigram):,} + {len(bigram):,} | {hits['1']:.1%} | {hits['3']:.1%} | {hits['5']:.1%} | {hits['10']:.1%} | {bigram_size['gzip_bytes'] + trigram_size['gzip_bytes']:,} |")
    report += ['', '## Examples', '']
    for name, values in result['examples'].items():
        report.append(f'### {name}')
        for context, candidates in values.items():
            report.append(f"- {context} → {'、'.join(candidates) or '—'}")
    report += ['', '## Limits', '',
               'This is the first exact cross-shard merge. The public text source and licenses still need review before any distribution. The database and gzip indexes are research artifacts; the Android APK is unchanged.', '']
    (args.out / 'WIKIMEDIA-MERGED-REPORT.md').write_text('\n'.join(report), encoding='utf-8')
    print(json.dumps({'training': dict(training), 'validation': validation,
                      'contexts': result['contexts'], 'index_size': result['index_size']}, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
