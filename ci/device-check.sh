#!/usr/bin/env bash
set -u
mkdir -p screenshots
adb shell settings put secure show_ime_with_hard_keyboard 1
adb install -r app/build/outputs/apk/debug/app-debug.apk || exit 1
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
adb shell ime enable org.aeix.ime/.AeixInputMethodService
adb shell ime set org.aeix.ime/.AeixInputMethodService
adb shell am start -W -n org.aeix.ime/.KeyboardPreviewActivity
sleep 3
# Direct instrumentation preserves the app and its screenshots after the test.
adb shell am instrument -w -r org.aeix.ime.test/androidx.test.runner.AndroidJUnitRunner | tee screenshots/instrumentation.txt
check_status=${PIPESTATUS[0]}
if ! grep -Eq '^OK \([0-9]+ tests?\)' screenshots/instrumentation.txt; then check_status=1; fi
adb pull /sdcard/Android/data/org.aeix.ime/files/aeix-tests/. screenshots/ || true
adb shell screencap -p /sdcard/aeix-last-screen.png
adb pull /sdcard/aeix-last-screen.png screenshots/last-screen.png || true
adb shell dumpsys input_method > screenshots/input-method.txt
adb shell dumpsys activity activities > screenshots/activities.txt
adb shell uiautomator dump /sdcard/aeix-window.xml
adb pull /sdcard/aeix-window.xml screenshots/window.xml || true
adb logcat -d > screenshots/runtime.log
exit "$check_status"
