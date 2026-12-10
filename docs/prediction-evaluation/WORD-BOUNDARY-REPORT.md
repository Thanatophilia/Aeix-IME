# Word-boundary corpus feasibility

This report evaluates corpus size and exact word-boundary preservation. It is not an accuracy benchmark or an APK feature.

| Source | Variant | Genre / split | License | Sentences | Han tokens | Unique words | Unique pairs |
| --- | --- | --- | --- | ---: | ---: | ---: | ---: |
| [UD Chinese-CFL](https://github.com/UniversalDependencies/UD_Chinese-CFL/blob/9cb1724ff3f633efe8e5b59d8f577841cc12577d/README.md) | Simplified Chinese | Chinese-learner essays; original test split | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/legalcode) | 451 | 6,316 | 1,473 | 3,950 |
| [UD Chinese-GSD](https://github.com/UniversalDependencies/UD_Chinese-GSD/blob/d01c0c04c7de341c85212f30c184d9b16a516ccc/README.md) | Traditional Chinese | Wikipedia; train split | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/legalcode) | 3,997 | 81,060 | 15,955 | 50,666 |
| [UD Chinese-PUD](https://github.com/UniversalDependencies/UD_Chinese-PUD/blob/21371e545b51464a9dd714f88efb03878cc8d111/README.md) | Traditional Chinese | 1000 translated news/Wikipedia sentences; test set | [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/legalcode) | 1,000 | 17,845 | 4,970 | 12,230 |
| [UD Chinese-HK](https://github.com/UniversalDependencies/UD_Chinese-HK/blob/a6b7e7dcc17f161694ec8fb9e27549490ba6e58f/README.md) | Traditional Chinese | film dialogue and Hong Kong Legislative Council proceedings; test set | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/legalcode) | 1,004 | 8,108 | 1,494 | 4,544 |

## Candidate samples

Candidates are observed within-source adjacent words, ranked by raw count. They are not predictions from a held-out test and do not prove general-use quality.

### UD Chinese-CFL
- 我：的（36）、不（15）、在（14）、来（10）、一（9）、觉得（9）、去（8）、要（8）、和（7）、看（7）、是（6）、跟（6）
- 我们：都（5）、不（4）、的（4）、一起（3）、会（3）、吃（3）、一（2）、仨（2）、做（2）、分手（2）、去（2）、很（2）
- 你：是（2）、一定（1）、周围（1）、就（1）、想（1）、是否（1）、的（1）、要（1）、走（1）
- 今天：的（1）
- 天气：变（1）、很（1）、明显（1）、是（1）、特别（1）、虽然（1）、越发（1）、风和日丽（1）
- 喜欢：我（2）、吃（1）、学校（1）、早晨（1）、的（1）
- 中国：的（5）、前（3）、以后（2）、一样（1）、上班（1）、了（1）、印象（1）、女朋友（1）、学（1）、学习（1）、家庭（1）、小吃（1）
- 谢谢：—

### UD Chinese-GSD
- 我：的（7）、對（2）、從（2）、一（1）、一樣（1）、不（1）、不停（1）、不能（1）、之中（1）、只（1）、學到（1）、就（1）
- 我們：的（4）、對（2）、所（2）、不（1）、只（1）、同僚（1）、在（1）、已（1）、帶來（1）、悲痛（1）、會（1）、為（1）
- 你：的（6）、不同（1）、來（1）、全家（1）、只（1）、吐（1）、周遭（1）、想（1）、是（1）、要（1）、這麼（1）
- 今天：我們（1）、最（1）、畫（1）、的（1）、能（1）
- 天氣：異常（1）、週期（1）
- 喜歡：上（1）、做（1）、在（1）、往（1）、的（1）、花費（1）、責怪（1）、這（1）、騎馬（1）
- 中國：大陸（15）、的（9）、國民（8）、人民（7）、共產（6）、歷史（5）、江蘇（5）、古代（4）、海（4）、中央（3）、伊斯蘭（3）、抗（3）
- 謝謝：—

### UD Chinese-PUD
- 我：的（5）、也（2）、已經（2）、會（2）、發現（2）、覺得（2）、認為（2）、都（2）、不（1）、不想（1）、不會（1）、事後（1）
- 我們：的（6）、在（3）、必須（3）、會（2）、有（2）、不（1）、不能（1）、乘風破浪（1）、也（1）、今晚（1）、去（1）、可以（1）
- 你：必須（2）、更（2）、的（2）、知道（2）、主導（1）、抵抗（1）、會（1）、要（1）
- 今天：上午（2）
- 天氣：預報（2）、控制（1）、而（1）
- 喜歡：五彩繽紛（1）、和（1）、我（1）、把玩（1）、音樂（1）
- 中國：將（2）、不得（1）、內地（1）、公司（1）、再次（1）、在（1）、地方（1）、大使（1）、戰敗（1）、日益（1）、為（1）、的（1）
- 謝謝：—

### UD Chinese-HK
- 我：不（29）、的（15）、想（12）、希望（10）、認為（10）、是（8）、也（7）、已（7）、要（7）、在（6）、就（6）、現在（6）
- 我們：是（6）、不（5）、今天（2）、就（2）、快（2）、感到（2）、提供（2）、選舉（2）、都（2）、一向（1）、一起（1）、也（1）
- 你：的（14）、不（10）、可以（7）、在（6）、要（6）、剛才（5）、說（5）、先（4）、給（4）、付（3）、去（3）、呀（3）
- 今天：的（4）、是（3）、不（2）、內（1）、可以（1）、我（1）、我們（1）、扭（1）、星期二（1）、星期四（1）、會議（1）
- 天氣：—
- 喜歡：唱歌（3）、的（2）、黎明（2）、什麼（1）、哪個（1）、陳奕迅（1）
- 中國：—
- 謝謝：主席（1）、你（1）

## Interpretation

These sources keep token boundaries, so they avoid reconstructing word splits from concatenated model keys. The Simplified Chinese learner corpus is directly script-compatible but only a small learner-essay test set. The larger GSD treebank is Traditional Chinese Wikipedia text. PUD is translated Traditional Chinese test text; HK is Traditional Chinese film and legislative material. A raw merge improves counts on paper but mixes scripts, genres and held-out splits, so it is diagnostic only.

No single source here is suitable as a complete general-purpose prediction corpus. Use these sets as tokenization and pipeline fixtures, not as the production language model. The next source search should prioritize a larger, licensed Simplified Chinese corpus with reproducible preprocessing and explicit word boundaries. If none is suitable, compare a word-segmented CC-licensed text corpus with a character-level Wikipedia model; keep the two approaches separate.

Before packaging any derived model, preserve source attribution and verify CC BY-SA obligations and the underlying text rights. A BSD license on a processing script does not change the source-data license.

Every input file is pinned by commit and SHA-256 in ud_sources.json. See each linked source README for corpus composition, license and citations.
