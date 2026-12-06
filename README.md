# Aeix-IME

An offline-first Android input method. This initial milestone provides a basic QWERTY keyboard and the Android IME service; Rime/librime, pinyin composition, and user-editable layouts are planned follow-up work.

## Build

Open this project in Android Studio or run `gradle assembleDebug` with JDK 17 and Android SDK 35 installed. GitHub Actions builds a debug APK on pushes to `main` and `master` and publishes it as the `aeix-ime-debug-apk` workflow artifact.

## Install and enable

Install `app/build/outputs/apk/debug/app-debug.apk`, then enable **Aeix IME** under Android Settings → System → Languages & input → On-screen keyboard. Select it from the keyboard switcher when editing text.

The current English/Chinese key toggles the keyboard's language indicator. Chinese conversion is not included yet; letters are committed directly until the Rime engine is integrated.
