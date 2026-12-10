import collections
import contextlib
import gzip
import hashlib
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import merge_wikimedia_char_model as model


class IdentityConverter:
    def convert(self, text):
        return text


def page_ids(phase, number):
    result = []
    for index in range(10000):
        value = f'fixture-{index}'
        if model.page_partition(value) == phase:
            result.append(value)
            if len(result) == number:
                return result
    raise AssertionError('Not enough fixture ids')


class MergedModelTest(unittest.TestCase):
    def test_final_test_is_disjoint_from_prior_training_and_validation(self):
        for index in range(1000):
            page_id = str(index)
            original = hashlib.sha256(page_id.encode()).digest()[0] % 5
            phase = model.page_partition(page_id)
            self.assertEqual(phase, {0: 'validation', 1: 'training', 2: 'test'}.get(original))
        self.assertEqual(len(set(page_ids('test', 20)) & set(page_ids('training', 20))), 0)
        self.assertEqual(len(set(page_ids('test', 20)) & set(page_ids('validation', 20))), 0)

    def test_counting_stops_at_punctuation_latin_and_article_boundaries(self):
        bigrams, trigrams = collections.Counter(), collections.Counter()
        self.assertEqual(model.count_text('我爱你，天气hello中𠀀', IdentityConverter(), bigrams, trigrams), 7)
        model.count_text('他', IdentityConverter(), bigrams, trigrams)
        self.assertEqual(bigrams, {('我', '爱'): 1, ('爱', '你'): 1, ('天', '气'): 1, ('中', '𠀀'): 1})
        self.assertEqual(trigrams, {('我爱', '你'): 1})

    def test_global_pruning_preserves_cross_shard_singletons_and_sums_frequencies(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            # The globally winning candidate is not the winner in either shard.
            counts = ({('我', '们'): 1, ('我', '的'): 2, ('跨', '片'): 1},
                      {('我', '们'): 2, ('我', '好'): 3, ('你', '呀'): 1, ('跨', '片'): 1})
            for shard, values in enumerate(counts):
                model.write_shard_buckets(root, 'training', 'bigram', shard, values)
            merged = model.read_bucket(root, 'training', 'bigram', model.context_bucket('我'), 2)
            self.assertEqual(merged['我']['们'], 3)
            with contextlib.redirect_stdout(io.StringIO()):
                index = model.merge_kind(root, 'bigram', 2)
            self.assertEqual(index['我'], ('们', '好', '的'))
            self.assertNotIn('你', index)
            self.assertEqual(index['跨'], ('片',))

    def test_ties_are_independent_of_counter_insertion_order(self):
        first = collections.Counter({'的': 2, '好': 2, '们': 2, '稀': 1})
        second = collections.Counter(dict(reversed(list(first.items()))))
        self.assertEqual(model.candidates_for(first), ('们', '好', '的'))
        self.assertEqual(model.candidates_for(first), model.candidates_for(second))

    def test_top_five_is_enforced_after_frequency_ranking(self):
        counts = collections.Counter({chr(0x4e00 + index): index + 1 for index in range(12)})
        self.assertEqual(len(model.candidates_for(counts)), 5)
        self.assertEqual(model.candidates_for(counts)[0], chr(0x4e00 + 11))

    def test_score_uses_occurrence_weights_and_counts_uncovered_positions(self):
        truth = {'我爱': collections.Counter({'你': 4, '他': 1}),
                 '天气': collections.Counter({'好': 3}), '陌生': collections.Counter({'字': 2})}
        direct = model.score_bucket(truth, {'我爱': ('你',)})
        fallback = model.score_bucket(truth, {'我爱': ('你',)}, {'气': ('好',), '爱': ('他',)})
        self.assertEqual(direct['positions'], 10)
        self.assertEqual(direct['covered'], 5)
        self.assertEqual(direct['hit_1'], 4)
        self.assertEqual(fallback['covered'], 8)
        self.assertEqual(fallback['hit_1'], 7)
        # A present trigram list wins even when the bigram predicts another candidate.
        self.assertEqual(fallback['hit_3'], 7)

    def test_empty_test_has_zero_coverage_without_division_error(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            for kind in model.KINDS:
                model.write_shard_buckets(root, 'test', kind, 0, {})
            metrics = model.score_test(root, {}, {}, 1)
            self.assertEqual(metrics['trigram_backoff']['context_coverage'], 0)
            self.assertEqual(metrics['bigram']['test_positions'], 0)

    def test_compressed_export_round_trip_hash_size_and_determinism(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            first, second = root / 'a.gz', root / 'b.gz'
            index = {'𠀀': ('你', '好'), '我': ('们',)}
            metadata = model.write_index_gzip(index, first)
            model.write_index_gzip(dict(reversed(list(index.items()))), second)
            raw = gzip.decompress(first.read_bytes())
            self.assertEqual(json.loads(raw), {'𠀀': ['你', '好'], '我': ['们']})
            self.assertEqual(metadata['raw_bytes'], len(raw))
            self.assertEqual(metadata['gzip_bytes'], len(first.read_bytes()))
            self.assertEqual(metadata['sha256'], hashlib.sha256(first.read_bytes()).hexdigest())
            self.assertEqual(first.read_bytes(), second.read_bytes())

    def test_fetch_rejects_corrupt_pinned_file(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            (root / 'fixture').write_bytes(b'bad')
            with self.assertRaisesRegex(ValueError, 'SHA-256/size mismatch'):
                model.fetch({'file': 'fixture', 'bytes': 3, 'sha256': 'wrong'}, root)

    def test_end_to_end_count_merge_and_independent_score(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            source, counts, out = (root / part for part in ('source', 'counts', 'out'))
            for directory in (source, counts, out):
                directory.mkdir()
            ids = {phase: page_ids(phase, 2) for phase in ('training', 'test', 'validation')}
            rows = {
                'part-0': [(ids['training'][0], '我爱你，爱你好，我好'),
                           (ids['test'][0], '我爱你，陌生字'),
                           (ids['validation'][0], '禁止泄漏' * 3)],
                'part-1': [(ids['training'][1], '我爱他，爱你好，我好'),
                           (ids['test'][1], '我你好，我好人，爱你好'),
                           (ids['validation'][1], '禁止泄漏' * 3)],
            }
            shards = []
            for filename in rows:
                payload = filename.encode()
                (source / filename).write_bytes(payload)
                shards.append({'file': filename, 'bytes': len(payload),
                               'sha256': hashlib.sha256(payload).hexdigest()})
            base = {'dataset': 'fixture', 'revision': 'fixed', 'config': 'zh',
                    'opencc': {'package': 'identity', 'version': '1'}, 'shards': shards,
                    'dataset_card': 'https://example.org/fixture'}
            with patch.object(model, 'page_rows', side_effect=lambda path, phase: iter(rows[path.name])), contextlib.redirect_stdout(io.StringIO()):
                for shard in range(2):
                    model.count_shard(base, shard, source, counts, IdentityConverter())
                result = model.merge_all(base, counts, out)
            self.assertEqual(result['training'], {'pages': 2, 'han_characters': 16})
            self.assertEqual(result['test']['pages'], 2)
            self.assertEqual(result['test']['han_characters'], 15)
            bigram = result['test']['bigram']
            self.assertEqual(bigram['test_positions'], 10)
            self.assertEqual(bigram['context_coverage'], 0.7)
            self.assertEqual(bigram['hits'], {'1': 5, '3': 6, '5': 6})
            trigram = result['test']['trigram']
            self.assertEqual(trigram['test_positions'], 5)
            self.assertEqual(trigram['hits']['1'], 1)
            self.assertEqual(result['test']['trigram_backoff']['hits']['1'], 3)
            exported = json.loads(gzip.decompress((out / 'merged-trigram-top5.json.gz').read_bytes()))
            self.assertEqual(exported, {'爱你': ['好']})
            self.assertTrue((out / 'WIKIMEDIA-MERGED-REPORT.md').exists())
            (counts / 'shard-00.json').write_text('{}')
            with self.assertRaises((KeyError, ValueError)):
                model.merge_all(base, counts, out)

    def test_real_parquet_reader(self):
        try:
            import pyarrow as arrow
            import pyarrow.parquet as parquet
        except ImportError:
            self.skipTest('PyArrow is installed in the cloud evaluation workflow')
        with tempfile.TemporaryDirectory() as name:
            path = Path(name) / 'fixture.parquet'
            parquet.write_table(arrow.table({'id': ['a', 'b'], 'text': ['你好', '天气']}), path)
            self.assertEqual(list(model.page_rows(path, 'fixture')), [('a', '你好'), ('b', '天气')])


if __name__ == '__main__':
    unittest.main()
