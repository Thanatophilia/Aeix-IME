#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
input_dir="${1:?pass the directory containing the pinned merged gzip indexes}"
output_dir="${2:-app/src/main/assets/prediction}"
python tools/prediction/build_fixed_index.py --source "$input_dir" --out "$output_dir"
(
    cd "$output_dir"
    printf '%s  %s\n' \
        ddda6225ecee706bccfaf198350a8e24d9293a542495338d87045b192fe2a8e7 merged-bigram-top5.aixp \
        325893c1932b7e30a2189ac5d4d6e84eddb55b81dc7b29cb94670724b873d77e merged-trigram-top5.aixp \
        | sha256sum -c -
)
cp docs/prediction-evaluation/WIKIMEDIA-MERGED-REPORT.json "$output_dir/model-source-report.json"
cp tools/prediction/notices/wikimedia-prediction.txt "$output_dir/NOTICE.txt"
rm "$output_dir/fixed-query-fixtures.json"
