#!/usr/bin/env python3
"""Inspect word-boundary-preserving UD Chinese corpora without packaging data."""
import argparse
import collections
import hashlib
import json
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
CONTEXTS = {
    'Simplified Chinese': ['我', '我们', '你', '今天', '天气', '喜欢', '中国', '谢谢'],
    'Traditional Chinese': ['我', '我們', '你', '今天', '天氣', '喜歡', '中國', '謝謝'],
    'Mixed scripts': ['我', '我们', '我們', '今天', '天气', '天氣'],
}
MAX_NEXT_WORDS = 12

def digest(path):
    value = hashlib.sha256()
    with path.open('rb') as source:
        for block in iter(lambda: source.read(1 << 20), b''):
            value.update(block)
    return value.hexdigest()

def fetch(source, cache):
    path = cache / source['file']
    if not path.exists():
        url = (f"https://raw.githubusercontent.com/{source['repo']}/"
               f"{source['commit']}/{source['file']}")
        request = urllib.request.Request(url, headers={'User-Agent': 'Aeix-UD-data-evaluation'})
        with urllib.request.urlopen(request, timeout=120) as response, path.open('wb') as output:
            while block := response.read(1 << 20):
                output.write(block)
    actual = digest(path)
    if actual != source['sha256']:
        raise ValueError(f"{source['name']}: SHA-256 mismatch: {actual}")
    return path

def is_han_word(value):
    return bool(value) and all(
        char == '〇' or 0x3400 <= ord(char) <= 0x9fff or
        0x20000 <= ord(char) <= 0x2fa1f for char in value)

def parse_conllu(path):
    """Return token and within-sentence adjacent-word counts; punctuation breaks."""
    words = collections.Counter()
    pairs = collections.Counter()
    sentence_count = eligible_tokens = 0
    previous = None
    with path.open(encoding='utf-8') as source:
        for raw in source:
            line = raw.rstrip('\r\n')
            if not line:
                previous = None
                continue
            if line.startswith('#'):
                if line.startswith('# sent_id = '):
                    sentence_count += 1
                continue
            columns = line.split('\t')
            if len(columns) != 10:
                raise ValueError(f"Malformed CoNLL-U line: {line[:100]}")
            token_id, form, upos = columns[0], columns[1], columns[3]
            if '-' in token_id or '.' in token_id:
                continue
            if upos == 'PUNCT' or not is_han_word(form):
                previous = None
                continue
            words[form] += 1
            eligible_tokens += 1
            if previous is not None:
                pairs[(previous, form)] += 1
            previous = form
    return words, pairs, sentence_count, eligible_tokens

