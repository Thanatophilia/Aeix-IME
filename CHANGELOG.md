# Changelog

## 0.9.5 (development)

- Reset expanded-candidate width and layout before measuring children, not between RecyclerView measurement and layout; exercise live width changes without invalidating measured holders. Scope the backup-entry test to the settings scroll view and retain only current-phase instrumentation logs, without automatic retries in the complete regression.
- Add system-file-picker export and previewed restore for general settings, portrait/landscape layouts, custom key text/hints and alternates. Validate the entire bounded versioned JSON before confirmation; reject unknown fields, invalid types, out-of-range values and overlapping geometry.
- Keep clipboard settings/history, shortcuts, dictionaries, learning/privacy switches, recent usage and model selection out of this backup. Roll back failed preference writes and recover interrupted restores from an app-private journal. Add signed dual-navigation backup checks without automatic retries.
- Expose Canvas keys as individual accessible buttons with matching visible bounds, hover exploration, focus activation, spoken function-key labels, alternate-character actions and accessible symbol/numeric scrolling. Reuse the existing input dispatcher and keep editor focus.
- Reject stale remapped/editor-session key nodes and block candidate actions while the candidate page is disabled. Add signed Release accessibility protocol checks with touch exploration actually enabled, without test retries; real TalkBack speech and gestures still require physical-device acceptance.
- Add signed Release instrumentation for offline fresh installs on Android API 23 and 36, with real English, full-pinyin and Xiaohe input in portrait and landscape.
- Exercise an in-place upgrade from the pinned 0.9.4 official APK. Check themes, settings, custom layouts and key contents, shortcuts, clipboard history, learned vocabulary and personal predictions again after a process restart.
- Keep the existing API 35 dual-navigation regression. Compatibility runs retain first failures without automatically retrying them; ARM64 and external-app acceptance remain separate physical-device checks.
- Record owner acceptance of the preceding TalkBack candidate and its matching complete regression evidence; retain missing device/per-case details as unknown. This does not publish 0.9.5.

## 0.9.4

- Show the final pinyin candidates sooner when typing or deleting quickly in long text. Aeix still sends every key to Rime in order and combines intermediate updates for up to eight consecutive letters or backspaces.
- Prioritize typing over loading more candidates. Skip outdated prediction searches while preserving personal learning and saves.
- Reuse key previews and the floating pinyin window between taps. Brief dictionary loads no longer flash a progress message. Emoji data loads when you open the panel.
- Keep a held lowercase letter when Android restarts the same standard text field during a tap. Changing fields or cancelling the tap still discards the pending press.

## 0.9.3.2 (development)

- Keep each Rime key in order and publish fewer intermediate composing edits and candidate rows during bursts. Limit each batch to eight matching keys.
- Skip short-lived dictionary loading indicators, reuse the non-interactive preedit window between words and avoid redundant window updates.
- Preserve a single Latin press across a redundant restart of the same ordinary text field. Test editor transitions, cancellation, mixed typing and deletion, and collect aggregate input timings during device tests.

## 0.9.3.1 (development)

- Reduce repeated rendering and editor reads during typing. Reuse candidate views and the key preview window, and defer emoji decoding until the panel opens.
- Keep input commands in order ahead of queued candidate page loads. Discard superseded prediction queries while preserving personal learning and saves.
- Add Android tests for rapid input in a long editor, candidate reuse and prediction bursts. Include aggregate timing and memory measurements in the device evidence.

## 0.9.3

- Add persistent system-following, light and dark appearance modes. Apply matching colors to the keyboard, expanded candidates, previews, editing tools, clipboard panels, settings and system bars; retain existing light colors and key geometry.
- Keep the native input-method window theme intact and apply appearance to custom view contexts, preserving editor visibility and focus in three-button landscape mode. Rebuild only the input view on appearance changes without resetting the engine or learning stores; exercise modes, icons, geometry and prediction selection on Android 35.
- Preserve sensitive one-time clipboard paste through themed keyboard view contexts, without recording clipboard history or sending the text through engine learning.
- Retain the accepted 0.9.2.3 prediction-count removal and fixed 49-candidate behavior.

