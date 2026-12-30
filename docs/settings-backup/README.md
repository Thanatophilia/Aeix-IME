# Settings and layout backup (0.9.5 development)

The owner authorized this stage after accepting the TalkBack candidate. This feature is not a formal release. APKs are built only in GitHub Actions; the old local checkout and accepted shared APKs remain unchanged.

## User flow

1. Open the launcher settings, then “键盘” → “设置与布局备份”.
2. “导出设置与布局” creates Aeix-settings-layout-v1.json at a location explicitly chosen through Android's document picker. No broad storage permission or automatic upload is added. A document provider may itself synchronize the chosen folder; choose a trusted location.
3. “从文件恢复设置与布局” reads a selected file. Parsing and complete validation do not change preferences. The preview shows setting, portrait/landscape placement and custom-content counts, and warns that restoring replaces this scope, including resetting profiles when they are empty.
4. Only “恢复” writes. “取消”, Back or an invalid file leaves settings unchanged. Rotation preserves a pending preview without applying it. After process death during preview, select the file again; no pending restore is silently resumed.
5. Return to settings to refresh controls and reopen the keyboard. Theme changes use the existing application/IME refresh path without making the backup activity restart mid-write.

These files are **not encrypted**. Custom key text, hints and alternates can contain private text. Do not attach personal backups to bug reports. Export the current configuration before replacing it; a successful restore does not keep a permanent automatic undo copy.

## Included scope

The complete 16-setting allowlist includes theme, full-pinyin/Xiaohe scheme, Xiaohe hints, three key-feedback switches, paired punctuation, long-press sensitivity, Chinese/English preference, automatic English for addresses, inline pinyin display, next-character suggestion visibility, portrait/landscape heights and bottom spacing. Both independent key-position profiles and custom text/hints/alternates are included.

The following are neither exported nor overwritten: clipboard settings/history and sensitive-clip policy; shortcuts; user dictionaries and learned rankings; personal-learning/privacy switches and learning stores; recent emoji/symbol usage or last page; model files, downloads and active-model selection; diagnostics. Unknown preference keys survive. A customization for a recent-symbol key is retained as key content, not a usage history; that key appears when the same symbol is used on the destination.

## Format and rejection rules

The root has exactly six fields: format="aeix-settings-layout", version=1, settings, portraitLayout, landscapeLayout, keyContents. Settings names are semantic identifiers rather than arbitrary preference files/paths. There is no cross-version migration yet: unknown versions and unknown/missing fields are rejected rather than silently dropped.

- Maximum size: 1 MiB of strict UTF-8. Reject invalid UTF-8, duplicate JSON keys, trailing documents, excessive nesting, coercible-but-wrong types and non-finite numbers.
- Require all settings with their exact Boolean/integer/schema types and the existing supported ranges.
- Geometry uses supported stable key IDs and four finite normalized coordinates. Enforce existing minimum sizes and bounds and reject visible overlaps against default or supplied keys across letter and symbol categories.
- Limit custom text/hints to 32 UTF-16 code units, alternate lists to ten entries and each nonblank alternate to 16 units. An empty alternate list intentionally disables alternatives. Reject invalid or unknown key content rather than silently omitting it.
- No external paths or arbitrary SharedPreferences names/keys are accepted.

## Failure recovery

After validation/confirmation, record the exact previous managed values, including absent keys, in an app-private AtomicFile recovery journal and sync it before preference writes. Update only managed keys using checked commits. If any write fails, restore the original values; delete the journal only after success or successful rollback. A process interruption leaves the journal for application-start recovery before IME/settings initialization. This is recovery across multiple preference files, not an assertion that Android provides a single atomic multi-file commit.

If recovery cannot finish (for example storage is still unavailable), retain the journal, show an error and disable additional export/restore until the next successful launch recovery. Ordinary startup does not create a backup or read historical/private collections. Recovery files are local and excluded from exported JSON; Android automatic backup remains disabled. Permanent storage loss is outside the rollback guarantee.

## Verification and acceptance

Pure JVM tests cover scope, types/ranges, geometry/content validation, successful transactions, pre-write journal failure, partial-write rollback, failed rollback, simulated process interruption and recovery ordering. These do not replace Android file-provider/device checks.

SettingsBackupDeviceTest covers Android strict JSON/UTF-8 parsing, codec round trips, isolated real preferences, unchanged excluded flags/data, empty-profile reset, persisted journal recovery, launcher entry and preview/cancel/rotation/confirmation. The preview test injects a synthetic selected-file result; it does not establish every external document provider's behavior. Fixtures use synthetic text and restore touched state afterward.

The signed compatibility workflow adds a dedicated API 35 dual-navigation settings-backup job with automatic retries disabled. The normal complete device suite includes these tests; existing signed API 23/36 offline install/upgrade/restart and accessibility checks remain enabled. Read the matching run and raw reports before recording any new cloud success. No new candidate has been accepted merely because source compilation or unit tests pass.

Physical acceptance checklist:

- [ ] Export current synthetic settings using the real system document picker; inspect scope and warning.
- [ ] Change theme/schema/feedback, heights, spacing, both layouts and custom key/alternate content; restore and compare in portrait/landscape.
- [ ] Cancel the picker and the preview; rotate during preview; existing settings must remain unchanged until confirmed.
- [ ] Reject malformed, truncated, wrong-version and oversized files without changing current settings.
- [ ] Preserve clipboard/privacy options, histories, shortcuts, learned data and model selection. Test a second device with no optional model installed.
- [ ] Reopen/restart Aeix after a successful restore, verify controls/keyboard and ordinary typing, including with TalkBack.
- [ ] Repeat the real picker with local storage and any provider actually used; record device, Android version and provider without personal file contents.
