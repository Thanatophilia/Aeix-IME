# Settings and layout backup acceptance for 0.9.5

On 2026-12-31 the owner confirmed “已真机测试通过” for Aeix-IME-0.9.5-backup-rc.apk. This records overall physical-device acceptance. Device model, Android version, document provider, navigation mode and individual checklist results were not supplied.

## Accepted candidate

- Source commit be1e364de2a28748238a793a9a498d429836ea6c, versionCode 95.
- Signed APK size 47,554,794 bytes, SHA-256 4f11a43e85bc542531763f3165fa3365c99f7b9d2d6d8b83f65a4a9f001c88cd.
- Certificate SHA-256 e14ee2070ac2b357821c6fba7a1228b6e65470b976e8c65e65c51ef47562486d matches the official 0.9.4 APK.
- Use the published checksums for release downloads. Rebuilding with a new commit ID changes the source metadata and signed archive digest.

## GitHub Actions on 2026-12-30 UTC

[Signed compatibility and upgrade](https://github.com/Thanatophilia/Aeix-IME/actions/runs/52756105393) passed 115 Release unit tests. On API 35, each navigation mode passed seven backup checks and four accessibility checks without retries. The accessibility reports explicitly leave real TalkBack speech unverified. All four phases passed on API 23 with legacy navigation and API 36 with gesture and three-button navigation. They covered a fresh install, seeding 0.9.4, upgrading in place and checking persistence after restart.

[Android APK](https://github.com/Thanatophilia/Aeix-IME/actions/runs/52756105438) passed 115 Debug unit tests. Each navigation mode passed five focused checks. The full API 35 run in each mode had 67 passes, four conditional skips and zero failures, with only the first attempt recorded. The skipped cases were the separate signed upgrade, fixed-index benchmark, pinyin-quality evaluation and optional Wikimedia benchmark. The full evidence ZIP has SHA-256 a41987b2429c291699a314304ea89e70ac8220135bd9a20ca5effe0f6d141740.

## Earlier failures and test scope

Run 52695079848 crashed during expanded candidate layout. The fix resets widths before measurement. Run 52708497001 completed the candidate checks but failed to open the backup page in three-button navigation. The final test scrolls the actual settings view to the entry, checks full visibility and taps once. The accepted run recorded one launch in each mode. This leaves manual scrolling and real file-provider behavior to physical testing. The preview and confirmation test supplies a synthetic file result.

The historical long-press animation sampling failure remains a separate stability follow-up.

## Release preflight

[Preflight 52820865746](https://github.com/Thanatophilia/Aeix-IME/actions/runs/52820865746) failed the gesture-navigation tools test after returning from the system input picker. The password-field check found no tools panel. Three-button navigation passed. The failure screenshot shows the keyboard, not an open menu. The screenshot does not establish why the panel was absent.

The test now waits for the drawer to finish closing before switching to password input. After one tap it requires the drawer to finish opening, the More button to be active and the settings action to be present before checking that text editing and clipboard history are both absent. A missing panel still fails the test. No application code or retry policy changed.
