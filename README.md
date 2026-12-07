# Aeix-IME

An offline Android input method with a Canvas QWERTY keyboard, official librime 1.18.0, and bundled simplified-Chinese full-pinyin data. Double-pinyin and user-editable layouts are planned follow-up work.

## Build

Install JDK 17, Android SDK 35, NDK 28.2.13676358 and CMake 3.31.6, run `bash ci/prepare-rime.sh`, then open the project in Android Studio or run `gradle assembleDebug`. Preparation downloads pinned engine sources and dictionary data during the build. GitHub Actions builds an APK for arm64-v8a and x86_64 on pushes to `main` and `master`, and publishes it as `aeix-ime-debug-apk`. Runtime input and first-use deployment work offline; the app does not request Internet permission.

## Install and enable

Install `app/build/outputs/apk/debug/app-debug.apk`, then enable **Aeix IME** under Android Settings → System → Languages & input → On-screen keyboard. Select it from the keyboard switcher when editing text.

Tap the globe to switch English/Chinese and hold it to open Android's input-method picker. Chinese mode uses librime full pinyin, shows the encoding and a horizontally scrollable candidate row, and supports candidate-page buttons. Tap a candidate or press Space to select it. Enter commits raw pinyin while composing, and otherwise runs the editor action/newline. Comma/period confirm the current conversion before inserting Chinese punctuation. Switching to English preserves unfinished raw pinyin. Password, email, URL, and numeric editors use direct input.

The engine and its full dictionary ship in the APK. The first launch deploys the dictionary on a worker thread; Chinese key input waits for readiness, while English input remains available. Subsequent engine calls are serialized on that worker. Backspace edits the active pinyin before deleting committed text. Repeat events waiting for the worker are removed when the finger releases. Ending input clears the session, and callbacks from an old editor cannot write into a newly focused editor.

## Keyboard and pinyin (0.2.0)

The input area defaults to 30% of the current window/display height. It can be adjusted from 20% to 50% in the launcher, with portrait and landscape settings saved separately. The height budget includes keys, preedit, and candidates together. The Chinese header uses at most 56 dp or 25% of that budget; it is hidden in English mode. System navigation insets and extra bottom spacing are outside the budget. Pixel bounds are used instead of editor height or a fixed dp value, so opening the IME cannot change the percentage's denominator. The IME keeps the application editor visible instead of using fullscreen extract mode. Layout cells are shared by drawing and touch hit testing; the second QWERTY row is centred with equal letter widths.

Shift supports one uppercase letter and double-tap caps lock. The Shift arrow is hollow in lowercase and filled for one-shot uppercase; caps lock uses the filled arrow with an underline. Backspace deletes once on press, then repeats while held; releasing it, moving off its key, or hiding the keyboard stops deletion. The bottom row provides a symbol page, comma, language indicator, space, period, and the editor action/Enter key. Long-press the globe to open Android's input method picker. The launcher is a setup screen and real multiline editor, not an embedded keyboard preview.

The bottom-row widths share the third letter row's 10-unit grid: symbol/Enter each span 1.5 units; comma, language and period each span one; space spans four. Comma aligns with Z, language with X, space with C through N, and period with M. Shift, Enter and language icons are vector conversions of the owner-supplied SVGs preserved under `artwork/keyboard`. Editor actions such as Search/Send still display their action labels.

The keys and user-adjustable bottom spacer are separate views. Bottom spacer defaults to 0 dp and can be adjusted from 0 to 64 dp in the launcher; portrait and landscape values are stored separately. System navigation and mandatory-gesture insets define the safe bottom edge; when those are unavailable, the app falls back to system-gesture insets and the Android navigation-bar frame height. Extra spacing is added below that safe edge, after subtracting any space already reserved by the IME window.

CI runs geometry tests and an Android 35 emulator check against the real enabled IME in gesture and three-button navigation modes, with airplane mode enabled and Wi-Fi disabled before first deployment. It measures the actual keyboard against system insets, taps all 26 letters in portrait and landscape, and checks Shift, caps lock, symbols, punctuation, editor actions, the picker, and rotation. Backspace checks cover taps, repeats, release, sliding away, cancellation, and hiding the keyboard. Native tests verify bundled librime conversion; real IME tests type `nihao`, select 你好, use Space for 中国, page through candidates, commit raw pinyin with Enter, edit pinyin with Backspace, and keep candidates within the existing height budget. Evidence is saved as `keyboard-device-evidence`.

See [THIRD_PARTY.md](THIRD_PARTY.md) for pinned dependencies and data provenance. The Aeix project license is still pending the owner's choice; upstream notices remain included in the APK.
