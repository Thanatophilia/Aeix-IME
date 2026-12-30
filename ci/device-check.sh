#!/usr/bin/env bash
set -u
mkdir -p screenshots
original_scale=$(adb shell settings get global animator_duration_scale | tr -d '\r')
restore_scale() {
    if [ "$original_scale" = null ]; then
        adb shell settings delete global animator_duration_scale
    else
        adb shell settings put global animator_duration_scale "$original_scale"
    fi
}
test -n "$original_scale" || exit 1
trap restore_scale EXIT
adb shell settings put global animator_duration_scale 2 || exit 1
adb shell settings get global animator_duration_scale > screenshots/animation-scale.txt
adb shell settings put secure show_ime_with_hard_keyboard 1
apk_path="${AEIX_APK_PATH:-app/build/outputs/apk/debug/app-debug.apk}"
runner_path="${AEIX_INSTRUMENTATION_APK_PATH:-app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk}"
test -f "$apk_path" || { echo "Missing APK: $apk_path" >&2; exit 1; }
test -f "$runner_path" || { echo "Missing instrumentation APK: $runner_path" >&2; exit 1; }
adb install -r "$apk_path" || exit 1
adb install -r "$runner_path" || exit 1
# Prove first-use dictionary deployment and conversion without a network.
adb shell cmd connectivity airplane-mode enable || exit 1
adb shell svc wifi disable || exit 1
adb shell svc data disable || exit 1
adb shell settings get global airplane_mode_on > screenshots/offline-mode.txt
if ! grep -q '^1' screenshots/offline-mode.txt; then exit 1; fi
check_status=0
instrumentation_args=()
if [ -n "${AEIX_TEST_CLASS:-}" ]; then instrumentation_args=(-e class "$AEIX_TEST_CLASS"); fi
report_failures() {
    local severity="$1" log="$2"
    awk -v level="$severity" -v mode="$navigation" '
        /^INSTRUMENTATION_STATUS: class=org\.aeix\.ime\.[[:alnum:]_]+\r?$/ {
            split($0, fields, "="); suite = fields[2]; sub(/\r$/, "", suite)
        }
        /^INSTRUMENTATION_STATUS: test=[[:alnum:]_]+\r?$/ {
            split($0, fields, "="); test = fields[2]; sub(/\r$/, "", test)
        }
        /^INSTRUMENTATION_STATUS: stack=/ {
            if (match($0, /stack=[[:alnum:]_.]+/)) reason = substr($0, RSTART + 6, RLENGTH - 6)
        }
        !source && /at org\.aeix\.ime\./ && match($0, /[[:alnum:]_]+\.kt:[0-9]+/) {
            source = substr($0, RSTART, RLENGTH)
        }
        /^INSTRUMENTATION_STATUS_CODE: -[12]\r?$/ {
            printf "::%s::%s - %s#%s %s %s\n", level, mode, suite, test, reason, source
            failures++
        }
        /^INSTRUMENTATION_STATUS_CODE:/ { suite = test = reason = source = "" }
        END {
            if (!failures) printf "::%s::%s - instrumentation did not finish successfully. Check the device evidence artifact.\n", level, mode
        }
    ' "$log"
}

for navigation in gestural threebutton; do
    output="screenshots/$navigation"
    mkdir -p "$output"
    rm -f "$output"/instrumentation*.txt "$output/retry.txt"
    adb shell cmd overlay enable-exclusive --category "com.android.internal.systemui.navbar.$navigation" || exit 1
    sleep 3
    expected_mode=2
    if [ "$navigation" = threebutton ]; then expected_mode=0; fi
    actual_mode=
    for navigation_attempt in {1..15}; do
        actual_mode=$(adb shell settings get secure navigation_mode | tr -d '\r')
        if [ "$actual_mode" = "$expected_mode" ]; then break; fi
        sleep 2
    done
    echo "navigation=$navigation expected=$expected_mode actual=$actual_mode" | tee "$output/navigation.txt"
    if [ "$actual_mode" != "$expected_mode" ]; then exit 1; fi
    run_instrumentation() {
        local attempt="$1"
        local log="$output/instrumentation-attempt-$attempt.txt"

        # Instrumentation restarts the target process. Unbind our IME first so Android
        # cannot retain a dead service connection; the running test selects Aeix and
        # opens its editor after instrumentation has started.
        adb shell ime reset || return 1
        adb shell am force-stop org.aeix.ime
        adb shell pm clear org.aeix.ime || return 1
        adb shell ime enable org.aeix.ime/.AeixInputMethodService || return 1
        local soak_args=()
        # Opt into one extended run. Keep focused checks and the second navigation short.
        if [ "$navigation" = gestural ] && [ -z "${AEIX_TEST_CLASS:-}" ] && git log -1 --format=%B | grep -Fq '[ime-soak]'; then
            soak_args=(-e soak_seconds 600)
        fi
        # Direct instrumentation preserves the app and its screenshots after the test.
        adb shell am instrument -w -r "${instrumentation_args[@]}" "${soak_args[@]}" org.aeix.ime.test/androidx.test.runner.AndroidJUnitRunner | tee "$log"
        local instrument_code="${PIPESTATUS[0]}"
        if [ "$instrument_code" -eq 0 ] && grep -Eq '^OK \([0-9]+ tests?\)' "$log"; then
            cp "$log" "$output/instrumentation.txt"
            return 0
        fi
        if grep -Eqi 'keyDispatchingTimedOut|Input dispatching timed out' "$log"; then
            echo "::warning::$navigation attempt $attempt reported an input dispatch timeout"
        fi
        if [ "$attempt" -eq 1 ] && [ "${AEIX_NO_TEST_RETRY:-false}" != true ]; then
            report_failures warning "$log"
        else
            report_failures error "$log"
        fi
        return 1
    }

    if ! run_instrumentation 1; then
        if [ "${AEIX_NO_TEST_RETRY:-false}" = true ]; then
            check_status=1
        else
            echo "Instrumentation failed for $navigation; retrying after a clean IME restart" | tee "$output/retry.txt"
            if ! run_instrumentation 2; then check_status=1; fi
        fi
    fi
    adb pull /sdcard/Android/data/org.aeix.ime/files/aeix-tests/. "$output/" || true
    adb shell screencap -p /sdcard/aeix-last-screen.png
    adb pull /sdcard/aeix-last-screen.png "$output/last-screen.png" || true
    adb shell dumpsys input_method > "$output/input-method.txt"
    adb shell dumpsys window windows > "$output/windows.txt"
    adb shell uiautomator dump /sdcard/aeix-window.xml
    adb pull /sdcard/aeix-window.xml "$output/window.xml" || true
    adb logcat -d > "$output/runtime.log"
done
exit "$check_status"
