import unittest

from summarize import summarize


class SummarizeTest(unittest.TestCase):
    def test_missing_candidates_are_not_counted_as_first_choice(self):
        records = []
        for schema, rank in (("aeix_pinyin_baseline", 0), ("aeix_pinyin", 2), ("aeix_flypy", 1)):
            records.append(dict(schema=schema, id="p001", category="typo", split="development",
                                rank=rank, candidates=["你", "你好"] if rank else [], input="nihao",
                                expected="你好", elapsed_ms=10))
        summary = summarize(dict(records=records, dataset_sha256="example", librime="1.18.0"))
        baseline = next(row for row in summary["metrics"] if row["schema"] == "aeix_pinyin_baseline" and row["category"] == "all")
        improved = next(row for row in summary["metrics"] if row["schema"] == "aeix_pinyin" and row["category"] == "all")
        self.assertEqual(0, baseline["top1"])
        self.assertEqual(1, baseline["missing"])
        self.assertIsNone(baseline["mean_selection_index_when_found"])
        self.assertEqual(1, improved["top3"])
        self.assertEqual(2, improved["mean_selection_index_when_found"])
        self.assertEqual(0, summary["changes"][0]["before_rank"])
        self.assertEqual(2, summary["changes"][0]["after_rank"])


if __name__ == "__main__":
    unittest.main()
