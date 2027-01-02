# Editor language reopening: 0.9.5.1 candidate

The owner reports that one Douyin live-room editor reopens in English after manually selecting Chinese. Other applications and live rooms have not shown the issue. The actual EditorInfo values from that editor are not available, so the app-specific trigger and physical-device fix remain unconfirmed.

The existing service discards its manual-language override when an input session ends or a different editor starts. The initial-language policy then reapplies ASCII, address/email or non-text defaults. This is a reproducible implementation path consistent with the report, not evidence of Douyin's actual editor flags.

## Candidate behavior

- Save explicit language choices made with the language key or the input-mode tools. Apply them before editor defaults when reopening a matching context.
- Scope saved choices to application package, field ID/name, editor kind, input class/variation and IME action. Ordinary text/password fields without an ASCII-default flag, search/address combination fields and terminals continue using the existing global preference.
- Keep at most 64 choices in separate app-private preferences. Keys are SHA-256 hashes of structural editor metadata. Store only the selected language, never editor contents, hints, selection, clipboard text or input history. Exclude these choices from portable settings backups.
- Keep prediction, password, clipboard and engine-learning restrictions separate from language selection.

Applications that expose the same package, field ID/name, input class/variation and action for multiple fields cannot be distinguished with these structural identifiers alone. Do not claim per-room isolation or inspect private editor contents to infer an identity. Dynamic field IDs may also prevent a match across recreations.

## Validation

Add unit coverage for ASCII-default overrides, explicit English, structural key stability and separation, and unchanged privacy/global-language policy. A real-IME synthetic test closes the keyboard, replaces its served EditText, reopens it twice, commits Chinese, checks another field and a password field, and verifies an explicit English choice. The normal dual-navigation cloud suite includes this test without retries.

Local JVM compilation of production, unit-test and instrumentation sources passed; all 122 JUnit tests passed, including seven added language-policy regressions. Shell syntax and candidate-version checks passed. This compiles JVM classes only and does not build an APK. Signed cloud builds, complete device regressions and actual Douyin acceptance remain pending and must be recorded from their outcomes. Adding a test does not establish a device-test pass.

## Physical acceptance

Install the matching signed GitHub-built candidate over the accepted version. In the affected live room, select Chinese, close/reopen the editor repeatedly, send a synthetic message and reopen, and leave/reenter the room. Check another live room, ordinary chat, browser address and password fields. Record only device/OS, application version, candidate commit and outcomes; no private messages or password values.
