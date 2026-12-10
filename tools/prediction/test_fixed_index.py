import io
import tempfile
import unittest
from pathlib import Path

import build_fixed_index as fixed


class FixedIndexTest(unittest.TestCase):
    def test_full_unicode_and_candidate_order_round_trip(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "index"
            index = {"我": ["们", "的"], "𠀀": ["你"], "你": ["𠀀"]}
            report = fixed.write_fixed_index(index, path, 1)
            fixed.verify_all(index, path)
            self.assertEqual(report["contexts"], 3)
            with path.open("rb") as stream:
                self.assertEqual(fixed.binary_lookup(stream, "我"), ("们", "的"))
                self.assertEqual(fixed.binary_lookup(stream, "𠀀"), ("你",))
                self.assertEqual(fixed.binary_lookup(stream, "你"), ("𠀀",))
                self.assertEqual(fixed.binary_lookup(stream, "陌"), ())
                self.assertEqual(fixed.binary_lookup(stream, "你我"), ())

    def test_pair_contexts_and_deterministic_binary_output(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            index = {"你好": ["吗"], "𠀀我": ["爱", "你"], "我们": ["的", "可", "不", "在", "是"]}
            a = fixed.write_fixed_index(index, root / "a", 2)
            b = fixed.write_fixed_index(dict(reversed(list(index.items()))), root / "b", 2)
            self.assertEqual(a["sha256"], b["sha256"])
            self.assertEqual(a["bytes"], a["header_bytes"] + a["table_bytes"] + a["contexts"] * 15)
            fixed.verify_all(index, root / "a")
            with (root / "a").open("rb") as stream:
                for key, values in index.items():
                    self.assertEqual(fixed.binary_lookup(stream, key), tuple(values))
                self.assertEqual(fixed.binary_lookup(stream, "𠀀你"), ())

    def test_malformed_or_truncated_files_are_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "index"
            fixed.write_fixed_index({"我": ["们"]}, path, 1)
            data = path.read_bytes()
            for broken in (data[:10], data[:-1], b"BADMAGIC" + data[8:], data + b"x"):
                with self.assertRaises(ValueError):
                    fixed.read_header(io.BytesIO(broken))

    def test_invalid_model_entries_are_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "index"
            for index in ({"我": []}, {"我": ["们"] * 6}, {"我": ["人", "人"]},
                          {"我们": ["的"]}, {"我": ["我们"]}, {"我": ["\ud800"]}):
                with self.assertRaises(ValueError):
                    fixed.write_fixed_index(index, path, 1)


if __name__ == "__main__":
    unittest.main()
