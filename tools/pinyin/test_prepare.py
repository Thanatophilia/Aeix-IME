from pathlib import Path
import tempfile
import unittest

from prepare import flypy, load_cases, prepare


class PrepareTest(unittest.TestCase):
    def test_xiaohe_readings_cover_initials_zero_initials_and_u_umlaut(self):
        for syllable, expected in {"ni": "ni", "hao": "hc", "zhong": "vs", "shi": "ui",
                                   "chuang": "il", "ai": "ad", "an": "aj", "ang": "ah",
                                   "ou": "oz", "er": "er", "a": "aa", "ju": "jv", "nv": "nv",
                                   "lve": "lt", "xiong": "xs", "yuan": "yr"}.items():
            self.assertEqual(expected, flypy(syllable), syllable)

    def test_dataset_has_fixed_splits_and_both_input_schemes(self):
        cases = load_cases(Path("data/pinyin/cases.tsv"))
        self.assertEqual(200, len(cases))
        self.assertEqual(40, sum(case["split"] == "heldout" for case in cases))
        self.assertEqual(200, len({case["id"] for case in cases}))
        for case in cases:
            self.assertEqual(len(case["expected"]) * 2, len(case["flypy"]))
        self.assertEqual(10, sum(case["category"] == "typo" for case in cases))

    def test_preparation_is_reproducible(self):
        with tempfile.TemporaryDirectory() as temporary:
            destination = Path(temporary)
            prepare(Path("data/pinyin/cases.tsv"), destination)
            first = (destination / "cases.json").read_bytes()
            prepare(Path("data/pinyin/cases.tsv"), destination)
            self.assertEqual(first, (destination / "cases.json").read_bytes())


if __name__ == "__main__":
    unittest.main()
