# Accepted TalkBack candidate evidence

Recorded 2026-12-30. The owner reported “测试完成，通过” for candidate 2d60f24a265f8735c448c99e9fd10e208999fb06. No device model, Android/TalkBack version, navigation mode or individual checklist results were supplied. Record overall owner acceptance without filling in these unknowns. No release or tag was created; 0.9.4 remains the official baseline.

## Candidate

- Shared delivery: Aeix-IME-0.9.5-talkback-rc.apk, 47,538,381 bytes.
- APK SHA-256: 90104403f08062c04a23a949624c7f7c9f082f5b432c79959065ae1b05323058.
- Distribution certificate SHA-256: e14ee2070ac2b357821c6fba7a1228b6e65470b976e8c65e65c51ef47562486d, verified against the accepted baseline.
- Preserve the preceding compatibility APK separately; do not overwrite accepted candidates with later builds.

## Matching GitHub Actions evidence

The runs below completed on 2026-12-29 UTC; those timestamps do not change the acceptance-record date.

Signed compatibility and upgrade, run 52554808314, success:

- 102 unit tests passed, zero failed/skipped.
- API 35 accessibility: four tests per navigation mode, eight passes total, zero retries/skips. All eight JSON outcomes report passed=true and realTalkBackSpeechVerified=false.
- API 23: fresh, seed, in-place upgrade verification and process restart passed.
- API 36: the same four phases passed in both gesture and three-button navigation.

Android APK, run 52554808402, success. Downloaded raw keyboard-device-evidence artifact 18162132771 is 34,751,079 bytes, SHA-256 9908057f67db5bf2f5aa1731adc03b6d474e912401f98968bf110de5b7a9f402, matching GitHub's digest. Raw reports show:

- 102 Debug unit tests passed, zero failed/skipped.
- Each navigation mode: 64 device cases, 60 passed, four conditional skips, zero failed. Both contain attempt-1 only, not a retry success.
- Skipped cases: isolated signed-upgrade lifecycle, fixed-index benchmark, separate pinyin-quality evaluation, and optional Wikimedia-index benchmark. Do not count them as executed passes; the signed upgrade has its separate result above.

The full ZIP is archived in the owner's shared directory as Aeix-IME-0.9.5-talkback-full-regression-52554808402.zip. Preserve the original dedicated-test failures at earlier commits rather than replacing them with this success; see the local/shared handover record for their run IDs and causes. The historical long-press animation-frame sampling failure is not declared fixed.

UiAutomation protocol success is not installed TalkBack speech verification. Overall owner acceptance does not establish every checklist item, device or privacy audit. The next authorized stage is settings/layout backup and restore, with a separate candidate and later publication decision.
