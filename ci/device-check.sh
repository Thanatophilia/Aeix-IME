#!/usr/bin/env bash
set -u
mkdir -p screenshots
adb shell settings put secure show_ime_with_hard_keyboard 1
adb install -r app/build/outputs/apk/debug/app-debug.apk || exit 1
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
check_status=0
for navigation in gestural threebutton; do
    output="screenshots/$navigation"
    mkdir -p "$output"
    adb shell cmd overlay enable-exclusive --category "com.android.internal.systemui.navbar.$navigation" || exit 1
    sleep 3
    expected_mode=2
    if [ "$navigation" = threebutton ]; then expected_mode=0; fi
    actual_mode=$(adb shell settings get secure navigation_mode | tr -d '\r')
    echo "navigation=$navigation expected=$expected_mode actual=$actual_mode" | tee "$output/navigation.txt"
    if [ "$actual_mode" != "$expected_mode" ]; then exit 1; fi
    adb shell am force-stop org.aeix.ime
    adb shell pm clear org.aeix.ime
    adb shell ime enable org.aeix.ime/.AeixInputMethodService
    adb shell ime set org.aeix.ime/.AeixInputMethodService
    adb shell am start -W -n org.aeix.ime/.KeyboardPreviewActivity
    sleep 3
    # Direct instrumentation preserves the app and its screenshots after the test.
    adb shell am instrument -w -r org.aeix.ime.test/androidx.test.runner.AndroidJUnitRunner | tee "$output/instrumentation.txt"
    if [ "${PIPESTATUS[0]}" -ne 0 ]; then check_status=1; fi
    if ! grep -Eq '^OK \([0-9]+ tests?\)' "$output/instrumentation.txt"; then check_status=1; fi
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