## 0.9.2.3

- Remove prediction candidate-count settings after the owner confirmed that smaller counts still crash the expanded post-commit prediction page. Restore complete model decoding and the fixed 49-candidate merge; ignore earlier count preferences on upgrade.
- Keep the prediction on/off switch, disabled-model loading protection and local crash diagnostics. Verify that old 5/10/20 preferences cannot truncate compact or expanded predictions and selection still commits the word.

## 0.9.2.2

- Add local crash diagnostics to capture the unresolved physical-device candidate-page failure. Keep one private report with exception types, bounded stack frames and the current candidate setting; omit exception messages and typed text, and delegate to Android's existing crash handler.
- Expose a manually copied diagnostic report in settings, with system crash/ANR reason fallback when available. This is a diagnostic test build; the 0.9.2.1 change did not resolve the owner's crash.

## 0.9.2.1

- Reset the expanded candidate layout when replacing or clearing its contents so a shorter prediction list cannot reuse stale flex lines and scroll anchors. Keep incremental pinyin loading intact.
- Exercise scrolled list shrinkage, reopening and actual IME prediction selection with 5, 10, 20 and 49 candidate limits in both navigation modes.

## 0.9.2

- Avoid loading the offline model while prediction is disabled; release the controller's model reference when switching it off and reload on enable.
- Offer 5, 10, 20 or 49 prediction candidates, applying the cap during model decoding and personal-candidate merging. Preserve the existing default of 49 and keep pinyin candidates independent.
- Measure controller response, index queries and sampled memory across prediction settings using authored continuation tasks. Report sample hits and estimated typing savings separately from real-device measurements.

## 0.9.1.1

- Apply system bar styling only after attaching the user dictionary view. Exercise the settings button, protected window and initial list load in device tests.

## 0.9.1

- Add separate custom shortcuts and full-pinyin/Xiaohe user-dictionary management. Edit words, export or restore checked backups, and clear learned rankings separately from personal predictions.
- Offer Android-marked sensitive text once, masked and without history or learning, by default. Keep password editors blocked and provide ignore and normal-save settings.
- Keep composing candidate views in place when only the prediction context changes.

## 0.9.0

- Add 200 original offline pinyin regression examples, with fixed development and held-out splits, full-pinyin and Xiaohe encodings, and an isolated Android comparison against the v0.8.37.1 full-pinyin schema. Keep exact-candidate accuracy separate from prediction accuracy and real-app typing tests.
- Restore the pinned upstream full-pinyin spelling rules for expanded finals and common letter-order mistakes. On the authored corpus, first-candidate hits increase from 168/200 to 177/200, while all 190 non-typo candidate lists remain unchanged. Leave Xiaohe rules and dictionary frequencies unchanged; archive raw traces, separate held-out results and remaining errors in `docs/pinyin-evaluation`.
- Refresh bundled schemas on upgrades without replacing the user's dictionary or learning data. Keep the large dictionary out of repeated asset copies and repair incomplete first-time installs.
- Preserve key and candidate vibration/sound, space-bar cursor movement, deletion-range gestures and all accepted punctuation pairs.

## 0.8.37.1

- Add the 16 requested punctuation pairs: ［］ ｛｝ <> 〈〉 〔〕 〖〗 〘〙 〚〛 〝〞 ﹙﹚ ﹛﹜ ﹝﹞ 〈〉 ⦅⦆ ⟨⟩ ⟦⟧.
- Check insertion, selected-text wrapping, existing-closer skipping and empty-pair deletion for every added pair. The 成对标点 switch still controls pairing, and pasted text remains unchanged.

## 0.8.37

- Slide left from Backspace to preview a deletion range in the editor, then release to delete. Slide back or cancel to restore the original selection. Reject stale text, partial snapshots, terminal/password fields and unfinished pinyin instead of deleting unseen text.
- Backspace taps now delete on release so a swipe never starts with an accidental deletion. Long presses still repeat, and releasing, canceling or leaving the key stops them.
- Add optional 键盘 → 成对标点, off by default. Insert matching brackets or quotes with the caret inside, wrap selected text, skip an existing closer and delete an empty pair together. Pasted text is unchanged.
- Preserve combined emoji, modifiers, flags, keycaps and combining marks during gesture selection. Add unit and real-editor device regression coverage.

