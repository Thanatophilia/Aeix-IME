# Compatibility and upgrade validation

0.9.4 is the accepted published baseline. 0.9.5 is a development build that adds compatibility evidence; results must be read from the matching GitHub Actions run before marking a row complete.

## Cloud checks

Signed compatibility and upgrade builds the application and instrumentation with -Paeix.testBuildType=release, using the persistent distribution certificate for both APKs. The default build type for the existing Android workflow remains Debug. The compatibility workflow never creates a release or tag.

| Environment | Navigation | Checks |
| --- | --- | --- |
| API 23, x86_64 | Platform legacy three-button | Fresh offline install, native conversion and built-in prediction loading, actual IME typing/deletion in both orientations, upgrade and process-restart persistence |
| API 36, x86_64 | Gesture and three-button | The same scenarios, repeated with separate application data for each navigation mode |
| API 35, x86_64 | Gesture and three-button | Existing complete device regression, including themes, tools, touch ordering, editor privacy and input timing |

For each compatibility navigation mode, ci/compatibility-check.sh performs four isolated instrumentation phases:

1. Install the signed 0.9.5 Release candidate, clear emulator app data, disable network access, and check first-use offline deployment plus English, full-pinyin and Xiaohe input in the real IME and the app's editor.
2. Uninstall the fresh-install fixture, install the official 0.9.4 Release APK, then seed synthetic preferences, independent portrait/landscape geometry, key contents, a shortcut, a pinned clipboard entry, learned vocabulary/ranking and personal predictions. Verify the seed before stopping the process.
3. Install 0.9.5 with adb install -r, preserving the existing data. Verify the same fixtures through production readers, query learned vocabulary and shortcuts in both schemas, and repeat real IME typing and deletion.
4. Stop the app process and run persistence verification again without clearing data.

The baseline APK is pinned to SHA-256 d603d201bc7fa520272e0b77dc669b2753ff1bf6f2cdccd7cbb31f07aa23e22f. The newly compiled instrumentation runs against both release versions; the exercised production entry points must remain compatible with 0.9.4. Do not silently replace the baseline with a Debug build or call pm clear between seeding, upgrading and restart verification.

The script refuses a non-emulator target. It uses no automatic test retries. Phase logs, SDK/ABI, navigation selection, package details and aggregate JSON outcomes are saved in compatibility-evidence-api-*; the fixtures contain synthetic data only. Release unit tests and signed APK/AAB/instrumentation are stored as separate artifacts. Compatibility instrumentation is conditionally skipped by the normal device suite because it requires this isolated lifecycle.

Before installing anything, the script waits for the full Android framework rather than accepting sys.boot_completed alone. It records vold.decrypt and encryption progress and requires the input-method service to remain available for three checks. The first API 23 run (52519081232) entered tests during first-boot disk encryption, which subsequently restarted the system framework and aborted instrumentation. Its failure is retained; the startup gate does not disable encryption or retry failed tests. The same run completed all eight API 36 phases, and the matching API 35 regression run (52519081118) succeeded.

## Remaining physical-device acceptance

Use the GitHub-built signed candidate on an ARM64 phone. Record version/commit, model, system version, navigation mode, test case and outcome; do not record actual private editor contents.

- [ ] Upgrade from 0.9.4 and confirm existing personal layouts, key contents, theme, settings, shortcuts, vocabulary and personal predictions remain usable.
- [ ] Check chat, browser search/address fields, a long document, a password field and a terminal. Switch apps with unfinished composition and repeat quick two-thumb typing and deletion.
- [ ] Check portrait/landscape focus, gesture/three-button navigation where available, cold start, keyboard reopening and offline input.
- [ ] Check long-press reveal and cancellation, candidate expansion, sensitive one-time paste, and actual vibration/sound.
- [ ] Confirm no reproducible crash, lost keys, reordered input, unexpected commits or deletion of unrelated editor text.

The current API 35 full regression may retry a failed suite. Preserve and inspect instrumentation-attempt-1.txt as well as the final report. A successful retry does not make the first failure disappear. The earlier long-press frame-sampling assertion remains recorded until its timing cause is reproduced and addressed.

TalkBack support is being developed separately in [Accessibility checks](../accessibility/README.md). Portable settings/layout backup is not implemented. The compatibility lifecycle tests fresh installation and persistent upgrades, not backup import/export or arbitrary third-party editor compatibility.