def summarize(source, words, pairs, sentence_count, eligible_tokens):
    by_context = collections.defaultdict(list)
    for (context, word), count in pairs.items():
        by_context[context].append((word, count))
    ranked = {context: sorted(values, key=lambda item: (-item[1], item[0]))
              for context, values in by_context.items()}
    examples = {}
    for context in CONTEXTS[source['variant']]:
        examples[context] = ranked.get(context, [])[:MAX_NEXT_WORDS]
    top_contexts = sorted(words, key=lambda word: (-words[word], word))[:1000]
    weighted_coverage = (sum(count for word, count in words.items() if word in ranked) /
                         sum(words.values())) if words else 0
    return {
        'name': source['name'],
        'variant': source['variant'],
        'genre': source['genre'],
        'license': source.get('license'),
        'readme': source.get('readme'),
        'license_url': source.get('license_url'),
        'note': source.get('note'),
        'sha256': source.get('sha256'),
        'bytes': None,
        'sentences': sentence_count,
        'eligible_han_tokens': eligible_tokens,
        'unique_words': len(words),
        'unique_contexts': len(ranked),
        'unique_adjacent_pairs': len(pairs),
        'top_1000_context_coverage': sum(word in ranked for word in top_contexts) / len(top_contexts) if top_contexts else 0,
        'token_weighted_context_coverage': weighted_coverage,
        'examples': examples,
        '_words': words,
        '_pairs': pairs,
    }

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--cache', type=Path, required=True)
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    args.cache.mkdir(parents=True, exist_ok=True)
    args.out.mkdir(parents=True, exist_ok=True)
    sources = json.loads((HERE / 'ud_sources.json').read_text())['sources']
    results = []
    combined_words = collections.Counter()
    combined_pairs = collections.Counter()
    for source in sources:
        path = fetch(source, args.cache)
        words, pairs, sentences, tokens = parse_conllu(path)
        item = summarize(source, words, pairs, sentences, tokens)
        item['bytes'] = path.stat().st_size
        results.append(item)
        combined_words.update(words)
        combined_pairs.update(pairs)
    merged = {
        'name': 'Raw-count merge for diagnostics only',
        'variant': 'Mixed scripts',
        'genre': 'Mixed sources, scripts and held-out splits; not a production recipe',
    }
    merged_result = summarize(
        merged, combined_words, combined_pairs,
        sum(result['sentences'] for result in results),
        sum(result['eligible_han_tokens'] for result in results))
    merged_result.pop('_words')
    merged_result.pop('_pairs')
    for result in results:
        result.pop('_words')
        result.pop('_pairs')
    output = {
        'sources': results,
        'raw_count_merge': merged_result,
        'limits': [
            'The sources use different scripts and domains; their counts should not be pooled without a normalization and weighting study.',
            'CFL, PUD and HK are test-only treebanks. Treating these held-out annotations as app training data would be inappropriate for model evaluation.',
            'High tokenization quality does not establish next-word accuracy. No independently annotated next-word test was used.',
            'A token frequency of 1 is retained in examples; small corpora can produce brittle rare continuations.',
            'CC BY-SA terms and each source text provenance require review before distributing a derived model.',
        ],
    }
    (args.out / 'ud-results.json').write_text(json.dumps(output, ensure_ascii=False, indent=2) + '\n')
    report = [
        '# Word-boundary corpus feasibility',
        '',
        'This report evaluates corpus size and exact word-boundary preservation. It is not an accuracy benchmark or an APK feature.',
        '',
        '| Source | Variant | Genre / split | License | Sentences | Han tokens | Unique words | Unique pairs |',
        '| --- | --- | --- | --- | ---: | ---: | ---: | ---: |',
    ]
    for item in results:
        report.append(
            f"| [{item['name']}]({item['readme']}) | {item['variant']} | {item['genre']} | [{item['license']}]({item['license_url']}) | "
            f"{item['sentences']:,} | {item['eligible_han_tokens']:,} | {item['unique_words']:,} | "
            f"{item['unique_adjacent_pairs']:,} |")
    report += [
        '',
        '## Candidate samples',
        '',
        'Candidates are observed within-source adjacent words, ranked by raw count. They are not predictions from a held-out test and do not prove general-use quality.',
        '',
    ]
    for item in results:
        report += [f"### {item['name']}"]
        for context, candidates in item['examples'].items():
            shown = '、'.join(f'{word}（{count}）' for word, count in candidates) or '—'
            report.append(f'- {context}：{shown}')
        report.append('')
    report += [
        '## Interpretation',
        '',
        'These sources keep token boundaries, so they avoid reconstructing word splits from concatenated model keys. The Simplified Chinese learner corpus is directly script-compatible but only a small learner-essay test set. The larger GSD treebank is Traditional Chinese Wikipedia text. PUD is translated Traditional Chinese test text; HK is Traditional Chinese film and legislative material. A raw merge improves counts on paper but mixes scripts, genres and held-out splits, so it is diagnostic only.',
        '',
        'No single source here is suitable as a complete general-purpose prediction corpus. Use these sets as tokenization and pipeline fixtures, not as the production language model. The next source search should prioritize a larger, licensed Simplified Chinese corpus with reproducible preprocessing and explicit word boundaries. If none is suitable, compare a word-segmented CC-licensed text corpus with a character-level Wikipedia model; keep the two approaches separate.',
        '',
        'Before packaging any derived model, preserve source attribution and verify CC BY-SA obligations and the underlying text rights. A BSD license on a processing script does not change the source-data license.',
        '',
        'Every input file is pinned by commit and SHA-256 in ud_sources.json. See each linked source README for corpus composition, license and citations.',
        '',
    ]
    (args.out / 'WORD-BOUNDARY-REPORT.md').write_text('\n'.join(report), encoding='utf-8')
    print(json.dumps({
        'sources': [{key: value for key, value in item.items() if key != 'examples'} for item in results],
        'report': str(args.out / 'WORD-BOUNDARY-REPORT.md'),
    }, ensure_ascii=False, indent=2))

if __name__ == '__main__':
    main()