## 0.8.36.3

- Request a native system click vibration through Android's vibrator service, with the VIBRATE permission and touch-feedback usage, instead of relying on the keyboard-specific View feedback route on newer devices. Keep the system and app feedback switches in effect.
- Add vibration and sound to compact and expanded candidates, predictions, pinyin choices and candidate-page controls. Use the same live settings as keyboard keys and avoid duplicate automatic feedback.
- Cover native vibration routing and candidate selection feedback. The owner confirmed key sounds work in 0.8.36.2; vibration on the realme GT Neo6 running Android 16 needs another physical-device check.

## 0.8.36.2

- Follow Android's touch-feedback and sound-effect switches independently instead of using the ringer mode to suppress both.
- Use keyboard haptic flags and the app-controlled sound-effect API with the system default volume, matching Fcitx5's system-feedback path. Turning off 跟随系统设置 lets the app switches request feedback directly; Android may still restrict vibration or mute audio.
- Cover the actual View haptic parameters and sound volume, plus live system-setting changes and independent app switches.

## 0.8.36.1

- Group key vibration, key sounds and ringer-mode following under 声音与触感. Vibration now defaults to on unless you explicitly disabled it. Sounds default to off.
- Use Android’s keyboard tap haptics and standard, Space, Backspace and Enter sound effects. By default, silent mode suppresses both and vibrate mode suppresses sound. Changes apply on the next press.

## 0.8.36

- Slide left or right on the wide space bar to move the cursor. A swipe never inserts a space or accepts unfinished pinyin. Tap as before to select a candidate or type a space.
- Add optional key haptics under 键盘 → 按键振动. The switch is off by default and takes effect immediately.

## 0.8.35

- Keep Rime user dictionary lookups and learning out of password, no-suggestions and no-personalized-learning fields in both pinyin modes.
- Submit overlapping letter taps in press order and discard pending touches on cancellation or editor changes.
- Preserve prediction context when a quick Backspace removes a queued pinyin letter. Add regression coverage for expanded-page deletion and compact prediction dismissal.

## 0.8.34

Backspace clears the compact post-commit prediction row first.

### Changes since 0.8.33

- When post-commit predictions are visible, the first Backspace restores the toolbar without deleting committed editor text.
- Holding Backspace to dismiss predictions does not repeat into committed text; expanded candidate-page Backspace keeps its existing behavior.
- Add Android device regression coverage for prediction dismissal and committed-text preservation.

## 0.8.33

Final service-state and long-press interaction fixes.

### Changes since 0.8.32

- Preserve quick-paste offers and their expiry across normal editor restarts while clearing them for password editors.
- Anchor long-press selection to the original touch position when menus are shifted to fit near screen edges.
- Add regression coverage for quick-paste persistence and clamped long-press menus.

## 0.8.32

Editor privacy and service state management.

### Changes since 0.8.31

- Keep U/V and other long-press menus on their default symbol while the finger stays still or jitters slightly. Selection now follows displacement from the key's touch origin even when a wide menu is shifted to fit the screen.
- Respect Android's no-personalized-learning editor flag: skip both personal prediction queries and learning while keeping ordinary offline predictions available. Editors requesting no suggestions skip post-commit predictions and personal learning.
- Move prediction model loading, preference listeners, query state and personal-data writes into a dedicated controller; move clipboard tracking, quick-paste expiry and capture retries into another controller.
- Keep prediction requests distinct across editor changes and repeated contexts, reject results from old models or preferences, cancel obsolete clipboard callbacks, and prevent schema-switch callbacks from restoring an old editor's composition.
- Add regression coverage for editor learning policy and stale prediction results.

## 0.8.31

Candidate strip cleanup and arrow sizing.

### Changes since v0.8.30

