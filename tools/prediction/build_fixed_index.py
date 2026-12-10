#!/usr/bin/env python3
"""Build a precomputed, fixed-record character index with a Unicode scalar table."""
import argparse
import gzip
import hashlib
import json
from pathlib import Path
import random
import struct

MAGIC = b"AIXPRED1"
VERSION = 1
HEADER = struct.Struct(">8sBBBBII")
MAX_CANDIDATES = 5
HEADER_BYTES = HEADER.size
ID_BYTES = 2
SCALAR_BYTES = 3
SAMPLE_COUNT = 4096


def record_size(context_length):
    return context_length * ID_BYTES + 1 + MAX_CANDIDATES * ID_BYTES


def load_index(source):
    with gzip.open(source, "rt", encoding="utf-8") as stream:
        index = json.load(stream)
    if not isinstance(index, dict):
        raise ValueError("index root must be an object")
    return index


def scalar_table(index, context_length):
    scalars = set()
    for context, values in index.items():
        if len(context) != context_length:
            raise ValueError("invalid context length")
        if not 1 <= len(values) <= MAX_CANDIDATES or len(set(values)) != len(values):
            raise ValueError("invalid candidate list")
        for character in (*context, *values):
            if len(character) != 1:
                raise ValueError("candidate must contain exactly one Unicode scalar")
            code = ord(character)
            if 0xd800 <= code <= 0xdfff:
                raise ValueError("surrogates are not Unicode scalars")
            scalars.add(code)
    if len(scalars) >= 1 << (ID_BYTES * 8):
        raise ValueError("Unicode table exceeds the 16-bit ID capacity")
    return sorted(scalars)


def write_fixed_index(index, destination, context_length):
    scalars = scalar_table(index, context_length)
    ids = {code: number + 1 for number, code in enumerate(scalars)}
    with destination.open("wb") as stream:
        stream.write(HEADER.pack(MAGIC, VERSION, context_length, ID_BYTES,
                                 MAX_CANDIDATES, len(scalars), len(index)))
        for scalar in scalars:
            stream.write(scalar.to_bytes(SCALAR_BYTES, "big"))
        for context in sorted(index):
            candidates = index[context]
            for character in context:
                stream.write(ids[ord(character)].to_bytes(ID_BYTES, "big"))
            stream.write(bytes((len(candidates),)))
            for character in candidates:
                stream.write(ids[ord(character)].to_bytes(ID_BYTES, "big"))
            stream.write(b"\0" * ((MAX_CANDIDATES - len(candidates)) * ID_BYTES))
    return {
        "file": destination.name, "context_length": context_length,
        "contexts": len(index), "unicode_scalars": len(scalars),
        "record_bytes": record_size(context_length), "header_bytes": HEADER_BYTES,
        "table_bytes": len(scalars) * SCALAR_BYTES,
        "bytes": destination.stat().st_size,
        "sha256": hashlib.sha256(destination.read_bytes()).hexdigest(),
    }


def read_header(stream):
    stream.seek(0)
    header = stream.read(HEADER_BYTES)
    if len(header) != HEADER_BYTES:
        raise ValueError("truncated binary index header")
    magic, version, length, width, max_candidates, scalars, count = HEADER.unpack(header)
    if (magic != MAGIC or version != VERSION or length not in (1, 2) or
            width != ID_BYTES or max_candidates != MAX_CANDIDATES or scalars >= 65536):
        raise ValueError("unsupported binary index header")
    stream.seek(0, 2)
    expected = HEADER_BYTES + scalars * SCALAR_BYTES + record_size(length) * count
    if stream.tell() != expected:
        raise ValueError("invalid binary index file length")
    return length, scalars, count


def scalar_id(stream, table_count, character):
    code = ord(character)
    low, high = 0, table_count
    while low < high:
        middle = (low + high) // 2
        stream.seek(HEADER_BYTES + middle * SCALAR_BYTES)
        value = int.from_bytes(stream.read(SCALAR_BYTES), "big")
        if value < code:
            low = middle + 1
        elif value > code:
            high = middle
        else:
            return middle + 1
    return None


