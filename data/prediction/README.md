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
| dialogue-phrase-top5.aixp | e9f03ee7acf7d164b77e391949f6881a2dcf16cb6a4f5ef0c81b6d4376d6c499 |

Model parameters: max context 4 Han characters, max 49 candidates per context,
max 4 Han characters per candidate token; 775,239 contexts, 65,535 tokens,
5,814 scalar characters. The index uses compact AIXPRED2 version 2 records
(per-section offset table plus variable-length candidate lists). The training pipeline and evaluation report live in
the separate `Thanatophilia/aeix-lccc-model` repository. See `NOTICE.txt` and
`model-source-report.json` for sources, licenses, evaluation metrics and limits.

Traditional-to-simplified conversion and tokenization are applied to the
training corpus only; the index contains aggregated context-to-continuation
counts and no original sentences or user data.
