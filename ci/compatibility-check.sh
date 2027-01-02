#!/usr/bin/env bash
set -euo pipefail

test "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1
candidate=compatibility/Aeix-IME-0.9.5.1-rc.apk
runner=compatibility/instrumentation.apk
baseline=compatibility/baseline.apk
for apk in "$candidate" "$runner" "$baseline"; do test -f "$apk"; done
output=compatibility-evidence
mkdir -p "$output"

collect() {
    adb logcat -d > "$output/runtime.log" || true
    adb shell dumpsys input_method > "$output/input-method.txt" || true
    adb shell dumpsys package org.aeix.ime > "$output/package.txt" || true
}
trap collect EXIT

wait_for_framework() {
    local completed decrypt progress stable=0
    for attempt in {1..150}; do
        completed=$(adb shell getprop sys.boot_completed | tr -d '\r')
        decrypt=$(adb shell getprop vold.decrypt | tr -d '\r')
        progress=$(adb shell getprop vold.encrypt_progress | tr -d '\r')
        printf 'attempt=%s boot=%s vold.decrypt=%s encryption_progress=%s\n' \
            "$attempt" "$completed" "$decrypt" "$progress" >> "$output/boot-readiness.txt"
        if [ "$completed" = 1 ] && { [ -z "$decrypt" ] || [ "$decrypt" = trigger_restart_framework ]; } &&
            adb shell service check input_method | tr -d '\r' | grep -Fxq 'Service input_method: found'; then
            stable=$((stable + 1))
            if [ "$stable" -ge 3 ]; then return 0; fi
        else
            stable=0
        fi
        sleep 2
    done
    echo '::error::Android framework did not finish startup; boot evidence is retained'
    return 1
}
wait_for_framework

sdk=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
adb shell getprop ro.build.fingerprint > "$output/build-fingerprint.txt"
adb shell getprop ro.product.cpu.abilist > "$output/abis.txt"
adb shell settings put secure show_ime_with_hard_keyboard 1
if [ "$sdk" -ge 30 ]; then
    adb shell cmd connectivity airplane-mode enable
else
    adb shell settings put global airplane_mode_on 1
    adb shell am broadcast -a android.intent.action.AIRPLANE_MODE --ez state true
fi
adb shell svc wifi disable
adb shell svc data disable
test "$(adb shell settings get global airplane_mode_on | tr -d '\r')" = 1
adb shell settings get global airplane_mode_on > "$output/offline-mode.txt"

stop_target() {
    adb shell ime disable org.aeix.ime/.AeixInputMethodService || true
    adb shell am force-stop org.aeix.ime
}

run_phase() {
    local phase="$1" version="$2"
    local log="$output/$navigation/$phase.txt"
    local command_status=0
    adb shell am instrument -w -r \
        -e class org.aeix.ime.CompatibilityDeviceTest \
        -e compatibility_phase "$phase" -e expected_version "$version" \
        org.aeix.ime.test/androidx.test.runner.AndroidJUnitRunner | tee "$log" || command_status=$?
    adb pull /sdcard/Android/data/org.aeix.ime/files/aeix-compatibility/. "$output/$navigation/" || true
    if [ "$command_status" -ne 0 ] || ! grep -Eq '^OK \(1 test\)' "$log"; then
        echo "::error::API $sdk $navigation $phase failed; original evidence is retained"
        return 1
    fi
}

modes=legacy-threebutton
if [ "$sdk" -ge 29 ]; then modes="gestural threebutton"; fi
for navigation in $modes; do
    mkdir -p "$output/$navigation"
    if [ "$navigation" != legacy-threebutton ]; then
        adb shell cmd overlay enable-exclusive --category "com.android.internal.systemui.navbar.$navigation"
        expected_mode=0
        if [ "$navigation" = gestural ]; then expected_mode=2; fi
        actual_mode=
        for attempt in {1..20}; do
            actual_mode=$(adb shell settings get secure navigation_mode | tr -d '\r')
            if [ "$actual_mode" = "$expected_mode" ]; then break; fi
            sleep 1
        done
        test "$actual_mode" = "$expected_mode"
    fi
    printf 'sdk=%s navigation=%s\n' "$sdk" "$navigation" > "$output/$navigation/navigation.txt"
    stop_target
    adb install -r "$candidate"
    adb install -r "$runner"
    adb shell pm clear org.aeix.ime | grep -q Success
    run_phase fresh 0.9.5.1
    stop_target
    adb uninstall org.aeix.ime
    adb install "$baseline"
    adb install -r "$runner"
    run_phase seed 0.9.4
    stop_target
    adb install -r "$candidate"
    run_phase verify 0.9.5.1
    stop_target
    run_phase restart 0.9.5.1
done