def decode_candidates(stream, table_count, ids):
    result = []
    for value in ids:
        if not 1 <= value <= table_count:
            raise ValueError("invalid candidate scalar ID")
        stream.seek(HEADER_BYTES + (value - 1) * SCALAR_BYTES)
        result.append(chr(int.from_bytes(stream.read(SCALAR_BYTES), "big")))
    return tuple(result)


def binary_lookup(stream, context):
    length, table_count, count = read_header(stream)
    if len(context) != length:
        return ()
    ids = [scalar_id(stream, table_count, character) for character in context]
    if None in ids:
        return ()
    key = b"".join(value.to_bytes(ID_BYTES, "big") for value in ids)
    size = record_size(length)
    start = HEADER_BYTES + table_count * SCALAR_BYTES
    low, high = 0, count
    while low < high:
        middle = (low + high) // 2
        stream.seek(start + middle * size)
        record_key = stream.read(length * ID_BYTES)
        if record_key < key:
            low = middle + 1
        elif record_key > key:
            high = middle
        else:
            candidate_count = stream.read(1)[0]
            if not 1 <= candidate_count <= MAX_CANDIDATES:
                raise ValueError("invalid candidate count")
            values = [int.from_bytes(stream.read(ID_BYTES), "big") for _ in range(candidate_count)]
            return decode_candidates(stream, table_count, values)
    return ()


def verify_all(index, destination):
    with destination.open("rb") as stream:
        length, table_count, count = read_header(stream)
        stream.seek(HEADER_BYTES)
        scalars = [int.from_bytes(stream.read(SCALAR_BYTES), "big") for _ in range(table_count)]
        assert scalars == sorted(set(scalars))
        assert count == len(index)
        for context in sorted(index):
            record = stream.read(record_size(length))
            ids = [int.from_bytes(record[offset:offset + ID_BYTES], "big")
                   for offset in range(0, length * ID_BYTES, ID_BYTES)]
            decoded_context = "".join(chr(scalars[value - 1]) for value in ids)
            candidate_count = record[length * ID_BYTES]
            offset = length * ID_BYTES + 1
            values = [int.from_bytes(record[offset + i * ID_BYTES:offset + (i + 1) * ID_BYTES], "big")
                      for i in range(candidate_count)]
            candidates = [chr(scalars[value - 1]) for value in values]
            if decoded_context != context or candidates != index[context]:
                raise ValueError("binary export changed a context or candidate order")


def build(source_dir, output_dir):
    output_dir.mkdir(parents=True, exist_ok=True)
    outputs, fixtures = {}, []
    for kind, length in (("bigram", 1), ("trigram", 2)):
        source = source_dir / f"merged-{kind}-top5.json.gz"
        destination = output_dir / f"merged-{kind}-top5.aixp"
        index = load_index(source)
        result = write_fixed_index(index, destination, length)
        verify_all(index, destination)
        samples = random.Random(239 + length).sample(sorted(index), min(SAMPLE_COUNT, len(index)))
        with destination.open("rb") as stream:
            for sample in samples:
                assert binary_lookup(stream, sample) == tuple(index[sample])
        fixtures.extend({"index": kind, "context": sample, "candidates": index[sample]} for sample in samples)
        result["verified_records"] = len(index)
        result["binary_search_checks"] = len(samples)
        outputs[kind] = result
    report = {"format": "AIXPRED1 scalar table and fixed records",
              "max_candidates": MAX_CANDIDATES, "indexes": outputs,
              "total_bytes": sum(item["bytes"] for item in outputs.values())}
    (output_dir / "FIXED-INDEX-REPORT.json").write_text(
        json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    (output_dir / "fixed-query-fixtures.json").write_text(
        json.dumps(fixtures, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    return report


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    print(json.dumps(build(args.source, args.out), ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
