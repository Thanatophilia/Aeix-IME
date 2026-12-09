# Boundary-policy diagnostic

Post-hoc comparison prompted by the first run; this is not held-out prediction accuracy.

- all_splits: keep every vocabulary-valid split.
- unique_only: keep a key only when exactly one vocabulary-valid split exists.
- dominant_frequency: keep a unique split, or the split whose Essay frequency product is at least 4 times that of its runner-up. This is a heuristic, not recovered segmentation.

| Policy | Contexts | Pairs | Top 1,000 coverage |
| --- | ---: | ---: | ---: |
| all_splits | 107,356 | 1,016,673 | 100.0% |
| unique_only | 100,278 | 895,736 | 100.0% |
| dominant_frequency | 102,813 | 927,084 | 100.0% |

| Context | All splits | Unique only | Dominant frequency |
| --- | --- | --- | --- |
| 我 | 的、不、要、是、也、就、想、国、在、一 | 的、不、要、是、也、就、想、国、在、一 | 的、不、要、是、也、就、想、国、在、一 |
| 你 | 的、不、是、说、会、在、就、要、有、一 | 的、不、是、说、会、在、就、要、有、一 | 的、不、是、说、会、在、就、要、有、一 |
| 他 | 的、是、不、在、说、一、就、也、有、会 | 的、是、不、在、说、一、就、也、有、会 | 的、是、不、在、说、一、就、也、有、会 |
| 我们 | 都、不、在、一、是、要、也、可以、会、有 | 都、不、在、一、是、要、也、可以、会、有 | 都、不、在、一、是、要、也、可以、会、有 |
| 大家 | 都、一、选择、一起、可以、不、在、有、对、来 | 都、一、选择、一起、可以、不、在、对、来、分享 | 都、一、选择、一起、可以、不、在、有、对、来 |
| 你好 | 像、运、的、啊、好的、了、看、我、久、似 | 我、台湾、的人、毒、厉害、机、一、我是、幸福、你 | 我、台湾、的人、毒、有、厉害、机、一、我是、幸福 |
| 谢谢 | 你、大家、了、楼主、你的、您、分享、各位、啦、谢谢 | 你、大家、楼主、您、分享、各位、啦、谢谢、您的、我 | 你、大家、了、楼主、您、分享、各位、啦、谢谢、您的 |
| 好的 | 朋友、作品、一、时候、人、选择、办法、话、方法、东西 | 朋友、作品、一、选择、办法、方法、东西、服务、地方、产品 | 朋友、作品、一、选择、办法、方法、东西、服务、地方、产品 |
| 今天 | 是、我、晚上、早上、在、我们、就、下午、又、你 | 是、我、晚上、早上、在、我们、下午、又、你、去 | 是、我、晚上、早上、在、我们、就、下午、又、你 |
| 明天 | 的、就、我、会、要、是、就要、去、就是、开始 | 我、要、是、就要、去、就是、开始、会更、早上、又 | 的、就、我、会、要、是、就要、去、就是、开始 |
| 天气 | 预报、的、不、很、好、热、变化、真、情况、一 | 预报、的、不、很、好、热、变化、真、情况、一 | 预报、的、不、很、好、热、变化、真、情况、一 |
| 现在 | 的、有、是、还、已经、就、不、都、也、在 | 的、有、是、还、已经、就、不、都、也、我们 | 的、有、是、还、已经、就、不、都、也、在 |
| 可以 | 在、免费、说、让、用、不、通过、了、看到、把 | 在、免费、说、让、用、不、通过、了、看到、把 | 在、免费、说、让、用、不、通过、了、看到、把 |
| 喜欢 | 的、你、上、我、他、的人、吃、看、一、去 | 的、你、上、我、他、的人、吃、看、一、去 | 的、你、上、我、他、的人、吃、看、一、去 |
| 想 | 你、去、让、我、的、做、在、不、看、找 | 你、去、让、我、的、做、在、不、看、找 | 你、去、让、我、的、做、在、不、看、找 |
| 吃饭 | 的、了、的时候、时、都、不、吧、睡觉、就、也 | 的、了、的时候、时、都、不、吧、睡觉、就、也 | 的、了、的时候、时、都、不、吧、睡觉、就、也 |
| 手机 | 号码、的、看、信息、铃声、及、号、看新闻、维修、电子 | 号码、的、看、信息、铃声、及、号、看新闻、维修、电子 | 号码、的、看、信息、铃声、及、号、看新闻、维修、电子 |
| 输入法 | 的、下载、皮肤、是、最、不、平台、设置、软件、中 | 的、下载、皮肤、是、最、不、平台、设置、软件、中 | 的、下载、皮肤、是、最、不、平台、设置、软件、中 |
| 中国 | 的、人、期刊、经济、证券、重要、最、企业、经营、优秀 | 的、期刊、经济、证券、重要、最、企业、经营、优秀、移动 | 的、人、期刊、经济、证券、重要、最、企业、经营、优秀 |
| 北京 | 市、到、奥运、二手、的、大学、时间、海淀、奥运会、朝阳 | 市、到、奥运、二手、的、大学、时间、海淀、朝阳、至 | 市、到、奥运、二手、的、大学、时间、海淀、朝阳、至 |
| 工作 | 的、地点、人员、经验、室、中、机会、者、会议、了 | 的、人员、经验、室、中、机会、和、站、时间、总结 | 的、地点、人员、经验、室、中、机会、者、会议、了 |
| 学习 | 的、实践、实践活动、和、之、了、之用、方法、园地、中 | 的、实践、实践活动、和、之、了、之用、方法、园地、中 | 的、实践、实践活动、和、之、了、之用、方法、园地、中 |
| 因为 | 我、有、我们、她、这、他们、在、它、不、没 | 有、这、在、不、没、是、自己、没有、那、这个 | 我、有、我们、她、这、他们、在、它、不、没 |
| 所以 | 我、我们、在、不、就、他、你、要、有、也 | 我、我们、在、不、就、他、要、有、也、没 | 我、我们、在、不、就、他、你、要、有、也 |
| 如果 | 你、您、不、有、我、是、没、没有、说、不是 | 你、您、不、我、是、没、没有、说、不是、我们 | 你、您、不、有、我、是、没、没有、说、不是 |
| 但是 | 在、他、我们、你、却、有、这、现在、没、如果 | 我们、却、这、现在、没、如果、也、她、还是、他们 | 在、他、我们、你、却、有、这、现在、没、如果 |
| 的 | 人、时候、一、是、话、不、最、生活、问题、事 | 人、时候、一、是、话、不、最、生活、问题、事 | 人、时候、一、是、话、不、最、生活、问题、事 |
| 了 | 一、我、他、不、自己、吧、很多、你、一下、机 | 一、我、他、不、自己、吧、很多、你、机、的 | 一、我、他、不、自己、吧、很多、你、机、的 |

## Diagnostic probes

These probes illustrate observed failure modes and ordinary relations; they do not define a general accuracy score.

| Pair present in top 10 | All | Unique | Dominant |
| --- | --- | --- | --- |
| 你好 → 像 | yes | no | no |
| 你好 → 运 | yes | no | no |
| 你好 → 久 | yes | no | no |
| 我 → 国 | yes | yes | yes |
| 了 → 机 | yes | yes | yes |
| 谢谢 → 你 | yes | yes | yes |
| 今天 → 晚上 | yes | yes | yes |
| 天气 → 预报 | yes | yes | yes |
| 我们 → 可以 | yes | yes | yes |

## Limits

Frequency products favor common words and may discard valid rare word boundaries. Unique-only filtering also removes genuine alternate continuations. Neither policy can identify a uniquely valid vocabulary split that is nevertheless a fragment of a single lexical word. Model wording and segmentation quality still need review. See boundary-comparison.json for a deterministic 100-context audit. No alternate policy is installed in the APK.
