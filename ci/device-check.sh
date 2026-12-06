#!/usr/bin/env bash
set -u
adb shell settings put secure show_ime_with_hard_keyboard 1
gradle connectedDebugAndroidTest
check_status=$?
mkdir -p screenshots
adb pull /sdcard/Android/data/org.aeix.ime/files/aeix-tests/. screenshots/ || true
adb shell screencap -p /sdcard/aeix-last-screen.png
adb pull /sdcard/aeix-last-screen.png screenshots/last-screen.png || true
adb shell dumpsys input_method > screenshots/input-method.txt
adb shell dumpsys activity activities > screenshots/activities.txt
adb shell uiautomator dump /sdcard/aeix-window.xml
adb pull /sdcard/aeix-window.xml screenshots/window.xml || true
adb logcat -d > screenshots/runtime.log
find app/build -name '*.xml' -o -name '*.html'
exit "$check_status"
