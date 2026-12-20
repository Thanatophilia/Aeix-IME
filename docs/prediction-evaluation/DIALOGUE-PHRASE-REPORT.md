# Dialogue phrase prediction model evaluation

The new pack uses a word/phrase-level n-gram model (AIXPRED2) trained on openly licensed
conversational text. It predicts complete words or phrases (1–4 Han characters) using up to
four trailing Han characters of context, with longest-context-first backoff.

## Sources and licenses

| Source | License | Source link |
| --- | --- | --- |
| Tatoeba Chinese sentences | CC-BY-2.0-FR | https://tatoeba.org |
| KdConv | Apache-2.0 | https://github.com/thu-coai/KdConv/tree/653db76432de09a004ba708a68f8bbd5500e6bec |
| CPED | Apache-2.0 | https://github.com/scutcyr/CPED/tree/1e4b81c28a123f22387e06664f37e5dc9322380f |
| rime-pinyin-simp (build-time segmentation) | Apache-2.0 | https://github.com/rime/rime-pinyin-simp/tree/0c6861ef7420ee780270ca6d993d18d4101049d0 |

Every source file is downloaded by pinned URL and SHA-256. Traditional characters are
converted with OpenCC `t2s`; utterances longer than 200 characters are skipped. Tatoeba
sentences are split deterministically 80/10/10 by sentence ID; KdConv and CPED use their
published train/dev/test files.

## Corpus split

| Source | Train utts | Dev utts | Test utts | Train chars | Dev chars | Test chars |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Tatoeba Chinese sentences | 71,491 | 8,993 | 8,981 | 833,688 | 105,177 | 103,688 |
| KdConv | 66,397 | 9,295 | 9,710 | 1,355,298 | 208,121 | 216,595 |
| CPED | 94,001 | 11,127 | 27,357 | 788,922 | 92,612 | 231,884 |
| **Total** | **231,889** | **29,415** | **46,048** | **2,977,908** | **405,910** | **552,167** |

## Model

- Format: `AIXPRED2` phrase candidates; file `dialogue-phrase-top5.aixp`, 1,965,893 bytes, SHA-256 `20972ad966f3e76fb05256cf3e13cd60487943ccf6ae4e8095f2961233f673a4`.
- Parameters: max context 4 Han characters, minimum count 2, top 5 candidates, token length ≤ 4.
- Tables: 3,579 scalars, 10,928 candidate tokens, 109,204 contexts ({'1': 3169, '2': 28670, '3': 42209, '4': 35156}).
- Build verification: all 109,204 contexts matched the in-memory index and 139 fixtures matched the binary reader.

## Held-out metrics

Positions are next-token prediction opportunities after the first token of each Han run on the held-out split. A hit means the actual segmented token appears in the model's ranked candidates; metrics use the same longest-context-first lookup as the app.

| Split | Utterances | Positions | Coverage | Top-1 | Top-3 | Top-5 | Covered Top-5 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| dev | 29,415 | 155,559 | 99.74% | 23.35% | 32.46% | 35.86% | 35.95% |
| test | 46,048 | 219,576 | 99.66% | 20.60% | 28.60% | 31.74% | 31.85% |

## Sample predictions

| Context | Candidates |
| --- | --- |
| 我 | 知道、觉得、们、记得、的 |
| 你 | 知道、知道吗、怎么、去过、的 |
| 我们 | 的、家、在、是、公司 |
| 今天 | 晚上、早上、的、是、下午 |
| 天气 | 怎么样、很冷、很好、好、好的 |
| 今天天气 | 很好、不错、真、太热、怎么样 |
| 什么 | 事、吗、呀、景点、类型 |
| 不是 | 的、因为、这个、太、特别 |
| 好的 | 朋友、作品、呢、时候、地方 |
| 谢谢 | 你、你的、啊、您、啦 |
| 在 | 北京市、的、哪里、是、这里 |
| 可以 | 玩、去、游玩、帮我、啊 |
| 怎么 | 了、说、知道、能、会 |
| 然后 | 呢、我就、你、我们、我 |
| 但是 | 我、他、你、我不、我们 |
| 明天 | 下午、早上、会、的、我 |
| 你最近 | 有、有没有、是不是、检查、的 |
| 哈哈 | 的、那 |
| 没事 | 吧、了、的、没事、啊 |
| 怎么样 | 啊、了、呢、吗、就 |
| 为什么 | 要、不、这么、你、呀 |
| 吃饭 | 的、了、吗、吧、了吗 |
| 睡觉 | 了、的、吧、吗、之前 |
| 上班 | 的、了、去了、啊、吗 |
| 回家 | 了、吧、的、的路、吗 |

## Comparison with the built-in Wikipedia character model

The built-in model predicts only single characters from Wikipedia text. The examples below
show the old top-5 candidates from `WIKIMEDIA-MERGED-REPORT.md` next to the new phrase model.

| Context | Built-in Wikipedia model | New dialogue phrase model |
| --- | --- | --- |
| 我们 | 的、可、不、在、是 | 的、家、在、是、公司 |
| 你好 | 吗、好、嘢、运、售 | 像、好、好想、意思、好学 |
| 今天 | 的、仍、要、在、是 | 晚上、早上、的、是、下午 |
| 天气 | 预、系、图、的、恶 | 怎么样、很冷、很好、好、好的 |
| 手机 | 游、的、应、上、版 | 吗、号、了、的事、上 |

## Limits

- The dialogue corpora are much smaller than Wikipedia and cover film/TV dialogue, open-domain chat and everyday example sentences; other domains (work, technical, regional slang) remain underrepresented.
- Word boundaries come from maximum-matching with the Rime `pinyin_simp` dictionary; unknown words fall back to single characters.
- Metrics are token-level on held-out corpus splits, not real user chat or real-device keystroke measurements.
- The pack is optional: the built-in Wikipedia model remains available and is the fallback if a pack is deleted.
- Pack redistribution requires preserving `NOTICE.txt`, `LICENSE-APACHE-2.0.txt` and `LICENSE-CC-BY-2.0-FR.txt`; no original sentences are included in the index.
