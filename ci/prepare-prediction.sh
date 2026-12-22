#!/usr/bin/env bash
# Stage the built-in LCCC + OpenSubtitles phrase model into the application assets.
set -euo pipefail
cd "$(dirname "$0")/.."
input_dir="${1:-data/prediction}"
output_dir="${2:-app/src/main/assets/prediction}"
(
    cd "$input_dir"
    printf '%s  %s\n' \
        e9f03ee7acf7d164b77e391949f6881a2dcf16cb6a4f5ef0c81b6d4376d6c499 dialogue-phrase-top5.aixp \
        | sha256sum -c -
)
mkdir -p "$output_dir"
rm -f "$output_dir"/*
cp "$input_dir/dialogue-phrase-top5.aixp" "$output_dir/"
cp "$input_dir/NOTICE.txt" "$output_dir/"
cp "$input_dir/model-source-report.json" "$output_dir/"
cp "$input_dir/LICENSE-MIT-LCCC.txt" "$output_dir/"
cp "$input_dir/LICENSE-MIT-jieba.txt" "$output_dir/"
cp "$input_dir/LICENSE-APACHE-2.0.txt" "$output_dir/"
echo "Staged built-in prediction model in $output_dir"
ls -l "$output_dir"
