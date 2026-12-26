# v0.9.0 offline pinyin evaluation

Recorded on 2026-12-27. This is a regression result for a small authored corpus, not a claim about population typing accuracy.

## Reproduction and evidence

- Evaluation source: `6aad2526f0d9d8250dff741e025f011717d1d09a` on `main`.
- Successful `Offline pinyin quality` run: `52010300263`, Android 35 x86_64 emulator, librime `1.18.0`, network disabled after installation.
- Dataset: 200 original examples in `data/pinyin/cases.tsv`; SHA-256 `0550338f1f2e048bb3e414be0defa3eb941411095be0d07acad9a37b1f7e8c07`.
- Fixed split: 160 development cases and 40 held-out cases. No dictionary frequencies were adjusted from either split, and held-out results were not used to change the spelling rules.
- Baseline: the bundled v0.8.37.1 full-pinyin schema. Its Git blob is `4e66901beb4a5ad3712fe4a87567c9c1f46dacbb`, byte-identical to the v0.8.34 schema at `d45b897f`. This compares schemas with the same engine and dictionary; it does not run an old APK or compare personalized user histories.
- Archived output: [all 600 decoder traces](pinyin-quality.json) and [aggregate metrics and changed candidates](summary.json). Regenerate the summary with `python3 tools/pinyin/summarize.py docs/pinyin-evaluation/pinyin-quality.json --output /tmp/aeix-pinyin-summary.json`.

Each example starts with a cleared composition, with user-dictionary lookup and learning disabled. Exact expected strings are scored within the first nine candidates. A missing result has rank zero, not rank one. All three schemas consumed every input key.

## Full-pinyin comparison

| Split | Cases | Baseline first | Current first | Baseline top three | Current top three |
| --- | ---: | ---: | ---: | ---: | ---: |
| Development | 160 | 135 | 143 | 140 | 146 |
| Held out | 40 | 33 | 34 | 35 | 35 |
| Combined | 200 | 168 (84.0%) | 177 (88.5%) | 175 (87.5%) | 181 (90.5%) |

- Across all 190 non-typo examples, every candidate list and expected-candidate rank is unchanged. No clean development or held-out case regressed.
- On the ten deliberately mistyped full-pinyin examples, first-candidate hits increased from 0 to 9, and top-three hits from 4 to 10. Development first hits increased from 0/8 to 8/8; held-out first hits from 0/2 to 1/2.
- Improved examples include `fagnjian` → 房间, `bignxiang` → 冰箱, `laiojie` → 了解 and `gonzuo` → 工作. The extra-letter case `xuyaoa` → 需要 remains at rank two. The new rules do not implement unrestricted typo correction.
- Nine examples changed; all nine are typo examples. The change restores spelling derivations already present in the pinned upstream scheme, without adding corpus answers to the dictionary.

## Xiaohe and mixed input

The unchanged Xiaohe scheme reached 180/200 first-candidate hits and 183/200 top-three hits. Its typo-category entries intentionally use the correct Xiaohe encodings, not corrupted double-pinyin input, so these figures do not measure Xiaohe typo correction.

The ten mixed entries score the Chinese conversion before a recorded literal suffix; nine have an exact first candidate. The suffix is concatenated in the decoder trace, not typed through an Android editor. Do not present this as real-app mixed-input accuracy. Existing keyboard device checks separately exercise literal capitals, accents and punctuation while completing Chinese composition. Physical-device chat, browser, terminal and editing acceptance remains necessary.

## Limits and follow-up

- Eighteen full-pinyin targets are still absent from the first nine candidates. Several long sentences and homophones are wrong, for example 连接/链接 and 我马上/我妈上. The new typo rules do not address sentence-level language modeling.
- The sample is deliberately small and authored for regression coverage. Expand the corpus independently before drawing wider accuracy conclusions; keep held-out data out of dictionary tuning.
- Mean selection index is conditional on finding a candidate, not a measured number of user actions. Sequential emulator timings include cache effects and are diagnostics, not device latency comparisons.
- Upgrades now refresh bundled schemas while retaining user dictionaries. Unit tests cover schema refresh, preserved learning data and interrupted-install repair; a signed ARM64 APK must still be checked for an actual in-place upgrade.
- After real-device v0.9.0 acceptance, the next planned work is v0.9.1: custom phrases and user-dictionary management, with independent export/restore and deletion of prediction learning versus Rime learning.
