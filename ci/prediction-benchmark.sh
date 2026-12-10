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
  -e class org.aeix.ime.PredictionIndexBenchmarkTest \
  -e prediction_benchmark true \
  org.aeix.ime.test/androidx.test.runner.AndroidJUnitRunner \
  | tee prediction-benchmark-results/instrumentation.txt
if ! grep -Eq '^OK \(1 test\)' prediction-benchmark-results/instrumentation.txt; then exit 1; fi
adb pull /sdcard/Android/data/org.aeix.ime/files/aeix-tests/prediction-index-benchmark.json prediction-benchmark-results/
adb logcat -d > prediction-benchmark-results/runtime.log
python - <<'PY'
import json
from pathlib import Path
path = Path('prediction-benchmark-results/prediction-index-benchmark.json')
result = json.loads(path.read_text())
assert result['contexts'] == 1290461
assert result['queries_per_pass'] == 4096
print(json.dumps(result, ensure_ascii=False, indent=2))
PY
