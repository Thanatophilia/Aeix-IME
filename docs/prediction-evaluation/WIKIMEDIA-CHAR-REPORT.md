# Simplified character n-gram feasibility

Source: Wikimedia Wikipedia 2023-11-01 Chinese dataset. One of six Parquet shards is evaluated. The data card lists CC BY-SA 3.0 and GFDL 1.3.

Shard: train-00000-of-00006.parquet (587,109,027 bytes), SHA-256 853ddf4a138c792ad7386d6de831788f96326c03e1e3349f7a315498392e8b56.

Pages: 45,794 train / 47,226 validation. Training characters: 47,328,903; validation characters: 47,615,108.

A stable SHA-256 hash of each page id assigns 20% of pages to training and a disjoint 20% to validation; the other 60% are skipped. Training uses OpenCC t2s conversion and counts only adjacent Han characters inside each uninterrupted Han run.

| Model | Contexts | Context coverage | Top-1 | Top-3 | Top-5 | Top-10 | Top-5 index gzip proxy |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| bigram | 9,555 | 100.0% | 16.5% | 28.9% | 35.4% | 44.2% | 109,380 bytes |
| trigram | 1,694,863 | 97.4% | 29.2% | 42.3% | 47.6% | 54.0% | 14,158,003 bytes |
| trigram_backoff | 1,694,863 | 100.0% | 29.8% | 43.2% | 48.6% | 55.2% | 14,267,383 bytes |

## Frequency pruning

| Minimum count | Trigram contexts | Trigram coverage | Trigram top-5 | Backoff coverage | Backoff top-5 | Top-5 index gzip proxy |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 1,694,863 | 97.4% | 47.6% | 100.0% | 48.6% | 14,267,383 bytes |
| 2 | 744,711 | 93.5% | 45.6% | 100.0% | 47.9% | 5,827,946 bytes |
| 5 | 311,896 | 85.9% | 41.4% | 99.9% | 46.1% | 2,282,433 bytes |
| 10 | 167,613 | 78.4% | 37.1% | 99.9% | 44.2% | 1,192,487 bytes |

## Common contexts

### bigram
- 我 → 们（7062）、的（2278）、爱（696）、不（569）、是（503）、最（334）、国（285）、一（248）、在（234）、想（227）、要（223）、认（214）
- 你 → 的（783）、们（729）、是（212）、不（171）、可（168）、专（159）、好（150）、在（111）、有（103）、就（102）、一（92）、想（88）
- 他 → 们（22588）、的（17921）、在（6046）、是（2413）、人（2062）、也（1538）、还（1445）、与（1387）、对（1338）、为（1304）、被（1253）、一（1213）
- 天 → 文（5556）、主（5279）、津（3674）、皇（2521）、下（2458）、然（1853）、的（1840）、使（1830）、体（1575）、堂（1373）、后（1316）、王（1132）
- 中 → 国（73585）、华（23139）、的（21985）、心（19271）、央（17843）、学（11166）、文（6874）、共（6537）、一（4461）、山（4081）、有（3808）、部（3049）
- 谢 → 尔（525）、雪（207）、里（165）、安（159）、沃（129）、长（118）、菲（107）、林（107）、玄（105）、谢（99）、淑（98）、挣（97）
- 好 → 的（3492）、友（1104）、评（656）、城（593）、者（542）、莱（515）、处（368）、像（333）、几（310）、感（277）、地（267）、好（228）
- 一 → 个（61293）、种（14379）、些（13912）、次（11805）、般（11745）、部（8302）、直（7441）、位（7179）、名（6217）、起（6113）、年（5787）、样（5729）

### trigram
- 我们 → 的（954）、可（423）、不（214）、在（162）、有（146）、是（142）、所（135）、都（128）、这（123）、要（120）、就（119）、将（116）
- 你好 → 吗（29）、嘢（10）、运（5）、好（5）、大（3）、我（2）、生（2）、世（2）、游（1）、食（1）、似（1）、魁（1）
- 今天 → 的（534）、在（44）、仍（44）、是（43）、这（39）、所（31）、我（28）、要（25）、也（19）、已（19）、津（19）、大（18）
- 天气 → 预（64）、的（32）、恶（29）、变（27）、报（26）、炎（24）、下（24）、系（22）、警（22）、及（22）、晴（21）、图（20）
- 中国 → 大（8572）、人（3877）、的（3574）、国（3382）、共（3146）、政（1163）、科（1135）、古（1037）、文（989）、历（895）、电（800）、民（798）
- 手机 → 游（100）、的（55）、上（37）、应（27）、和（25）、铃（25）、版（23）、网（20）、中（17）、市（15）、广（14）、通（14）
- 世界 → 大（3894）、杯（2531）、上（2065）、的（1432）、各（1177）、第（992）、遗（735）、最（696）、语（528）、中（431）、纪（408）、排（397）
- 输入 → 法（514）、的（110）、信（36）、输（33）、和（26）、值（23）、字（23）、电（22）、时（19）、符（19）、函（19）、中（18）


### Examples after count threshold 10 (top 5)
#### bigram
- 我 → 们、的、爱、不、是
- 你 → 的、们、是、不、可
- 他 → 们、的、在、是、人
- 天 → 文、主、津、皇、下
- 中 → 国、华、的、心、央
- 谢 → 尔、雪、里、安、沃
- 好 → 的、友、评、城、者
- 一 → 个、种、些、次、般

#### trigram
- 我们 → 的、可、不、在、有
- 你好 → 吗、嘢
- 今天 → 的、在、仍、是、这
- 天气 → 预、的、恶、变、报
- 中国 → 大、人、的、国、共
- 手机 → 游、的、上、应、和
- 世界 → 大、杯、上、的、各
- 输入 → 法、的、信、输、和

## Interpretation

This held-out article split tests whether character-level statistics generalize to unseen Wikipedia pages, not whether users will like the predictions. A candidate ranked highly can still be an awkward continuation. Bigram scoring includes the second character in each Han run; trigram and backoff use only positions with two preceding characters. The index-size column stores the top 5 candidate strings without counts and is a JSON gzip proxy, not a packaged database estimate. Frequency thresholds are exploratory choices measured on the same validation split; the chosen threshold needs an independent final test.

The full snapshot contains 1,384,748 pages across six files and 2.79 GB of uncompressed text. This sampled single-shard run is only a first feasibility slice; repeat across all shards before deciding size, coverage or production quality.

The source is explicitly licensed CC BY-SA 3.0 and GFDL 1.3. Keep source attribution and review both terms before distributing derived data; do not mark the model as BSD-only.

Exact source and OpenCC versions are in wikimedia_sources.json. No APK code or data was changed.
