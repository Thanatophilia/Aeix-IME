# Offline next-word data experiment

This directory contains the reproducible research pipeline for post-commit prediction. The fixed Wikimedia character model built from its checked-in gzip inputs is now used by the APK; the separate Essay/Octagram experiments below remain research-only.

Run on Linux with Python 3.12, SQLite and a C++17 compiler:

    python tools/prediction/build.py --cache /tmp/aeix-prediction-inputs --out /tmp/aeix-prediction-results

The manually dispatched Offline prediction data experiment GitHub workflow runs this twice, compares generated SQLite/gzip/audit files and publishes the report and source notices as an artifact. Network is needed only to obtain pinned public build inputs.

- sources.json: immutable model/vocabulary revisions, file SHA-256 values and license links.
- export_grammar.cc: enumerate the model Darts array without a 256-way scan per node.
- verify_grammar.cc: cross-check sampled keys with upstream Darts and an independent Octagram encoder.
- build.py: Unicode round trips, vocabulary-valid boundary inference, ranked exact-context SQLite index, integrity and query-plan checks, timings and sample output.

The model stores concatenated text rather than explicit word boundaries. Inferred splits can be ambiguous; the report counts them. Essay validates words and breaks rank ties, without injecting word-prefix completions. This experiment has no held-out accuracy corpus and makes no Android latency claim. Review sample quality before shipping data or implementing the candidate-bar UI.

Generated outputs and downloaded data belong outside the repository. The artifact carries LGPL-3.0 model/vocabulary notices and BSD source-reference notices. APK distribution is a separate implementation step; the project final license remains undecided.

The Octagram evaluation records the measurements and boundary-policy comparisons. The UD evaluation verifies real adjacent-word boundaries and documents why available corpora are too small or mismatched for release. The user-facing example is next-character prediction; the fixed Wikimedia snapshot has now been merged and evaluated on disjoint article ids. The Android index benchmark documented below is complete, and the application build now generates the fixed indexes before packaging.

The pinned Wikimedia evaluator is under evaluate_wikimedia_char_model.py. It keeps article IDs disjoint between training and validation, converts to Simplified Chinese with pinned OpenCC, tests trigram plus bigram backoff, and sweeps count thresholds. The manually dispatched workflow runs all six Parquet shards as separate jobs to keep memory bounded. The current one-shard result is recorded in docs/prediction-evaluation/WIKIMEDIA-CHAR-REPORT.md; it remains research evidence for quality limits, while the fixed merged model is packaged as generated AIXPRED1 assets.

The global merge and independent final test are complete; see the [merged report](../../docs/prediction-evaluation/WIKIMEDIA-MERGED-REPORT.md). Android lookup and memory measurement is documented in [Android benchmark](../../docs/prediction-evaluation/ANDROID-BENCHMARK.md). The legacy Wikimedia gzip inputs described here were replaced as the built-in source by the LCCC + OpenSubtitles AIXPRED2 phrase model under `data/prediction/`; CI verifies that index SHA-256. The Wikimedia tools and reports remain as research records.

The `Publish model packs` workflow runs `package_model_pack.py` after the same pinned-asset verification and uploads `aeix-model-wikimedia-char-v1.aixmodel` plus the merged remote `manifest.json` to the `model-packs` GitHub release. The Android app fetches that manifest for user-initiated downloads and can also import `.aixmodel` files locally; every pack embeds per-file SHA-256 and size values and a notice.

The same workflow builds the optional `dialogue-phrase-v1` AIXPRED2 phrase pack:

- `prepare_dialogue_corpus.py` downloads the pinned Tatoeba, KdConv and CPED files and Rime `pinyin_simp` dictionary listed in `dialogue_sources.json`, verifies every SHA-256, normalizes with OpenCC `t2s`, and writes train/dev/test utterance files.
- `build_phrase_index.py` segments Han runs with maximum matching over Rime dictionary words, counts next-token transitions for 1–4 Han characters of context, and writes `dialogue-phrase-top5.aixp` with a token table and per-length binary-search sections.
- `evaluate_phrase_index.py` measures coverage and top-1/top-3/top-5 token accuracy on held-out dev/test splits and writes `docs/prediction-evaluation/DIALOGUE-PHRASE-REPORT.md` and `.json`.
- `package_model_pack.py --model-type phrase-ngram` packages the verified index and notices, and `merge_model_manifests.py` combines both packs into one online manifest. The `publish` workflow input can be set to `false` to build and upload reports without updating the release assets.