- Removed the previous/next page buttons from the compact candidate strip; the strip remains horizontally scrollable by finger, and the expanded candidate page still provides the full Rime candidate sequence.
- Unified the downward arrow button size between the idle toolbar and the candidate strip.

## 0.8.30

Fix prediction candidate-page opening from the post-commit row.

### Changes since v0.8.29

- The expanded prediction page can now be opened by the top-bar expand button after prediction results arrive.

## 0.8.29

Expanded prediction candidate page.

### Changes since v0.8.28

- The post-commit prediction row now exposes the expand control. Expanding it shows all predictions in the scrollable candidate page without the pinyin or single-character rail; predictions can be selected, long-pressed to copy, and the page supports scrolling, Backspace, Enter, and collapse. Selecting a prediction closes the page and continues the prediction chain.

## 0.8.28

Development baseline for the next Aeix IME release.

### Changes since v0.8.27

- Replaced the built-in Wikimedia character model with the LCCC + OpenSubtitles AIXPRED2 dialogue phrase model (LCCC-base MIT, OpenSubtitles/OPUS terms, jieba MIT, OpenCC Apache-2.0). The built-in index uses compact AIXPRED2 version 2 records.
- Raised the prediction candidate limit to 49, matching fcitx5 Pinyin's default PredictionSize of 49; personal predictions are also capped at 49.

## 0.8.27

Released with fcitx5-aligned letter-key corner symbol hints.

### Changes since v0.8.26

- Aligned the default letter-key corner symbol hints with the fcitx5 QWERTY layout: Q–P show 1–0, A–L show @ * + - = / # ( ), and Z–M show ' : " ? ! ~ \.
- Updated the keyboard and long-press checks for the new corner symbols.

## 0.8.26

Released with downloadable and importable prediction model packs and on-device personalized prediction.

### Changes since v0.8.25

- Added prediction model management: the launcher's “联想模型管理” screen lists the built-in model, installed packs, and online packs from the `model-packs` release manifest; packs download over HTTPS on user request, import from local `.aixmodel` files through the system document picker, switch the active model, and delete installed packs.
- Model packs are verified by SHA-256 and size for the archive and every file, then validated as AIXPRED1 or AIXPRED2 indexes before atomic installation in app-private storage; the built-in model remains the fallback.
- Added the INTERNET permission for user-initiated model list and pack downloads; keyboard input, local import, and all other features remain offline.
- Added the optional `dialogue-phrase-v1` AIXPRED2 phrase model pack trained from pinned Tatoeba Chinese sentences (CC BY 2.0 FR), KdConv and CPED dialogues (Apache-2.0). Prediction can now suggest complete words or phrases (1–4 Han characters) using up to four trailing Han characters of context; AIXPRED1 character packs remain supported.
- Updated the `Publish model packs` workflow to build and merge both the Wikimedia character pack and the dialogue phrase pack, and extended prediction context and model loading for phrase indexes.
- Added optional on-device personalized prediction: committed Chinese words/phrases and up to four Han characters of context are counted in app-private storage, never uploaded, skipped in password and non-prediction editors, ranked ahead of base-model candidates, and can be toggled off or cleared in “联想模型管理”.

## 0.8.25

Released after real-device acceptance.

### Changes since v0.8.23

- Balanced the space-bar language label and icon as one centered group, including narrow and shortened saved keys.
- Kept the persistent distribution signing identity used by v0.8.23 so an accepted 0.8.25 build can upgrade in place.
- Kept the offline prediction index in the normal application build. CI regenerates and verifies the AIXPRED1 assets from the pinned model inputs before packaging.
- Added a tag-based release workflow that runs the Android 35 IME checks, builds a signed release APK and AAB, verifies the APK certificate, writes SHA-256 checksums, and attaches the artifacts to the GitHub release.

### Release checks

Real-device acceptance passed on the target phone before tagging.

## 0.8.23

The v0.8.23 release was accepted on the realme GT Neo6. It introduced persistent clipboard history and quick paste, the current symbol and numeric pages, expanded candidate browsing, Xiaohe double pinyin, editable layouts and key content, Emoji, text-editing tools, long-press character menus, and the offline next-character prediction path.
