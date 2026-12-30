# Aeix IME Roadmap

This document records the product direction discussed with the project owner. It is a planning guide; items without an explicit decision are marked open rather than treated as requirements.

## Product goal

Build an Android input method with an independent, customizable keyboard frontend and fully offline Chinese input. The frontend owns Android IME behavior, drawing, touch handling, candidates, and settings. librime provides the local input engine and dictionary.

## Design principles

- Keep the keyboard responsive and fully usable without network access.
- Keep keyboard input and local model import offline; allow network access only for explicit user-initiated model-pack list and download actions.
- Finish and validate normal daily typing, including the everyday toolbar, before expanding customization or adding optional enhancements.
- Use a custom View and Canvas for the keyboard. Keep drawing and hit testing driven by the same layout model so key geometry stays consistent.
- Keep the measured keyboard height separate from the floating pinyin preedit and system navigation insets.
- Keep the idle toolbar and active candidate row in the same permanent top-bar slot. The preedit remains a separate floating popup above that area.
- Validate behavior on real Android IME windows, in portrait and landscape, with gesture and three-button navigation.

## Input baseline from 0.9.4

Version 0.9.4 (versionCode 94) keeps the input behavior of the device-tested 0.9.3.2 build. See [GitHub Releases](https://github.com/Thanatophilia/Aeix-IME/releases/latest) for the published version.

- Preserve key order and the boundaries between typing, deletion and commits. Measure queue waits and candidate drawing during rapid input in a long editor. See [Input performance checks](README.md#input-performance-checks).
- Keep system, light and dark themes on the custom views while retaining Android's native IME window. Preserve editor focus in landscape with both gesture and three-button navigation.
- Keep up to 49 post-commit predictions. Ignore retired count settings when upgrading.
- Android IME frontend with a Canvas QWERTY keyboard: letters, Shift, Backspace, symbols, comma, language switch, Space, period, and Enter.
- Shift supports one-shot uppercase and double-tap caps lock. Backspace repeats while held and stops on release, slide-off, cancellation, or keyboard dismissal.
- Tap the language key to switch English/Chinese; long-press it to open Android's input-method picker.
- Offline full pinyin and Xiaohe double pinyin through bundled librime and a simplified-Chinese dictionary, with a shared candidate/toolbar slot, a horizontally scrollable candidate strip, an expanded full candidate browser, and a floating pinyin preedit.
- The preedit popup grows with typed letters, shrinks when deleted, and is capped at the available keyboard width. It does not contribute to keyboard height or resize the app.
- Keyboard height defaults to 34% in portrait and 59% in landscape, following the owner's real-device testing. The separate launcher sliders allow 20%–50% in portrait and 20%–70% in landscape. Portrait and landscape heights are stored separately. System navigation insets and adjustable bottom spacing are handled outside the keyboard-height budget.
- Android 35 emulator checks cover offline operation, portrait/landscape, gesture/three-button navigation, keyboard geometry, and preedit resizing.
- After a Chinese commit, an optional offline next-character row occupies the permanent candidate slot. Selecting predictions continues the session-local context; new composition, punctuation, deletion, cursor movement, or switching editors clears or updates it. Full pinyin and Xiaohe share the model, and a launcher switch disables it.
- The built-in prediction model is the LCCC + OpenSubtitles AIXPRED2 phrase model, trained on dialogue corpora and shipped with attribution and its source notice. Optional model packs can replace it; held-out token-level top-5 is about 34% on the LCCC test split and 31% on the OpenSubtitles test split.
- The first layout editor stores independent portrait and landscape profiles. Letter and symbol pages have independent upper-key geometry, while shared bottom-row keys remain linked. Dragging moves keys on a grid and can exchange positions; a lower-right handle changes width and height. Overlapping layouts are rejected, and the same saved geometry drives drawing and touch hit testing.
- The idle toolbar has Aeix's own set of Emoji, clipboard, input mode, text editing, secondary menu, and hide-keyboard actions. The secondary menu contains settings and layout editing.
- Emoji data is bundled and offline. Recent emoji are local preferences. Clipboard text persists in an app-private history with configurable limits, quick paste, and JSON backup/restore. Password editors and Android-marked sensitive clips are not saved.
- Tool panels occupy the existing key area and retain editor focus and geometry. Inserting text and changing input mode are serialized with active Rime composition.

## v0.9.5: compatibility, accessibility and portable settings

- Keep 0.9.4 as the pinned upgrade baseline. Build compatibility APKs only in GitHub Actions, using matching signed Release instrumentation.
- Exercise API 23 and API 36 separately from the existing API 35 dual-navigation regression. Check offline first deployment and actual IME English, full-pinyin and Xiaohe input in portrait and landscape.
- Seed synthetic settings, layouts, shortcuts, clipboard history and both learning stores in the pinned official 0.9.4 APK. Upgrade in place without clearing data and check persistence again after a process restart.
- Preserve original failures and report conditional skips accurately. The known API 35 long-press animation-frame sampling failure remains a test-stability follow-up; do not weaken its assertions without investigating a reproduction.
- The owner accepted the compatibility candidate's experience; retain the matching cloud evidence and continue [ARM64 and external-app acceptance](docs/compatibility/README.md) without assuming every checklist row was exercised.
- Add per-key accessibility nodes, explore-without-typing and focus activation, alternate actions, accessible page scrolling, and native candidate-action protection. The owner accepted the TalkBack candidate with “测试完成，通过”; retain the [matching evidence and acceptance boundaries](docs/accessibility/RESULT-0.9.5.md), without inventing device details or per-case results.
- [Portable settings and layout backup](docs/settings-backup/README.md) uses a versioned JSON file, the system picker, preview, confirmation and rollback. It excludes histories, learned data, clipboard and privacy switches, and model selection. The owner accepted the [backup candidate](docs/settings-backup/RESULT-0.9.5.md) on a physical device.

## Toward 1.0

- Check keyboard behavior across chat, browser, document, password and terminal editors with synthetic text. Track focus, composition, deletion, privacy and sustained typing issues by device and OS version.
- Extend upgrade coverage to the earlier 0.8.34 baseline. Keep physical-device results separate from emulator results and record any remaining gaps before considering a 1.0 candidate.

## v0.9.1: local shortcuts and learned vocabulary

- Support shared exact-code shortcuts, per-word pinyin edits, separate backups and independent clearing of learned vocabulary and personal predictions.
- On ARM64, check upgrades, ranking changes in both schemas, restricted editors and backup recovery.

## v0.9.0: measured offline pinyin corrections

- Establish 200 original full-pinyin/Xiaohe cases with fixed 160/40 development and held-out splits, no learning and a pinned schema/dictionary baseline.
- Restore the upstream full-pinyin spelling derivations. First-candidate hits rise from 168/200 to 177/200 on this corpus, including 0/10 to 9/10 on the deliberately mistyped examples. All 190 clean candidate lists remain unchanged; Xiaohe rules and dictionary frequencies are unchanged.
- Refresh schemas on upgrades without wiping user dictionaries; preserve the accepted editing and feedback behavior.
- Keep the [raw traces, result and limitations](docs/pinyin-evaluation/RESULT-0.9.0.md). Long-sentence and homophone errors remain; decoder suffix traces do not replace actual mixed-input tests.
- Continue signed ARM64 upgrade and everyday-app acceptance alongside vocabulary checks.

## v0.8.37: previewed deletion and paired punctuation

- A leftward Backspace drag selects whole characters in a supported editor, without editing text until release. Returning or canceling restores the original selection. Text, cursor and editor changes invalidate stale previews.
- Preserve taps and repeats while making taps commit on release. Do not enter selection after repetition has begun. Keep unfinished pinyin, restricted editors and partial snapshots unchanged on a swipe.
- Optional paired punctuation defaults off. Check insertion, selected-text wrapping, closing-character skipping and empty-pair deletion, without transforming pasted text.
- Exercise a real Android editor and the existing dual-navigation regression. Physical-device acceptance is pending the owner's v0.8.37 test.

## v0.8.36.1: system sound and touch feedback

- Keep the three switches independent and apply changes on the next key press. Test the four Android key sound effects, including the numeric keypad’s Space key, and suppress repeated feedback during a drag or automatic deletion.
- On a phone, check actual haptics and audio in normal, vibrate and silent modes. Confirm that Android’s own feedback settings still take precedence and that an explicit vibration preference survives the upgrade.

### v0.8.36.2 follow-up

- Following the system means checking the touch-feedback and sound-effect switches independently. Use the keyboard haptic flags and app-controlled sound-effect overload, with the default system volume, as in Fcitx5.
- Verify actual Android call parameters as well as the feedback policy. On the owner's phone, enable both app switches and test with system-following on and off; physical vibration and sound remain pending that retest.

### v0.8.36.3 follow-up

- Keep the restored audio path. Use Android's native vibrator click and touch-feedback usage on modern devices, with the normal VIBRATE permission. Keep the View route for older or vibrator-less devices.
- Compact and expanded candidates, predictions and pinyin choices share the keyboard's live feedback settings. Validate one feedback per selected item and no selection feedback on a canceled touch or scroll.
- Retest vibration on the realme GT Neo6 running Android 16, with system-following both on and off. Physical feedback cannot be established by emulator callback assertions.

## v0.8.36: space-bar cursor movement and optional haptics

- Move the caret with the editor’s native left/right actions after a deliberate horizontal drag. Keep the tap path unchanged. Never commit a space or a pinyin candidate on release after a drag.
- Exercise tap jitter, direction changes, vertical cancellation, editor switches, unfinished pinyin and post-commit predictions. Check haptic requests with the setting both on and off.
- On a physical device, check cursor speed, selection behavior, emoji and terminal movement, and actual feedback with system haptics both enabled and disabled.

## v0.8.35: editor privacy and overlapping keys

- Full pinyin and Xiaohe use the bundled dictionary alone in password, no-suggestions and no-personalized-learning editors. Check a learned control and three restricted cases in each schema, including a new Rime session.
- Replay both release orders 100 times per keyboard language. A canceled or slid-off letter must not block the next valid one. A new editor must not inherit a held key.
- Verify compact, expanded and queued-input Backspace behavior. Defer clearing prediction context until the pending input has resolved.
- ARM64 release APK acceptance is pending. On a clean install and an upgrade from v0.8.34, repeat the editor transitions, check learning after process restart, compare single-tap latency, and test two-thumb typing, long-press alternates and held Backspace. Record only build, device, OS, case ID and outcome counts, not editor contents.

## v0.8.34: Backspace dismisses post-commit predictions

The development build is v0.8.34 / versionCode 76. When the compact post-commit prediction row is visible, the first Backspace clears that row and restores the toolbar without deleting committed text. Holding Backspace to dismiss predictions cannot repeat into editor text. The expanded candidate page keeps its own Backspace behavior.

## v0.8.31: compact candidate strip and arrow sizing

The development build is v0.8.31 / versionCode 73. Removed the left/right page buttons from the compact candidate strip, keeping horizontal finger scrolling and the expanded full candidate page. Unified the downward arrow button size between the idle toolbar and the candidate strip.

## v0.8.30: prediction page opening fix

The development build is v0.8.30 / versionCode 72. Fixed the top-bar callback so the post-commit prediction row can open the expanded candidate page after results arrive.

## v0.8.29: prediction candidates in the expanded page

The development build is v0.8.29 / versionCode 71. The top-bar prediction row now shows the expand control. Opening it replaces the keys with the scrollable candidate page listing all post-commit predictions, hides the pinyin and single-character rail, and supports selecting, long-press copy, scrolling, Backspace, Enter, and collapse. Selecting a prediction closes the page and continues the prediction chain.

## v0.8.28: LCCC built-in model and 49 prediction candidates

The development build is v0.8.28 / versionCode 70. The built-in Wikimedia character model has been replaced by the LCCC-base + OpenSubtitles AIXPRED2 phrase model (775,239 contexts, 65,535 tokens), stored in compact AIXPRED2 version 2 records. After a commit, the top bar can now show up to 49 predictions, matching fcitx5 Pinyin's default PredictionSize; personal candidates are also capped at 49. Existing AIXPRED1 and fixed AIXPRED2 model packs continue to load through the version 1 reader.

## v0.8.27: fcitx5 corner symbol hints

The development build is v0.8.27 / versionCode 69. Letter keys now use the fcitx5 QWERTY corner symbol hints: Q–P show 1–0, A–L show @ * + - = / # ( ), and Z–M show ' : " ? ! ~ \. Long-press menus and the layout editor use these defaults; saved custom key contents still take precedence.

## v0.8.26: prediction model packs

The development build is v0.8.26 / versionCode 68. The launcher's “联想模型管理” screen lists the built-in Wikimedia model, installed packs, and online packs from the `model-packs` GitHub release manifest. Packs are ZIP files named `.aixmodel` with `manifest.json`, per-file SHA-256 and sizes, and AIXPRED1 character or AIXPRED2 phrase indexes; downloads verify the archive and every file before atomically installing them under app-private storage. Local packs can be imported through the system document picker, and the built-in model remains the fallback when the active pack is deleted. The app now requests the INTERNET permission only for the user-initiated model list and pack downloads; keyboard input, local import, and all other features remain offline. The manually dispatched `Publish model packs` workflow generates the verified assets, packages the Wikimedia character pack and the dialogue phrase pack, merges their online manifest, and uploads them to the `model-packs` release without becoming the latest app release. Cloud run 50543984500 published `aeix-model-wikimedia-char-v1.aixmodel` (9,587,044 bytes, SHA-256 `8e05da13872378ba945da99a3212b04f274dd92003510b3c0f9f2ccae1d344a4`) and `manifest.json` to the `model-packs` release; the latest app release remains v0.8.25.

The optional `dialogue-phrase-v1` pack is built from pinned Tatoeba Chinese sentences (CC BY 2.0 FR), KdConv and CPED dialogues (Apache-2.0) with the Rime `pinyin_simp` dictionary (Apache-2.0) for build-time segmentation. It predicts complete words or phrases (1–4 Han characters) using up to four trailing Han characters of context with longest-context-first backoff. Corpus preparation, index building, evaluation and pack verification run in the `Publish model packs` workflow; see `docs/prediction-evaluation/DIALOGUE-PHRASE-REPORT.md` for metrics and limits. Cloud run 50579776763 published the merged manifest with both packs: `aeix-model-wikimedia-char-v1.aixmodel` (9,587,061 bytes, SHA-256 `b54d3e36610a7265d44dc732b8a74835f12a7f43d9c2f9635df52f31b228dfc1`) and `aeix-model-dialogue-phrase-v1.aixmodel` (835,666 bytes, SHA-256 `fac10c6bea561d34778ba6ebdee998f3d89ebe25c111580b7e86578963ca56fc`). The dialogue AIXPRED2 index is 1,965,893 bytes (SHA-256 `20972ad966f3e76fb05256cf3e13cd60487943ccf6ae4e8095f2961233f673a4`) with 109,204 contexts and 10,928 candidate tokens; held-out token-level top-5 is 35.86% on dev and 31.74% on test. The latest app release remains v0.8.25.

Optional on-device personalization (“本机个性化联想”, enabled by default) counts committed Chinese words/phrases and up to four trailing Han characters of context in app-private storage (`prediction-personal/personal.json`). Personal candidates are ranked ahead of the active model's candidates without duplicates, capped at 49; the data is never uploaded, is skipped in password and non-prediction editors, and can be toggled off or cleared in “联想模型管理”. Committed deletion, cursor moves, punctuation, editor changes, and language switching still clear the session prediction context as before.

## v0.8.25: balanced space-bar label and icon

The development build is v0.8.25 / versionCode 67. Following the v0.8.24 space-bar icon change, the language label and icon now form one vertically centered group. Visible text bounds determine the label position, a small gap keeps it close to the icon, and the group scales down inside shorter or narrower saved keys. The space icon is wider and uses a lighter rounded stroke. This is the current published release; v0.8.23 remains the previous accepted baseline.

## v0.8.21: fewer symbol categories and clipped numeric rail

The symbol picker has 22 categories. Fractions share the Mathematics category; Stars, Hearts, Weather, Decoration, and Chess/Cards share Patterns. All existing symbols remain available, and saved category selections and custom key content migrate by name. Recent and Common remain the first two categories. The numeric and phone symbol rails clip their scrolling content to the same inset rounded rectangle used for the white background, keeping partial glyphs and pressed highlights out of the surrounding gaps.

## v0.8.23: persistent clipboard history and quick paste

Clipboard reads are retried as the IME window opens, and copy events are deduplicated so polling does not re-add a deleted item. The idle top bar offers the newest copied text for direct insertion and retains More, clipboard history, dismiss, and hide controls. History is written atomically to app-private storage, has selectable 20/50/100/200 entry limits, and can be merged from or exported to a JSON document through Android's document picker. Automatic history saving and quick-paste display can be controlled independently; password editors and Android-marked sensitive clips are excluded. Android 35 instrumentation checks cover copying while the keyboard is hidden, quick insertion, JSON round-tripping, persistent file reads, and malformed backup rejection. Fcitx5 Android's clipboard settings provide a useful comparison: its source exposes listening, a history limit, and suggestion timeout controls, while its release notes document user-data import/export. Aeix implements the requested history limit and portable backup, and keeps quick paste configurable. Sources: [Fcitx5 Android settings strings](https://github.com/fcitx5-android/fcitx5-android/blob/master/app/src/main/res/values/strings.xml) and [Fcitx5 Android 0.0.7 release notes](https://github.com/fcitx5-android/fcitx5-android/releases).

## v0.8.22: symbol groups in the top bar

On the symbol page, the normal toolbar is replaced by a larger horizontal category rail in the same header slot. The category tabs keep a 64 dp touch width and scroll the selected group into view; the secondary menu entry stays available on the left. The keyboard area no longer spends its top 10% on category labels, so the symbol grid uses the space up to the fixed 75% footer boundary. Leaving the symbol page restores the usual tools and hide-keyboard controls.

## v0.8.20: recent and common symbols

The symbol rail starts with 最近 and 常用. Symbols selected from the symbol grid move to the front of a local recent list, which keeps up to one page of unique entries. 常用 now contains everyday Chinese punctuation, quotation marks, brackets, and ASCII punctuation. The previous catch-all marks are grouped under 杂项. Existing category and page preferences migrate by category name, including the former 常用 miscellaneous group. AOSP LatinIME's symbol layout provides everyday punctuation, currency, operators, and brackets; Fcitx5 Android's picker records committed symbols in a newest-first list saved through SharedPreferences. Aeix uses those as layout and interaction references, while 最近 reflects the owner's actual selections. Sources: [AOSP LatinIME rowkeys_symbols2.xml](https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/127336e9f29d69607eab55982324b210279ae8c5/java/res/xml/rowkeys_symbols2.xml) and [Fcitx5 RecentlyUsed.kt](https://github.com/fcitx5-android/fcitx5-android/blob/d9b7dc828954723bc448576522c7ba67ae2ebde4/app/src/main/java/org/fcitx/fcitx5/android/data/RecentlyUsed.kt), [PickerWindow.kt](https://github.com/fcitx5-android/fcitx5-android/blob/d9b7dc828954723bc448576522c7ba67ae2ebde4/app/src/main/java/org/fcitx/fcitx5/android/input/picker/PickerWindow.kt).

## v0.8.17: continuous symbol browsing and aligned numeric zero

The symbol page now uses a compact, horizontally scrollable category rail on one shared background. Eighteen categories cover punctuation, brackets, digits, sequences, mathematics, Greek, units, currency, arrows, shapes, pinyin, Zhuyin, kana, Korean, music, and miscellaneous marks. The separate symbol area scrolls continuously vertically and follows horizontal drags into the adjacent category; Backspace and the original footer remain fixed. The numeric page shows several independently tappable symbols in a continuously scrolling left rail, without arrows. Its seven-key footer gives 0 exactly the width and horizontal bounds of the 2/5/8 column, with the other six keys sharing the remaining width. Existing category and scroll preferences are migrated. This follows CyIME's scrolling and grouping approach while retaining the owner's Aeix layout requirements.

## Completed in v0.8.18: Fcitx5-sized symbol grid with horizontal pages

The symbol area now pages horizontally within each category. Its grid follows Fcitx5 Android's high-density picker with ten columns, three rows, 28 symbols per page, and a Backspace key occupying 15% of the final row. The eight final-row symbols stretch across the full remaining 85%, leaving no dead gap before Backspace. Symbols sit directly on one shared surface; only the pressed symbol gets a soft circular highlight. Category selection stays on a compact shared rail. Swiping after the final page opens the next category's first page; swiping back from the first page opens the preceding category's final page. Vertical drags over the symbols cancel selection without scrolling or committing a symbol. The letter-size footer and numeric page retain their existing geometry. A thin progress strip indicates the current page within the group.

Android 35 emulator checks for geometry and symbol interactions passed in both gesture and three-button navigation modes (run 49233829049).

## v0.8.18: fixed key sizes across symbol and numeric pages

Symbol and numeric pages preserve the letter page's 1.5-unit Return, Enter, and Backspace geometry, then fit content into the remaining space. The symbol grid spans the full content width with Backspace layered over its lower-right corner. Numeric-page 0 stays centered and matches the middle digit column. The symbol-page 12/34 shortcut draws each digit into a consistent two-column grid.

## v0.8.19: curated Unicode symbol catalog

The symbol page now has 25 compact categories for punctuation, brackets, special number forms, math and science, currencies, arrows, shapes, decoration, writing systems, and common marks. It omits ordinary Arabic, full-width, and Chinese numerals because those are available from the keyboard's letter and numeric pages; circled, parenthesized, and Roman numeral forms remain in 序号. Catalog entries are single Unicode code points so they fit the horizontal symbol grid. Existing category names and saved offsets migrate to the closest matching group. The curated selection is informed by Aesthetic Unicode Dataset and Rime Ice's symbols list; only the Aesthetic dataset data is attributed and licensed in the APK, and no Rime YAML or GPL code is copied.

## Completed in v0.8.16: nine-key numeric page and symbol categories

The owner clarified that numbers should use a nine-key layout and symbols should be a categorized browser. The numeric page has a left vertical symbol selector, a central 1–9 grid, and %, Space, and Backspace on the right. Seven bottom keys are Return, comma, Symbols, 0, equals, period, and the live editor action. The symbol page has category tabs, vertical browsing, horizontal group switching, and a fixed Backspace. Its former globe-key slot is a two-line 12/34 numeric shortcut. Both pages return directly to letters and `?123` remembers the last page, symbol group, and browsing position. Number/phone editors still open the numeric layout automatically. Each vertical swipe advances one symbol row or one numeric symbol, preventing a long gesture from skipping choices. Focused Android 35 checks for symbol browsing and numeric/phone keypads pass in both gestural and three-button navigation modes (runs 49106600995 and 49108992431).

## Completed in v0.8.15: initial numeric and extended symbol pages

Number and phone editors open context-appropriate keypads from Android's `EditorInfo`. Numeric fields show only applicable sign and decimal keys, while phone fields provide `*`, `0`, `#`, and a long-press `+`. Both layouts retain Backspace, Enter, and a direct switch to letters. The regular symbol view now has a second page for brackets, operators, currency, and common marks; both symbol pages return to letters and can be edited in the layout editor.

## Completed in v0.3.2: candidate browser redesign

The compact top-bar candidate row keeps its horizontal scroll and previous/next controls. The expanded page replaces the letter keys with a flexbox candidate list and a right-side embedded action rail: up/down scroll by one screen, Backspace edits the composition, and Enter commits raw pinyin. Candidate batches load from librime's full candidate-list iterator in groups of 48, and selecting an item uses its absolute engine index. Long-press opens a copy action. The top-bar candidate row remains above the expanded list and changes its expand affordance to collapse. The input height and floating preedit remain independent. Rime does not expose candidate-list action tabs, so the empty left tab column used by Fcitx5 is omitted and the candidate list uses the remaining width.

Fcitx5 populates its left tab column from candidate actions supplied by the active input engine. The current Aeix Rime bridge has no equivalent tab-action data, so this version does not invent static tabs. Engine-provided candidate actions can be added if Aeix later exposes them.

## Completed in v0.3.3: candidate drawer animation

The expanded candidate page slides down into the key area and slides upward when closed. The permanent top bar, keyboard-height budget, floating pinyin popup, and editor layout stay fixed during the transition. Device checks verify the direction and end position of both movements with Android animations enabled.

## Completed in v0.3.4: pinyin rail and single-character filter

The expanded page's left rail reads real syllable choices from the bundled Rime pinyin prism. Selecting one constrains librime's syllable graph and refreshes candidates without committing input; subsequent choices advance to the next syllable. The pinned “单字” control filters the full candidate browser to single-code-point entries and continues batch loading while preserving global Rime indices. The native bridge validates choices against the current input and schema, and discards stale choices as the composition changes.

## Completed in v0.3.5: initial pinyin choices and touch targets

The left rail includes Rime abbreviation spellings, so initial-only input can offer full syllable choices when the bundled prism provides them. Selecting an initial choice and then typing the remaining letters extends that same reading. Each pinyin row fills the rail and has a 48 dp touch target. Keyboard height defaults to 34% in portrait and 49% in landscape; existing 34% landscape defaults migrate once to 49% while other saved values remain intact.

## Completed in v0.3.6: backspace cancels syllable locks first

Each backspace press first removes the most recent manually chosen syllable boundary while keeping the typed pinyin intact. Further presses undo earlier boundaries; normal letter deletion begins only after all manual boundaries have been removed.

## Completed in v0.3.7: candidate-derived pinyin rail and separate height controls

The pinyin rail is built from the syllable codes represented in Rime's active candidate page, deduplicated in candidate order. Real correction readings remain eligible when Rime supplies a matching candidate. Selecting a reading filters candidates and highlights the corresponding rail row without moving its position; the order is held stable until the raw input changes. The launcher displays separate portrait and landscape height sliders at the same time, both adjustable from 20% to 50%, with defaults of 34% and 49% respectively.


## Completed in v0.4.0: offline Xiaohe double pinyin

- The launcher switches between full pinyin and Xiaohe double pinyin, with full pinyin as the default. The selected mode is saved and applied to the active Rime session.
- Xiaohe key sequences use the existing bundled pinyin_simp dictionary. The floating preedit and raw-pinyin commit show decoded full spelling, and the candidate-derived pinyin rail, paging, Backspace, punctuation, and language switching share the existing frontend paths.
- The adapted spelling and preedit mappings come from Rime's GPL-3.0 double-pinyin schema; its upstream license is included in the APK. Aeix-authored software is licensed under GPL-3.0-or-later; third-party materials retain their own licenses.
- Offline emulator checks cover `nihc` → `你好`, syllable choices, schema changes, and switching back to full pinyin.

## Completed in v0.4.1: candidate expand arrow motion

The candidate-page control uses the owner-supplied down arrow. Opening rotates it counterclockwise to the up state, and closing rotates it clockwise back to down, using the same 240 ms timing as the candidate drawer.

## Completed in v0.4.2: shared toolbar and candidate arrow

The candidate-page control now shares the rounded chevron drawable used by the toolbar's Hide Keyboard button. The previous supplied candidate-arrow asset is removed. The counterclockwise opening and clockwise closing animation keeps its 240 ms timing.

## Completed in v0.4.3: Xiaohe key-mapping hints

Letter keys show small digit and symbol hints, including 1–0 on Q–P. A persistent launcher switch, on by default, replaces those hints with Xiaohe double-pinyin key mappings while that schema is active. Turning the switch off restores the digit and symbol hints; full-pinyin mode always shows them. Device checks verify the live keyboard updates, saved preference, and full-pinyin behavior.

## Completed in v0.4.4: pressed-key previews

Text keys show a temporary enlarged character bubble above the pressed key while a finger is down. The preview follows the current letter case and clears immediately on release, slide-off, cancellation, or keyboard dismissal. The input-area Canvas draws it over the header when needed so the first row remains visible above the finger, without adding a window or changing keyboard geometry.

## Completed in v0.4.5: preview pointer alignment

At the screen edges, the preview bubble shifts inward while its pointer stays centered over the pressed key.

## Completed in v0.4.6: candidate action focus and editor visibility

Candidate actions live in an overlay inside the IME key area. Copy, Back, and outside-tap dismissal retain editor focus, composing pinyin, candidate scroll position, and app/IME geometry. Settings scroll to keep the launcher's real editor visible when the landscape keyboard is open. Device checks cover the clipboard text and continuing candidate selection after copying in both orientations and navigation modes.

## Completed in v0.5.0: offline next-character suggestions

- Committing a Chinese candidate or predicted character offers up to 49 likely continuations in the existing top-bar slot, without changing keyboard or app geometry. The pinyin rail and drawer stay hidden when there is no composition.
- The session-local context stores at most two adjacent Han characters. New editor sessions, cursor moves, committed deletion, punctuation, language switching, and prediction commits update or clear it. Typing pinyin resumes ordinary candidate selection, and stale background lookups cannot replace newer UI state.
- Full pinyin and Xiaohe share the same locally bundled model. A persistent launcher switch disables suggestions, and no personal typing history is stored.
- The source model and its notice are checked into `data/prediction/`; CI verifies the compressed inputs and generated binary indexes by SHA-256 before packaging them. No temporary Actions artifact is needed to rebuild the APK.
- Emulator coverage exercises continuous selection, typing after a prediction, editor cursor movement, punctuation, the toggle, both input schemas, and unchanged keyboard geometry. Realme GT Neo6 visual/usage feedback remains valuable.

## Completed in v0.6.0: customizable key size and layout

- The launcher includes a Canvas preview editor with explicit Save and Restore Default controls.
- Drag keys on a 5% by 12.5% grid; dropping onto one key exchanges positions while preserving each key's own size. Resize from the selected key's lower-right handle. Layouts that overlap on either keyboard page are rejected.
- Portrait and landscape profiles are saved separately. Letter and symbol page keys have separate placement; the shared bottom row follows the same placement in both.
- The real IME uses the same layout cells for drawing and touch hit testing. Device checks exercise move, resize, position exchange after resize, profile persistence, and a real key tap at the edited bounds.

Prediction quality and candidate-count tuning are postponed for now, per the project owner's direction. The shipped layout editor remains available, but further customization work is not the next priority.

## Completed in v0.6.1: editable key contents and duplicate glyph warnings

- Selecting a letter or symbol key exposes independent main-text and corner-hint fields. Main text drives both the visible key and its actual tap output; geometry and stable key IDs stay unchanged. Content is shared across portrait and landscape.
- Duplicate main characters and duplicate symbol hints are checked separately within each page. Only the matching glyphs become red; key backgrounds and other glyphs keep their normal colors. Duplicates can be saved, and warnings disappear as values become unique.
- Save, per-key content restore, and restore defaults are available. An empty corner hint hides it; an empty main character cannot be saved. Draft content survives Activity recreation. Xiaohe mapping hints continue to follow the selected input mode and the existing mapping switch.
- Tests cover independent conflict detection, changed output and stable geometry, saved contents, empty hints, and pixel-level verification of the original A label and W corner hint colors.

## Completed in v0.7.0: everyday toolbar and input tools

- Main toolbar actions open Emoji, Clipboard, Input Mode, and Text Edit panels; settings and layout configuration live in the secondary menu. The set and arrangement follow Aeix's needs rather than mirroring another IME's complete toolbar.
- Unicode 15.1 emoji data is bundled with its license. Category browsing, recent items, and insertion work offline.
- Clipboard history is plain-text only, bounded, and supports insert, pin, delete, and clear. It persists locally, supports quick paste, and offers JSON import/export. A compact category rail filters all, text, links, phone numbers, email addresses, and common street addresses; items appear in a two-column scrolling grid. Password fields do not expose clipboard history or text editing.
- Text editing presents select all, cut, copy and paste above a cursor pad with horizontal and vertical movement, line/document positioning, selection mode and repeating forward/backward deletion.
- Panels replace the key area while keeping the top-bar and editor geometry fixed. Rime composition stays active while browsing; inserted text or mode changes are ordered after its resolution.
- Android device checks cover panel layout, emoji and clipboard insertion, text editing, input-mode changes, composition continuity, and portrait/landscape geometry.

## Completed in v0.7.1: toggle panels from their toolbar icons

The toolbar remains visible while tools are open, including during composition. Tapping the active tool icon closes its panel; tapping a different icon switches panels. The existing More icon toggles the secondary menu. The redundant panel title and return row are removed, preserving more room for content. Closing a panel restores the letter keys or expanded candidate page, without changing the pinyin or keyboard geometry.

## Completed in v0.7.2: tool drawers and separate toolbar/candidate controls

Tools open by sliding down into the existing key area and close by sliding up, using the candidate drawer's 240 ms timing. Top-bar, keyboard-height and host-editor bounds stay fixed, and controls below moving panels cannot receive accidental key presses. Animation cancellation and IME dismissal clear the panel state. The idle toolbar and candidate row have separate controls: the candidate row contains only candidates, horizontal finger scrolling and expansion, with no More, Emoji, clipboard, input-mode, text-editing, hide-keyboard entry, or left/right page buttons. This supersedes v0.7.1's tools-during-composition behavior. Composition hides tools; commit or empty input restores the toolbar.

## Completed in v0.7.3: wider landscape height range

The landscape slider, stored setting and rendered input area accept 20%–70%; portrait remains 20%–50%. The measurement still covers keys plus the fixed toolbar/candidate slot and excludes the floating encoding popup, navigation insets and extra bottom spacing. The landscape default stays at 49% until the owner selects a new value through real-device testing. Existing saved values are retained.

## Completed in v0.7.4: landscape default selected on the phone

The landscape default is 59%, selected by the owner after testing on the realme GT Neo6. Its adjustable range remains 20%–70%; portrait stays at a 34% default and a 20%–50% range. Existing saved height values are preserved. Untouched earlier defaults migrate to 59%; existing saved 49% or other custom values remain intact.

## Completed in v0.7.5: candidate paging with a partially clipped first row

At taller input-area heights, a partially clipped first candidate row could leave Flexbox's reported scroll offset at zero and disable Page Up. The candidate list now includes the first row's pixel offset when deciding whether it can scroll, so page controls remain enabled at the 59% landscape default. Device coverage verifies page-down, page-up, and row movement on screen.

## Completed in v0.7.6: text editing pad redesign

The text editor panel places select all, cut, copy and paste in a compact action row above a cursor pad. The pad puts up/down/left/right around a selection toggle, with separate controls for line and document ends and forward/backward deletion. Arrow movement extends a selection while selection mode is active. Direction and delete keys repeat while held and stop cleanly when the touch ends or leaves a key. Selection status from the active editor is reflected by the selection control.

## Completed in v0.7.7: Gboard-style text editing layout

The owner chose Gboard's text-editing arrangement. Tall Left and Right targets surround an Up/Select/Down column on the left, while Select All, Copy and Paste form the right action column. Cut replaces Select All when a text selection exists, and Copy is disabled without a selection. Document start/end and Backspace occupy the bottom row. The previous top action row, individual line-end controls and forward-delete key are replaced by this layout. The existing height budget, drawer transition, selection behavior and held-key repetition remain in place.

## Completed in v0.7.8: supplied menu icon

The toolbar's secondary-menu button uses the owner's four-square SVG from the shared icon folder, converted to an Android vector with matching toolbar colour. The original SVG is preserved in `artwork/keyboard/menu.svg`.

## Completed in v0.7.9: stronger menu icon

The owner supplied a heavier four-square menu SVG after finding the previous icon too faint. The toolbar now uses the new asset's black fill and thicker shape. The original source replaces `artwork/keyboard/menu.svg`; the Android vector retains its even-odd cutouts and combined group transforms.

## Completed in v0.8.0: categorized clipboard grid

Clipboard history uses the app-private local store and keeps password-field restrictions. A compact category strip filters All, Text, Links, Phone, Email, and Address. Items are classified locally from their text format, and unmatched content stays in Text. The history is presented as a vertically scrolling two-column grid; insertion, pinning, deletion, and clearing remain available. Device checks cover category filtering, grid columns, and the compact rail.

## Completed in v0.8.1: floating pressed-key previews

Pressed-key previews use a touch-through IME popup, so the complete bubble and pointer can extend above the keyboard window. The bubble avoids physical screen edges while its pointer stays centered over the pressed key. Preview display does not change keyboard or editor geometry; device checks cover the top row and both horizontal edges in portrait and landscape.

## Completed in v0.8.2: long-press alternate characters

Holding a letter key through Android's long-press timeout replaces the primary-character preview with that key's configured symbol hint. Releasing commits the alternate, while sliding off or cancelling the gesture dismisses it without input. The output uses the configured symbol hint independently of Xiaohe mapping hints; long-press language switching and repeating Backspace retain their existing behavior. Portrait and landscape device checks cover alternate display, commit, cancellation, and stable input-area geometry.

## Completed in v0.8.3: language-aware long-press character menus

- Holding a letter opens a horizontally selectable character strip, with the configured symbol hint still selected by default. The pointer remains attached to the key; edge menus grow inward and fit within the screen. Releasing enters the highlighted item, while cancellation dismisses it.
- Default menus include the key's own main text and capital. Chinese mode adds pinyin tones to A/E/I/O/U and ü plus its tones to V; English mode provides common Latin accents and variants. The selected language updates the menu without changing geometry, and Xiaohe mapping hints do not become output text.
- Selecting lowercase a–z follows the ordinary key path and continues full-pinyin or Xiaohe composition. Capitals, accented characters and symbols remain literal text; an apostrophe selected from a symbol hint is literal, preserving v0.8.2 behavior.
- Existing per-key menus take precedence in both languages. The content editor accepts up to ten entries of sixteen UTF-16 code units each; clearing the menu field restores the language defaults. Editing the main letter also changes its generated default alternates.
- Unit checks cover language differences, duplicate removal and saved-menu precedence. Device coverage exercises ten-item menus, accented output, continued full-pinyin and Xiaohe input, literal punctuation/capitals, unchanged geometry and both orientations.

## Completed in v0.8.4: consistent long-press menu reveal

The floating popup keeps a fixed screen-space window from the initial key preview, so opening the menu changes only the Canvas drawing. The preview body expands inside that window with the same 220 ms animation on left and right keys; the pointer remains attached to the pressed key. Device checks capture intermediate frames on both sides and assert that popup bounds stay fixed while choices remain selectable and cancellable.

## Completed in v0.8.5: faster long-press menu reveal

Real-device feedback found the 220 ms expansion too slow. The menu now expands in 150 ms with the same interpolation on both sides, retaining the fixed popup window and key pointer.

## Completed in v0.8.6: shorter menu expansion

Further real-device feedback requested a quicker reveal. Expansion now takes 100 ms instead of 150 ms, keeping the same animation curve, fixed popup and pointer. The system long-press trigger time is unchanged.

## Completed in v0.8.7: more responsive menu selection

Long-press menu selection now switches after the pointer moves 30% of the distance between neighboring choices, while keeping each choice's center aligned with its own selection. The initial touch offset is preserved, and left- and right-edge menus use the same rule.

## Completed in v0.8.8: adjustable long-press selection sensitivity

Input settings include an automatically saved sensitivity slider from 1.0× to 2.5×, defaulting to 1.7×. Higher values lower the pointer distance required to switch choices, and the chosen value persists across orientation changes.


## Completed in v0.8.9: full-range sensitivity scaling

The sensitivity multiplier now scales the full swipe distance before counting selection steps, so the setting shortens travel across successive choices as well as the initial transition. Device checks cover movement thresholds to the first and second adjacent options at low, default and high settings.

## Completed in v0.8.10: editor-aware language defaults

Editor classification now separates language defaults from language availability. Chrome search/address fields and terminal-style `TYPE_NULL` editors keep the current language; URL and email fields default to English through a setting that can be turned off. English, full pinyin, and Xiaohe remain selectable in every editor, including passwords. Terminals receive committed conversion results without relying on composing-text support, and predictions stay limited to ordinary text fields. Password clipboard restrictions remain independent.

## Completed in v0.8.11: optional editor pinyin preedit

The “输入框显示拼音” setting controls whether active pinyin composition is also sent as composing text to the application editor. It defaults on to preserve the existing behavior. When off, Aeix keeps the pinyin in its floating encoding area and still commits the selected Chinese candidate normally.

## Completed in v0.8.12: send and input-mode icons

The Enter key displays the owner's paper-plane SVG when the editor requests Send. The input-mode toolbar and secondary-menu entries share the owner's keyboard SVG. Both assets are converted to Android vectors and preserved under `artwork/keyboard`; action behavior and key geometry remain unchanged.

## Completed in v0.8.13: active tool indication

The toolbar keeps the icon for the open tool panel highlighted with a blue tint and soft background. The highlight clears when the panel closes, preserving a clear target for closing it again.

## Completed in v0.8.14: concise frontend styling

The settings and layout editor use clear section hierarchy, larger labels, roomy hit targets, rounded surfaces, and restrained accent colors. Explanatory helper paragraphs were removed from controls; action labels and accessibility names remain. Tool category labels and text-edit actions remain comfortably readable.

## Completed in v0.8.23: real-device acceptance

The owner confirmed that v0.8.23 passed real-device acceptance and approved its publication. This accepted version was the baseline for future changes.

## Completed in v0.8.25: real-device acceptance

The owner confirmed that v0.8.25 passed real-device acceptance and approved its publication. This accepted version is the baseline for future changes.

Continue recording friction found in normal English input, full pinyin, Xiaohe double pinyin, language switching, candidates, punctuation, editing, tools, and portrait/landscape use. Choose further work from those concrete problems before extending the customization backlog.

## Later: more customization and optional enhancements

Resume additional key appearance/layout options after the core typing and everyday toolbar flows are usable. Additional optional tools and their priority have not yet been decided. Prediction quality and candidate-count tuning remain deferred. Keep composition text in its separate floating popup; showing tools or candidates must not change keyboard height or host-app geometry.

## Release readiness

Before treating builds as stable end-user releases:

- Keep the persistent signing key safely backed up. The v0.8.23 signing identity has been rewrapped with a strong PKCS#12 password and assigned to the distribution signing configuration. Cloud run 49573871321 passed compile, APK certificate verification, and Android 35 device checks; the legacy secret was removed afterward.
- Aeix-authored software is licensed under GPL-3.0-or-later. Preserve third-party licenses and attribution, including in the APK.
- Keep offline keyboard input and Android device checks in the release validation; network access is limited to explicit user-initiated model downloads.

The v0.8.23 GitHub asset is a debug APK signed with the persistent CI key. The workflow restores the rewrapped PKCS#12 key and checks the APK certificate; later builds keep the same certificate for in-place upgrades. Cloud run 49573871321 also matched the published v0.8.23 certificate (e14ee2070ac2b357821c6fba7a1228b6e65470b976e8c65e65c51ef47562486d). The old v0.2.3 asset used a different certificate and requires a clean install. The v0.8.25 release was built and published by the tag-based release workflow (run 50527881830), which prepares a signed release APK and AAB, verifies the tag against versionName and the APK certificate, writes SHA-256 checksums, runs the Android 35 IME checks against the tag's debug APK, and attaches the artifacts to the GitHub release. The v0.8.25 APK keeps certificate e14ee2070ac2b357821c6fba7a1228b6e65470b976e8c65e65c51ef47562486d, passed all 27 Android 35 IME checks in both navigation modes, and is published with SHA-256 e6dd34f262547ea9175b3e0999801f4f3da10dbd444b61bfee9bac11a02aeaaf for the APK and 5b7f4327c5d7c51b151db913c0a39b43121b97a170595c4cfef30968e6d6a957 for the AAB.

## Prediction-data evaluation outcome

The [Octagram experiment](docs/prediction-evaluation/README.md) established that size and indexed lookup are feasible, but its inferred word boundaries produce fragments. The [UD corpus evaluation](docs/prediction-evaluation/word-boundary.md) confirmed that exact token boundaries avoid those fragments, while currently available simplified data is only a small learner-essay test set. Traditional UD corpora are too small/domain-specific and have CC BY-SA and underlying-text attribution obligations. A separate public Wikipedia character n-gram sample better matches a next-character interpretation, but it is Traditional Chinese, its reverse conversion is lossy, and its corpus licensing/reproducibility needs review.

The pinned Simplified Chinese Wikimedia snapshot was selected for an experimental character model. Its article-level test, corpus-domain limits, and source license are recorded below. The model is now bundled with attribution; the evaluation is not a claim of chat quality.

The first pinned Wikimedia character slice is now measured: trigram plus bigram backoff reaches 48.6% top-5 on disjoint articles; a training-count threshold of 2 reduces the top-5 candidate index to about 5.8 MiB with 47.9% top-5 on that same validation split. This earlier one-shard validation is only a parameter-selection result, not final accuracy. The final independent test across all six shards is recorded below.

The six-shard Wikimedia matrix is complete. With training count threshold 2 and trigram plus bigram backoff, independent shard validation top-5 ranges from 47.9% to 55.8% (mean 50.6%) with 99.9–100% context coverage. Per-shard top-5 gzip proxies range from about 1.9 to 5.8 MiB and overlap; they are not additive APK estimates. The global merge is now complete: the approximately 20% training page split across all six shards produces 10,588,176 compressed bytes of top-5 indexes. On a separate, previously unused page-id test split, trigram with bigram backoff reaches 52.38% top-5 and 99.99% candidate coverage. These are encyclopedia next-character results, not messaging quality. See the [merged report](docs/prediction-evaluation/WIKIMEDIA-MERGED-REPORT.md).

The Android benchmark is complete; see the [method](docs/prediction-evaluation/ANDROID-BENCHMARK.md) and [measured result](docs/prediction-evaluation/ANDROID-BENCHMARK-RESULT.md). On Android 35 the full model queried in about 21 µs median after warmup, but importing gzip JSON into SQLite took about 28.6 seconds and produced a 28.7 MB database.

The [Android format comparison](docs/prediction-evaluation/ANDROID-INDEX-COMPARISON.md) is complete. The full AIXPRED1 binary index is 19,392,150 bytes versus SQLite's 28,741,632 bytes. A production Android 23 compatible reader now maps it read-only and returns ordered candidates with two-character lookup and one-character fallback. The complete model passed 8,192 candidate and order checks on Android 35.

The owner has accepted v0.8.25 after real-device testing. The current branch includes the prediction reader, background lookup, user setting, and end-to-end prediction device checks; the remaining prediction work is real-device resource and usefulness validation. Continue fixing issues found in normal use before extending customization.
