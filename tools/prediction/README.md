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

The global merge and independent final test are complete; see the [merged report](../../docs/prediction-evaluation/WIKIMEDIA-MERGED-REPORT.md). Android lookup and memory measurement is documented in [Android benchmark](../../docs/prediction-evaluation/ANDROID-BENCHMARK.md). The app build uses the fixed gzip files under `data/prediction/`; CI verifies their SHA-256 and the generated AIXPRED1 index hashes.

The `Publish model packs` workflow runs `package_model_pack.py` after the same pinned-asset verification and uploads `aeix-model-wikimedia-char-v1.aixmodel` plus the remote `manifest.json` to the `model-packs` GitHub release. The Android app fetches that manifest for user-initiated downloads and can also import `.aixmodel` files locally; every pack embeds per-file SHA-256 and size values and a notice.
