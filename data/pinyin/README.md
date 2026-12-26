# Offline pinyin evaluation

`cases.tsv` contains 200 original Aeix examples: 40 everyday words, 40 phrases, 50 sentences, 30 place/person names, 20 spelling cases, 10 Chinese spans with a literal suffix and 10 mistyped full-pinyin inputs. These examples are authored for regression testing, not sampled from users or presented as population accuracy. No personal input logs are included.

Every fifth example within a category is held out: 160 development cases and 40 final-check cases. Keep these assignments fixed. Do not use held-out rankings to tune the model or dictionary; report them separately and record any later change in the source checksum.

`tools/pinyin/prepare.py` validates the corpus and generates both full-pinyin and Xiaohe inputs, plus a SHA-256 identifier. Xiaohe encodings follow the pinned scheme already used by the app. The typo column applies only to full pinyin; Xiaohe keeps the correctly spelled input for the same text. The literal suffix records an explicit decoder-commit-plus-literal trace, not a real application mixed-input test.

The dedicated `Offline pinyin quality` workflow runs one isolated Android instrumentation process. It compares the exact v0.8.37.1 full-pinyin schema in `aeix_pinyin-0.8.37.1.schema.yaml`, the current full-pinyin schema and the unchanged Xiaohe schema against the same pinned dictionary. Each sample clears composition; user-dictionary lookup and learning are disabled. No frequency adjustment is derived from these sentences.

The current candidate change restores spelling rules present in the pinned upstream `rime/rime-pinyin-simp` schema at `0c6861ef7420ee780270ca6d993d18d4101049d0`: expanded `un/ui/iu`, swapped final `ng`, omitted final consonants, `ao/oa` and vowel-order variants. Their effect must be measured before claiming an improvement. Xiaohe spelling rules are unchanged.

The artifact contains `pinyin-quality.json` and `summary.json`. Exact matches are scored only within the first nine candidates. A missing candidate is reported separately, never counted as rank one. The mean selection index is conditional on a candidate being found and is not a measured number of user taps. Long-sentence exact matching is intentionally strict. Per-sample times are emulator diagnostics, not physical-device latency.

Run local preparation with:

```sh
python3 -m unittest discover -s tools/pinyin -p 'test_*.py'
python3 tools/pinyin/prepare.py
```

Summarize a downloaded report with:

```sh
python3 tools/pinyin/summarize.py pinyin-quality.json --output summary.json
```

Acceptance checks require a development typo improvement and no lost top-three exact candidate among clean development examples. Review the full change list, including top-one changes and held-out results, before accepting a schema change. Terminal and real-app mixed-input behavior remain separate UI acceptance cases.
