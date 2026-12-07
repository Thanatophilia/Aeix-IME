# Aeix-IME

An offline-first Android input method. This initial milestone provides a basic QWERTY keyboard and the Android IME service; Rime/librime, pinyin composition, and user-editable layouts are planned follow-up work.

## Build

Open this project in Android Studio or run `gradle assembleDebug` with JDK 17 and Android SDK 35 installed. GitHub Actions builds a debug APK on pushes to `main` and `master` and publishes it as the `aeix-ime-debug-apk` workflow artifact.

## Install and enable

Install `app/build/outputs/apk/debug/app-debug.apk`, then enable **Aeix IME** under Android Settings → System → Languages & input → On-screen keyboard. Select it from the keyboard switcher when editing text.

The current English/Chinese key toggles the keyboard's language indicator. Chinese conversion is not included yet; letters are committed directly until the Rime engine is integrated.

## Basic keyboard (0.1.4)

The custom Canvas view measures its height at 256 dp in portrait and up to 184 dp in landscape, with a further cap for small windows. The IME reserves system navigation insets and keeps the application editor visible instead of using fullscreen extract mode. Layout cells are shared by drawing and touch hit testing; the second QWERTY row is centred with equal letter widths.

Shift supports one uppercase letter and double-tap caps lock. The bottom row provides a symbol page, comma, language indicator, space, period, and the editor action/Enter key. Long-press the globe to open Android's input method picker. The launcher is a setup screen and real multiline editor, not an embedded keyboard preview.

The keys and user-adjustable bottom spacer are separate views. Bottom spacer defaults to 0 dp and can be adjusted from 0 to 64 dp in the launcher; portrait and landscape values are stored separately. System navigation and mandatory-gesture insets define the safe bottom edge; when those are unavailable, the app falls back to system-gesture insets and the Android navigation-bar frame height. Extra spacing is added below that safe edge, after subtracting any space already reserved by the IME window.

CI runs geometry tests and an Android 35 emulator check against the real enabled IME in gesture and three-button navigation modes. It measures the actual keyboard View against the system WindowInsets at 0 dp and 24 dp, then taps all 26 letters in portrait and landscape and checks Shift, caps lock, deletion, symbols, punctuation, space, newline, the system picker, and editor text preservation on rotation. Screenshots and instrumentation results are saved as `keyboard-device-evidence`.
