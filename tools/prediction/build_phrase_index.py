#!/usr/bin/env python3
"""Build an AIXPRED2 phrase-candidate index from normalized dialogue utterances."""
import argparse
import collections
import hashlib
import json
import random
import struct
from pathlib import Path

MAGIC = b"AIXPRED2"
VERSION = 1
HEADER = struct.Struct(">8sBBBBIII")
HEADER_BYTES = HEADER.size
ID_BYTES = 2
SCALAR_BYTES = 3
MAX_CONTEXT_LENGTH = 4
MAX_CANDIDATES = 5
MAX_TOKEN_CHARS = 4
MAX_TABLE = 65535


def is_han(character):
    return "\u3400" <= character <= "\u9fff" or "\U00020000" <= character <= "\U0002fa1f"


def han_runs(text):
    run = []
    for character in text:
        if is_han(character):
            run.append(character)
        else:
            if run:
                yield "".join(run)
                run = []
    if run:
        yield "".join(run)


def load_dictionary(path, max_token_chars=MAX_TOKEN_CHARS):
    words = {}
    in_body = False
    for line in Path(path).read_text(encoding="utf-8").splitlines():
        if line.strip() == "...":
            in_body = True
            continue
        if not in_body or not line.strip() or line.startswith("#"):
            continue
        fields = line.split("\t")
        word = fields[0].strip()
        if not word or len(word) > max_token_chars or not all(is_han(character) for character in word):
            continue
        try:
            weight = int(fields[-1]) if fields[-1].strip().lstrip("-").isdigit() else 0
        except (IndexError, ValueError):
            weight = 0
        if word not in words or weight > words[word]:
            words[word] = weight
    if not words:
        raise SystemExit(f"no Han words in dictionary: {path}")
    return words


def segment(run, dictionary, max_token_chars):
    tokens = []
    index = 0
    length = len(run)
    while index < length:
        best = None
        for size in range(min(max_token_chars, length - index), 1, -1):
            candidate = run[index:index + size]
            if candidate in dictionary:
                best = candidate
                break
        if best is None:
            best = run[index]
        tokens.append(best)
        index += len(best)
    return tokens


def collect_counts(utterances_path, dictionary, max_context, max_token_chars):
    counts = [None] + [collections.defaultdict(collections.Counter) for _ in range(max_context)]
    utterances = 0
    han_chars = 0
    positions = 0
    with open(utterances_path, encoding="utf-8") as stream:
        for line in stream:
            text = line.rstrip("\n")
            if not text:
                continue
            utterances += 1
            for run in han_runs(text):
                if len(run) < 2:
                    continue
                han_chars += len(run)
                tokens = segment(run, dictionary, max_token_chars)
                char_pos = 0
                for token_index, token in enumerate(tokens):
                    if token_index > 0 and char_pos >= 1:
                        prefix = run[:char_pos]
                        for length in range(1, min(max_context, len(prefix)) + 1):
                            counts[length][prefix[-length:]][token] += 1
                        positions += 1
                    char_pos += len(token)
    return counts, {"utterances": utterances, "han_chars": han_chars, "context_positions": positions}


def prune_counts(counts, min_count, top_k):
    pruned = {}
    for length in range(1, len(counts)):
        table = {}
        for context in sorted(counts[length], key=lambda value: tuple(ord(character) for character in value)):
            counter = counts[length][context]
            candidates = sorted(
                ((token, count) for token, count in counter.items() if count >= min_count),
                key=lambda item: (-item[1], item[0]),
            )[:top_k]
            if candidates:
                table[context] = candidates
        pruned[length] = table
    return pruned


