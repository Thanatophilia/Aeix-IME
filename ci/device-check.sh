#!/usr/bin/env bash
set -u
gradle connectedDebugAndroidTest
check_status=$?
mkdir -p screenshots
adb pull /sdcard/Android/data/org.aeix.ime/files/aeix-tests/. screenshots/ || true
adb logcat -d -s AndroidRuntime > screenshots/runtime.log
exit "$check_status"
