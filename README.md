# Aeix-IME

An offline-first Android input method. This initial milestone provides a basic QWERTY keyboard and the Android IME service; Rime/librime, pinyin composition, and user-editable layouts are planned follow-up work.

## Build

Open this project in Android Studio or run `gradle assembleDebug` with JDK 17 and Android SDK 35 installed. GitHub Actions builds a debug APK on pushes to `main` and `master` and publishes it as the `aeix-ime-debug-apk` workflow artifact.

## Install and enable

Install `app/build/outputs/apk/debug/app-debug.apk`, then enable **Aeix IME** under Android Settings → System → Languages & input → On-screen keyboard. Select it from the keyboard switcher when editing text.

The current English/Chinese key toggles the keyboard's language indicator. Chinese conversion is not included yet; letters are committed directly until the Rime engine is integrated.

## Basic keyboard (0.1.8)

The input area defaults to 30% of the current window/display height. It can be adjusted from 20% to 50% in the launcher, with portrait and landscape settings saved separately. The height budget covers the keys and the future preedit/candidate views together; the header is currently hidden and consumes no space. System navigation insets and extra bottom spacing are outside this budget. Pixel bounds are used instead of editor height or a fixed dp value, so opening the IME cannot change the percentage's denominator. The IME keeps the application editor visible instead of using fullscreen extract mode. Layout cells are shared by drawing and touch hit testing; the second QWERTY row is centred with equal letter widths.

Shift supports one uppercase letter and double-tap caps lock. The Shift arrow is hollow in lowercase and filled for one-shot uppercase; caps lock uses the filled arrow with an underline. Backspace deletes once on press, then repeats while held; releasing it, moving off its key, or hiding the keyboard stops deletion. The bottom row provides a symbol page, comma, language indicator, space, period, and the editor action/Enter key. Long-press the globe to open Android's input method picker. The launcher is a setup screen and real multiline editor, not an embedded keyboard preview.

The bottom-row widths share the third letter row's 10-unit grid: symbol/Enter each span 1.5 units; comma, language and period each span one; space spans four. Comma aligns with Z, language with X, space with C through N, and period with M. Shift, Enter and language icons are vector conversions of the owner-supplied SVGs preserved under `artwork/keyboard`. Editor actions such as Search/Send still display their action labels.

The keys and user-adjustable bottom spacer are separate views. Bottom spacer defaults to 0 dp and can be adjusted from 0 to 64 dp in the launcher; portrait and landscape values are stored separately. System navigation and mandatory-gesture insets define the safe bottom edge; when those are unavailable, the app falls back to system-gesture insets and the Android navigation-bar frame height. Extra spacing is added below that safe edge, after subtracting any space already reserved by the IME window.

CI runs geometry tests and an Android 35 emulator check against the real enabled IME in gesture and three-button navigation modes. It measures the actual keyboard View against the system WindowInsets at 0 dp and 24 dp, then taps all 26 letters in portrait and landscape and checks Shift, caps lock, deletion, symbols, punctuation, space, newline, the system picker, and editor text preservation on rotation. Backspace checks cover a single tap, held repeats, release, sliding away, touch cancellation, and closing the keyboard. Screenshots and instrumentation results are saved as `keyboard-device-evidence`.