class IndexReader:
    """Reference AIXPRED2 reader used for verification and evaluation."""

    def __init__(self, path):
        self.path = Path(path)
        self.data = self.path.read_bytes()
        (
            magic, version, self.max_context_length, self.max_candidates,
            self.max_token_chars, self.scalar_count, self.token_count, self.total_context_count,
        ) = HEADER.unpack_from(self.data, 0)
        if magic != MAGIC or version != VERSION:
            raise ValueError("unsupported AIXPRED2 header")
        if not 1 <= self.max_context_length <= MAX_CONTEXT_LENGTH:
            raise ValueError("invalid AIXPRED2 context length")
        if not 1 <= self.max_candidates <= MAX_CANDIDATES:
            raise ValueError("invalid AIXPRED2 candidate count limit")
        if not 1 <= self.max_token_chars <= MAX_TOKEN_CHARS:
            raise ValueError("invalid AIXPRED2 token length limit")
        if not 1 <= self.scalar_count <= MAX_TABLE or not 1 <= self.token_count <= MAX_TABLE:
            raise ValueError("invalid AIXPRED2 table size")
        self.scalars_offset = HEADER_BYTES
        self.tokens_offset = self.scalars_offset + self.scalar_count * SCALAR_BYTES
        self.token_record_bytes = 1 + self.max_token_chars * ID_BYTES
        offset = self.tokens_offset + self.token_count * self.token_record_bytes
        self.context_counts = [0] * (self.max_context_length + 1)
        self.records_offsets = [0] * (self.max_context_length + 1)
        self.record_sizes = [0] * (self.max_context_length + 1)
        total = 0
        for length in range(1, self.max_context_length + 1):
            if offset + 4 > len(self.data):
                raise ValueError("truncated AIXPRED2 sections")
            count = struct.unpack_from(">I", self.data, offset)[0]
            self.context_counts[length] = count
            self.records_offsets[length] = offset + 4
            self.record_sizes[length] = length * ID_BYTES + 1 + self.max_candidates * ID_BYTES
            total += count
            offset += 4 + count * self.record_sizes[length]
        if total != self.total_context_count or offset != len(self.data):
            raise ValueError("invalid AIXPRED2 total or file length")
        self.scalars = [
            int.from_bytes(self.data[self.scalars_offset + i * SCALAR_BYTES:
                                     self.scalars_offset + (i + 1) * SCALAR_BYTES], "big")
            for i in range(self.scalar_count)
        ]
        if self.scalars != sorted(set(self.scalars)):
            raise ValueError("invalid AIXPRED2 scalar table")
        self.scalar_ids = {code: number + 1 for number, code in enumerate(self.scalars)}
        self.tokens = [self._decode_token(token_id) for token_id in range(1, self.token_count + 1)]

    def _scalar(self, scalar_id):
        if not 1 <= scalar_id <= self.scalar_count:
            raise ValueError("invalid AIXPRED2 scalar id")
        code = self.scalars[scalar_id - 1]
        if 0xD800 <= code <= 0xDFFF or code > 0x10FFFF:
            raise ValueError("invalid AIXPRED2 scalar")
        return chr(code)

    def _decode_token(self, token_id):
        if not 1 <= token_id <= self.token_count:
            raise ValueError("invalid AIXPRED2 token id")
        offset = self.tokens_offset + (token_id - 1) * self.token_record_bytes
        length = self.data[offset]
        if not 1 <= length <= self.max_token_chars:
            raise ValueError("invalid AIXPRED2 token length")
        result = []
        for index in range(length):
            scalar_id = struct.unpack_from(">H", self.data, offset + 1 + index * ID_BYTES)[0]
            result.append(self._scalar(scalar_id))
        return "".join(result)

    def lookup_context(self, context):
        length = len(context)
        if not 1 <= length <= self.max_context_length:
            return []
        ids = [self.scalar_ids.get(ord(character), 0) for character in context]
        if any(value == 0 for value in ids):
            return []
        key = b"".join(value.to_bytes(ID_BYTES, "big") for value in ids)
        count = self.context_counts[length]
        size = self.record_sizes[length]
        base = self.records_offsets[length]
        low, high = 0, count
        key_bytes = length * ID_BYTES
        while low < high:
            middle = (low + high) // 2
            offset = base + middle * size
            record_key = self.data[offset:offset + key_bytes]
            if record_key < key:
                low = middle + 1
            elif record_key > key:
                high = middle
            else:
                candidate_count = self.data[offset + key_bytes]
                if not 1 <= candidate_count <= self.max_candidates:
                    raise ValueError("invalid AIXPRED2 candidate count")
                tokens = []
                for index in range(candidate_count):
                    token_id = struct.unpack_from(
                        ">H", self.data, offset + key_bytes + 1 + index * ID_BYTES
                    )[0]
                    if not 1 <= token_id <= self.token_count:
                        raise ValueError("invalid AIXPRED2 token id")
                    tokens.append(self.tokens[token_id - 1])
                return tokens
        return []

    def next_candidates(self, committed_text):
        run = []
        for character in reversed(committed_text):
            if not is_han(character):
                break
            run.append(character)
            if len(run) == self.max_context_length:
                break
        if not run:
            return []
        run.reverse()
        for length in range(min(self.max_context_length, len(run)), 0, -1):
            candidates = self.lookup_context("".join(run[-length:]))
            if candidates:
                return candidates
        return []


