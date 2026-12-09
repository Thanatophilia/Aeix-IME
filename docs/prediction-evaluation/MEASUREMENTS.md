# Offline prediction data experiment

Data feasibility experiment; not an Android feature release.

## Inputs and method

Pinned simplified Essay vocabulary and Octagram compact word model; hashes are checked before parsing. CJK entries with frequency ≥20 and 1–4 characters can be contexts and next words. Every model key is split at each vocabulary-valid boundary. The original Octagram log score ranks the inferred pair; Essay frequency only breaks ties. Up to 24 results are retained per context. Prefix completions are excluded from the database.

Boundary limitation: Octagram stores concatenated text without the original word boundary. Vocabulary-valid splits are inferred associations, not recovered explicit bigram labels. Phrases can overlap vocabulary entries. Coverage does not establish prediction accuracy.

## Measurements

| Measure | Value |
| --- | ---: |
| model_records | 4,629,678 |
| non_han_or_marker_records | 246,191 |
| han_records | 4,383,487 |
| records_with_vocabulary_split | 4,361,176 |
| inferred_pairs_before_cap | 4,645,469 |
| ambiguous_split_records | 282,753 |
| records_also_in_vocabulary | 59,879 |
| records_without_vocabulary_split | 22,311 |
| contexts | 107,356 |
| retained_pairs | 1,016,673 |
| independent_lookup_samples | 2,056 |
| codec_scalar_checks | 29,584 |
| Eligible vocabulary words | 122,273 |
| Top 1,000 context coverage | 100.0% |
| Frequency-weighted context coverage | 99.7% |
| SQLite size | 18,309,120 bytes |
| Gzip size | 7,498,945 bytes |

Database SHA-256: 60e7b17ac118a60d4e1cbc18930fc6becfdabb1319a71ad9917e209663a14de4

## Example next words

Unedited model output. A dash means no exact context entry. Prefix completions are shown only as a comparison; they are not model predictions.

| Committed context | Model continuations | Essay prefix completion comparison |
| --- | --- | --- |
| 我 | 的、不、要、是、也、就、想、国、在、一 | 们、的、不、要、们的 |
| 你 | 的、不、是、说、会、在、就、要、有、一 | 的、们、不、是、说 |
| 他 | 的、是、不、在、说、一、就、也、有、会 | 们、的、们的、是、不 |
| 我们 | 都、不、在、一、是、要、也、可以、会、有 | 的、自己、俩 |
| 大家 | 都、一、选择、一起、可以、不、在、有、对、来 | 一起、分享、好、都是、庭 |
| 你好 | 像、运、的、啊、好的、了、看、我、久、似 | 吗、啊 |
| 谢谢 | 你、大家、了、楼主、你的、您、分享、各位、啦、谢谢 | 你、你们、大家、了、合作 |
| 好的 | 朋友、作品、一、时候、人、选择、办法、话、方法、东西 | 开始 |
| 今天 | 是、我、晚上、早上、在、我们、就、下午、又、你 | 是、在、有、会、能 |
| 明天 | 的、就、我、会、要、是、就要、去、就是、开始 | 见 |
| 天气 | 预报、的、不、很、好、热、变化、真、情况、一 | 预报 |
| 现在 | 的、有、是、还、已经、就、不、都、也、在 | 是、开始、又、流行、分词 |
| 可以 | 在、免费、说、让、用、不、通过、了、看到、把 | 说、用、通过、看到、说是 |
| 喜欢 | 的、你、上、我、他、的人、吃、看、一、去 | 你、吃、听、自己、什么 |
| 想 | 你、去、让、我、的、做、在、不、看、找 | 到、要、起、法、象 |
| 吃饭 | 的、了、的时候、时、都、不、吧、睡觉、就、也 | 时间 |
| 手机 | 号码、的、看、信息、铃声、及、号、看新闻、维修、电子 | 号码、铃声、游戏、报、短信 |
| 输入法 | 的、下载、皮肤、是、最、不、平台、设置、软件、中 | — |
| 中国 | 的、人、期刊、经济、证券、重要、最、企业、经营、优秀 | 人、经济、人民、证券、企业 |
| 北京 | 市、到、奥运、二手、的、大学、时间、海淀、奥运会、朝阳 | 市、奥运、大学、时间、现代 |
| 工作 | 的、地点、人员、经验、室、中、机会、者、会议、了 | 地点、人员、经验、室、机会 |
| 学习 | 的、实践、实践活动、和、之、了、之用、方法、园地、中 | 方法、成绩、能力、者、型 |
| 因为 | 我、有、我们、她、这、他们、在、它、不、没 | 有、是、那、爱、会 |
| 所以 | 我、我们、在、不、就、他、你、要、有、也 | 在、有、会、然、是 |
| 如果 | 你、您、不、有、我、是、没、没有、说、不是 | 有、是、说、在、能 |
| 但是 | 在、他、我们、你、却、有、这、现在、没、如果 | 在、有 |
| 的 | 人、时候、一、是、话、不、最、生活、问题、事 | 人、时候、是、话、事 |
| 了 | 一、我、他、不、自己、吧、很多、你、一下、机 | 一、解、吗、解到、无 |

## Query timing

x86_64 / Linux / Python 3.12.16 / SQLite 3.46.1

10,000 exact queries, 10% misses, warm OS cache, JSON decoding included. Median 0.0052 ms, p95 0.0096 ms, p99 0.0120 ms. Connection plus first query 0.3987 ms. Query plan uses the context primary key. These GitHub-runner figures do not predict Android cold-load or latency.

## Verification and next decision

Exported keys pass canonical codec round trips; deterministic 2,048-record samples are checked by upstream Darts exact lookup plus an independent C++ encoding implementation. Extra probes cover escaped NUL and Unicode boundaries. SQLite integrity, indexed lookup plans, and deterministic generated database hashes are checked.

Examples should be reviewed for fragments, ambiguity and stale language. There is no held-out next-word accuracy test, so this establishes data size, coverage and lookup feasibility only. Android integration should query off the UI thread, clear predictions on context/editor changes, and provide a toggle. This dataset contains no personal history learning.

See sources.json and notices/ for pinned versions, hashes and upstream licenses.
