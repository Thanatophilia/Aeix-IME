# Engine and data provenance

Except for files or components listed below or carrying their own license notice, Aeix-authored software in this repository is licensed under GPL-3.0-or-later; see [LICENSE](LICENSE). The Android UI and JNI adapter are Aeix implementations. No Trime/Fcitx frontend code is included.

| Component | Pinned source | License notice |
| --- | --- | --- |
| Curated symbol catalog | Adapted selection from [Aesthetic Unicode Dataset](https://github.com/Flavioce1/aesthetic-unicode-dataset); Rime Ice's `symbols_v.yaml` was consulted as a category reference only | Aesthetic dataset by Flavioce1, CC BY 4.0; attribution and the full license are included in `app/src/main/assets/symbol-catalog/`. Aeix filters and reclassifies single Unicode symbols. No Rime YAML or GPL code is included. |
| Unicode Emoji 15.1 keyboard data | https://github.com/unicode-org/unicodetools/tree/dab2709cbea876ec702b6cb150921e8e611e4891/unicodetools/data/emoji/15.1 | Unicode License v3, included as `app/src/main/assets/emoji/UNICODE-LICENSE.txt`; the checked-in TSV contains fully-qualified emoji sequence, group and English name fields derived from `emoji-test.txt` |
| librime 1.18.0 | https://github.com/rime/librime/tree/1c0a468e7fff2b2763400abe1e892ed66d08b00e | Upstream LICENSE |
| Full-pinyin dictionary | https://github.com/rime/rime-pinyin-simp/tree/0c6861ef7420ee780270ca6d993d18d4101049d0 | Upstream Apache-2.0 LICENSE and AUTHORS; derived from Android Pinyin IME |
| Xiaohe double-pinyin spelling and preedit mappings | Adapted from https://github.com/rime/rime-double-pinyin/tree/01a13287cbd27819be1c34fa1ddc1b3643d5001b | GPL-3.0; upstream LICENSE is staged into the APK |
| Boost 1.88.0 | https://archives.boost.io/release/1.88.0/source/ | LICENSE_1_0.txt; archive SHA-256 checked in ci/prepare-rime.sh |
| yaml-cpp, LevelDB, marisa-trie, OpenCC | Commits pinned by librime's submodules | Respective upstream license files |
| Darts clone and RapidJSON 1.1.0 | Bundled OpenCC dependency sources | Darts COPYING.md and RapidJSON license.txt; only the RapidJSON headers are compiled |
| Android NDK libc++ runtime | NDK 28.2.13676358 | NDK/toolchain NOTICE files staged during the CI build |

`ci/prepare-rime.sh` stages these notices into `app/src/main/assets/licenses/` for distribution inside the APK. Engine sources and dependencies are fetched at build time; the resulting APK includes the native engine and the full dictionary. Input does not fetch network data.

The `aeix_pinyin` schema is maintained here, with the upstream pinyin_simp dictionary. The `aeix_flypy` schema adapts the official Xiaohe double-pinyin key and preedit mappings to the same dictionary, omitting reverse-stroke lookup and external presets. `ci/prepare-rime.sh` stages its GPL-3.0 notice and applies the small patch in `native/patches/` to the pinned librime script translator so Aeix can constrain the existing syllable graph for the candidate-page pinyin rail; the patch retains the upstream BSD license and does not add an engine dependency.

## Offline dialogue prediction data (built-in)

The bundled prediction model is an AIXPRED2 phrase model trained on LCCC-base (Large-scale Cleaned Chinese Conversation corpus, MIT; https://huggingface.co/datasets/silver/lccc, original project https://github.com/thu-coai/CDial-GPT) and OPUS OpenSubtitles v2018 Chinese monolingual subtitles (https://object.pouta.csc.fi/OPUS-OpenSubtitles/v2018/mono/zh_cn.txt.gz; OpenSubtitles / OPUS terms, accepted by the project owner 2026-10-10). The jieba 0.42.1 dictionary (MIT) is used at build time for word segmentation; OpenCC (Apache-2.0) converts traditional characters to simplified in the subtitle text. Only aggregated context-to-continuation counts are shipped in the index; no original sentences, subtitle text, or personal input history is included.

The pinned index and its `NOTICE.txt`, `LICENSE-MIT-LCCC.txt`, `LICENSE-MIT-jieba.txt`, `LICENSE-APACHE-2.0.txt` and `model-source-report.json` are checked in under `data/prediction/`. `ci/prepare-prediction.sh` verifies the index SHA-256 and stages them into `app/src/main/assets/prediction/` inside the APK. The training pipeline, model pack and evaluation report are maintained in the separate `Thanatophilia/aeix-lccc-model` repository; the held-out metrics and limits are recorded in its `REPORT.md` and `model-source-report.json`. The separated legacy Wikimedia character model is no longer bundled or built by default.

Model packs distributed through the `model-packs` GitHub release carry their own `manifest.json` and notice files. The app verifies each pack's archive and file SHA-256 values and preserves the pack's `NOTICE.txt` for attribution. The `Publish model packs` workflow builds and publishes the optional `dialogue-phrase-v1` pack described below; the former Wikimedia character pack is no longer part of the default build or manifest.

## Offline dialogue phrase prediction data

The optional `dialogue-phrase-v1` model pack is derived from Tatoeba Chinese sentences (CC BY 2.0 FR; https://tatoeba.org), KdConv (Apache-2.0; https://github.com/thu-coai/KdConv/tree/653db76432de09a004ba708a68f8bbd5500e6bec) and CPED (Apache-2.0; https://github.com/scutcyr/CPED/tree/1e4b81c28a123f22387e06664f37e5dc9322380f). The Rime `pinyin_simp` dictionary (Apache-2.0, derived from Android PinyinIME) is used at build time for word segmentation, and OpenCC (Apache-2.0) normalizes traditional characters. Only aggregated token n-gram counts are shipped in the AIXPRED2 index; the pack includes `NOTICE.txt`, `LICENSE-APACHE-2.0.txt` and `LICENSE-CC-BY-2.0-FR.txt`. Source files are pinned by URL and SHA-256 in `tools/prediction/dialogue_sources.json`; held-out corpus metrics and limits are documented in `docs/prediction-evaluation/DIALOGUE-PHRASE-REPORT.md`.