def write_index(pruned, destination, max_context, max_candidates, max_token_chars):
    scalars = set()
    tokens = set()
    for length, table in pruned.items():
        for context, candidates in table.items():
            scalars.update(ord(character) for character in context)
            for token, _ in candidates:
                if not 1 <= len(token) <= max_token_chars or not all(is_han(c) for c in token):
                    raise ValueError(f"invalid token: {token!r}")
                tokens.add(token)
                scalars.update(ord(character) for character in token)
    sorted_scalars = sorted(scalars)
    sorted_tokens = sorted(tokens)
    if not 1 <= len(sorted_scalars) <= MAX_TABLE:
        raise ValueError(f"scalar table out of range: {len(sorted_scalars)}")
    if not 1 <= len(sorted_tokens) <= MAX_TABLE:
        raise ValueError(f"token table out of range: {len(sorted_tokens)}")
    scalar_ids = {code: index + 1 for index, code in enumerate(sorted_scalars)}
    token_ids = {token: index + 1 for index, token in enumerate(sorted_tokens)}
    total_contexts = sum(len(table) for table in pruned.values())

    with Path(destination).open("wb") as stream:
        stream.write(HEADER.pack(
            MAGIC, VERSION, max_context, max_candidates, max_token_chars,
            len(sorted_scalars), len(sorted_tokens), total_contexts,
        ))
        for code in sorted_scalars:
            stream.write(code.to_bytes(SCALAR_BYTES, "big"))
        for token in sorted_tokens:
            stream.write(bytes((len(token),)))
            for character in token:
                stream.write(scalar_ids[ord(character)].to_bytes(ID_BYTES, "big"))
            stream.write(b"\0" * ((max_token_chars - len(token)) * ID_BYTES))
        for length in range(1, max_context + 1):
            table = pruned[length]
            stream.write(struct.pack(">I", len(table)))
            for context in sorted(table, key=lambda value: tuple(ord(character) for character in value)):
                for character in context:
                    stream.write(scalar_ids[ord(character)].to_bytes(ID_BYTES, "big"))
                candidates = table[context]
                if not 1 <= len(candidates) <= max_candidates:
                    raise ValueError("invalid candidate count")
                stream.write(bytes((len(candidates),)))
                for token, _ in candidates:
                    stream.write(token_ids[token].to_bytes(ID_BYTES, "big"))
                stream.write(b"\0" * ((max_candidates - len(candidates)) * ID_BYTES))
    return {
        "scalars": len(sorted_scalars), "tokens": len(sorted_tokens),
        "contexts": total_contexts, "bytes": Path(destination).stat().st_size,
        "sha256": hashlib.sha256(Path(destination).read_bytes()).hexdigest(),
    }


