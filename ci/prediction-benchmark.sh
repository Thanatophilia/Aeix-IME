#!/usr/bin/env bash
set -euo pipefail
mkdir -p prediction-benchmark-results
cp app/src/androidTest/assets/prediction/WIKIMEDIA-MERGED-REPORT.json prediction-benchmark-results/model-source-report.json
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell cmd connectivity airplane-mode enable
adb shell svc wifi disable
adb shell svc data disable
adb shell settings get global airplane_mode_on > prediction-benchmark-results/offline-mode.txt
if ! grep -q '^1' prediction-benchmark-results/offline-mode.txt; then exit 1; fi
adb shell am force-stop org.aeix.ime
adb shell am instrument -w -r \
  -e class org.aeix.ime.PredictionIndexBenchmarkTest,org.aeix.ime.FixedMappedIndexBenchmarkTest \
  -e prediction_benchmark true \
  org.aeix.ime.test/androidx.test.runner.AndroidJUnitRunner \
  | tee prediction-benchmark-results/instrumentation.txt
if ! grep -Eq '^OK \(2 tests\)' prediction-benchmark-results/instrumentation.txt; then exit 1; fi
adb pull /sdcard/Android/data/org.aeix.ime/files/aeix-tests/prediction-index-benchmark.json prediction-benchmark-results/
adb pull /sdcard/Android/data/org.aeix.ime/files/aeix-tests/prediction-fixed-binary-benchmark.json prediction-benchmark-results/
adb logcat -d > prediction-benchmark-results/runtime.log
python - <<'PY'
import json
from pathlib import Path
root = Path('prediction-benchmark-results')
sqlite = json.loads((root / 'prediction-index-benchmark.json').read_text())
binary = json.loads((root / 'prediction-fixed-binary-benchmark.json').read_text())
assert sqlite['contexts'] == binary['contexts'] == 1290461
assert sqlite['queries_per_pass'] == 8192
assert binary['random_queries_per_pass'] == 8192
result = {'sqlite': sqlite, 'fixed_binary_mmap': binary}
(root / 'prediction-index-comparison.json').write_text(json.dumps(result, ensure_ascii=False, indent=2) + '\n')
print(json.dumps(result, ensure_ascii=False, indent=2))
PY
