# Offline next-word data experiment

This directory validates post-commit prediction: commit 我 and offer the following word. It does not change the current APK.

Run on Linux with Python 3.12, SQLite and a C++17 compiler:

    python tools/prediction/build.py --cache /tmp/aeix-prediction-inputs --out /tmp/aeix-prediction-results

The manually dispatched Offline prediction data experiment GitHub workflow runs this twice, compares generated SQLite/gzip/audit files and publishes the report and source notices as an artifact. Network is needed only to obtain pinned public build inputs.

- sources.json: immutable model/vocabulary revisions, file SHA-256 values and license links.
- export_grammar.cc: enumerate the model Darts array without a 256-way scan per node.
- verify_grammar.cc: cross-check sampled keys with upstream Darts and an independent Octagram encoder.
- build.py: Unicode round trips, vocabulary-valid boundary inference, ranked exact-context SQLite index, integrity and query-plan checks, timings and sample output.

The model stores concatenated text rather than explicit word boundaries. Inferred splits can be ambiguous; the report counts them. Essay validates words and breaks rank ties, without injecting word-prefix completions. This experiment has no held-out accuracy corpus and makes no Android latency claim. Review sample quality before shipping data or implementing the candidate-bar UI.

Generated outputs and downloaded data belong outside the repository. The artifact carries LGPL-3.0 model/vocabulary notices and BSD source-reference notices. APK distribution is a separate implementation step; the project final license remains undecided.

The completed [evaluation report](../../docs/prediction-evaluation/README.md) records the measurements and three boundary-policy comparisons. The current inferred-boundary data did not meet the quality bar for APK integration. The next data step is to evaluate sources that preserve the previous-word / next-word boundary.