def verify_index(pruned, destination):
    reader = IndexReader(destination)
    verified = 0
    for length, table in pruned.items():
        if len(table) != reader.context_counts[length]:
            raise ValueError(f"context count changed for length {length}")
        for context, candidates in table.items():
            expected = [token for token, _ in candidates]
            actual = reader.lookup_context(context)
            if actual != expected:
                raise ValueError(f"lookup mismatch for {context!r}: {actual!r} != {expected!r}")
            verified += 1
    return verified


def build_fixtures(pruned, max_context, count):
    contexts = []
    common = ["我", "你", "我们", "今天", "天气", "今天天气", "什么", "不是", "好的", "谢谢",
              "在", "可以", "怎么", "然后", "但是", "明天", "你最近", "哈哈", "好的", "没事"]
    for context in common:
        if any(context in pruned[length] for length in pruned):
            contexts.append(context)
    all_contexts = sorted({context for length, table in pruned.items() for context in table})
    randomizer = random.Random(239)
    if all_contexts:
        contexts.extend(randomizer.sample(all_contexts, min(count, len(all_contexts))))
    fixtures = []
    seen = set()
    for context in contexts:
        if context in seen:
            continue
        seen.add(context)
        candidates = []
        for length in range(min(max_context, len(context)), 0, -1):
            table = pruned[length].get(context[-length:])
            if table:
                candidates = [token for token, _ in table]
                break
        fixtures.append({"context": context, "candidates": candidates})
    return fixtures


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--train", type=Path, required=True)
    parser.add_argument("--dictionary", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--max-context", type=int, default=MAX_CONTEXT_LENGTH)
    parser.add_argument("--min-count", type=int, default=2)
    parser.add_argument("--top-k", type=int, default=MAX_CANDIDATES)
    parser.add_argument("--max-token-chars", type=int, default=MAX_TOKEN_CHARS)
    parser.add_argument("--fixture-count", type=int, default=120)
    args = parser.parse_args()
    if not 1 <= args.max_context <= MAX_CONTEXT_LENGTH:
        raise SystemExit("max-context must be between 1 and 4")
    if not 1 <= args.top_k <= MAX_CANDIDATES:
        raise SystemExit("top-k must be between 1 and 5")
    if not 1 <= args.max_token_chars <= MAX_TOKEN_CHARS:
        raise SystemExit("max-token-chars must be between 1 and 4")
    if args.min_count < 1:
        raise SystemExit("min-count must be positive")

    dictionary = load_dictionary(args.dictionary, args.max_token_chars)
    counts, corpus_stats = collect_counts(args.train, dictionary, args.max_context, args.max_token_chars)
    print(f"collected positions={corpus_stats['context_positions']}", flush=True)
    pruned = prune_counts(counts, args.min_count, args.top_k)
    args.out.mkdir(parents=True, exist_ok=True)
    index_path = args.out / "dialogue-phrase-top5.aixp"
    table_stats = write_index(pruned, index_path, args.max_context, args.top_k, args.max_token_chars)
    verified = verify_index(pruned, index_path)
    fixtures = build_fixtures(pruned, args.max_context, args.fixture_count)
    fixture_reader = IndexReader(index_path)
    for fixture in fixtures:
        if fixture["candidates"] != fixture_reader.next_candidates(fixture["context"]):
            raise ValueError(f"fixture lookup mismatch for {fixture['context']!r}")
    report = {
        "format": "AIXPRED2 token table and fixed phrase records",
        "version": VERSION,
        "parameters": {
            "max_context": args.max_context, "min_count": args.min_count,
            "top_k": args.top_k, "max_token_chars": args.max_token_chars,
            "dictionary_words": len(dictionary),
        },
        "corpus": corpus_stats,
        "index": table_stats,
        "contexts_by_length": {str(length): len(table) for length, table in pruned.items()},
        "verified_contexts": verified,
        "sample_fixtures": len(fixtures),
    }
    (args.out / "phrase-query-fixtures.json").write_text(
        json.dumps(fixtures, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    (args.out / "phrase-build-report.json").write_text(
        json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    print(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
