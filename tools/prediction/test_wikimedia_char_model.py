import collections
import unittest

from evaluate_wikimedia_char_model import add_training, han_runs, page_partition, score


class IdentityConverter:
    @staticmethod
    def convert(text):
        return text


class CharacterModelTest(unittest.TestCase):
    def test_page_partition_is_stable_and_disjoint(self):
        pages = [f'page-{index}' for index in range(1000)]
        assignments = {page: page_partition(page) for page in pages}
        self.assertEqual(assignments, {page: page_partition(page) for page in pages})
        self.assertEqual(set(assignments.values()), {'training', 'validation', None})
        self.assertLess(abs(sum(value == 'training' for value in assignments.values()) - 200), 40)
        self.assertLess(abs(sum(value == 'validation' for value in assignments.values()) - 200), 40)

    def test_han_runs_do_not_cross_punctuation_or_latin(self):
        runs = list(han_runs('我爱你，hello天气!', IdentityConverter()))
        self.assertEqual(runs, ['我爱你', '天气'])

    def test_training_preserves_adjacent_character_contexts(self):
        bigrams = collections.defaultdict(collections.Counter)
        trigrams = collections.defaultdict(collections.Counter)
        totals = collections.Counter()

        add_training('我爱你，好天气', IdentityConverter(), bigrams, trigrams, totals)

        self.assertEqual(bigrams['我']['爱'], 1)
        self.assertEqual(bigrams['爱']['你'], 1)
        self.assertNotIn('你', bigrams['好'])
        self.assertEqual(trigrams[('我', '爱')]['你'], 1)
        self.assertEqual(totals['pages'], 1)
        self.assertEqual(totals['han_characters'], 6)

    def test_unseen_trigram_uses_bigram_backoff(self):
        bigrams = {'爱': ('你', '好')}
        trigrams = {('我', '爱'): ('你', '他')}
        truth = {('我', '爱'): collections.Counter({'你': 1})}

        self.assertEqual(score(truth, trigrams)['top_k_hits_over_all_positions']['1'], 1)
        self.assertEqual(score(truth, {})['covered_positions'], 0)
        self.assertEqual(score(truth, {}, bigrams)['top_k_hits_over_all_positions']['1'], 1)


    def test_frequency_pruning_removes_rare_candidates_without_changing_order(self):
        from evaluate_wikimedia_char_model import candidate_map

        counts = {'我': collections.Counter({'们': 9, '的': 3, '国': 1})}
        self.assertEqual(candidate_map(counts, 1)['我'], ('们', '的', '国'))
        self.assertEqual(candidate_map(counts, 3)['我'], ('们', '的'))


if __name__ == '__main__':
    unittest.main()
