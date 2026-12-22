# Built-in LCCC + OpenSubtitles dialogue model

This is the phrase-level (AIXPRED2) prediction model bundled in the Aeix IME
APK. It was trained on LCCC-base (MIT) and OPUS OpenSubtitles v2018 Chinese
monolingual subtitles, with jieba (MIT) for build-time word segmentation and
OpenCC `t2s` (Apache-2.0) for traditional-to-simplified normalization.

Run `bash ci/prepare-prediction.sh data/prediction` before building the APK.
The script verifies the index SHA-256 and stages the index, notice, license
texts and source report into `app/src/main/assets/prediction/`.

| File | SHA-256 |
| --- | --- |
| dialogue-phrase-top5.aixp | d129e2c14e464cdbe1132d10920652e625c13507605ff163337983cf3a957a46 |

Model parameters: max context 4 Han characters, max 5 candidates per context,
max 4 Han characters per candidate token; 775,260 contexts, 56,841 tokens,
5,905 scalar characters. The training pipeline and evaluation report live in
the separate `Thanatophilia/aeix-lccc-model` repository. See `NOTICE.txt` and
`model-source-report.json` for sources, licenses, evaluation metrics and limits.

Traditional-to-simplified conversion and tokenization are applied to the
training corpus only; the index contains aggregated context-to-continuation
counts and no original sentences or user data.
