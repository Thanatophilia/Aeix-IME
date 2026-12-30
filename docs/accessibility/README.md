# Keyboard accessibility (0.9.5 development)

The owner accepted the preceding compatibility candidate's experience. This stage adds accessibility support; it is not a claim that TalkBack speech or every physical-device scenario has already passed. APK builds remain in GitHub Actions, and this work does not publish a release or tag.

Update (2026-12-30): the owner accepted the TalkBack candidate with “测试完成，通过”. See [the pinned candidate, complete raw regression evidence and acceptance boundaries](RESULT-0.9.5.md). No device/TalkBack version or individual checklist results were supplied; the unchecked rows remain a record of missing detail, not a claim that the overall candidate was rejected.

## Implemented behavior

- Each visible Canvas key has an accessible button node. Drawing, ordinary touch hit testing and virtual-node bounds use the same KeyCell geometry, including custom portrait/landscape layouts and clipped scrolling cells.
- Touch exploration produces hover events only. The accessibility service can focus a key and activate its click once; the click uses the existing key dispatcher, learning policy, punctuation handling and feedback preferences. The keyboard does not take input focus from the editor.
- Function-key names describe Shift/caps-lock state, the active language, Space, Backspace, page destinations and the editor's Enter action. Common punctuation has explicit spoken names; other custom labels retain their actual text. No editor contents are read or announced by the key delegate.
- Shift's accessible long-click action toggles caps lock. The language key's accessible long click opens Android's input-method picker. Existing per-key long-press alternatives are listed as individual custom accessibility actions, up to the supported ten choices.
- Accessible forward/backward scrolling moves symbol pages/categories or the numeric symbol rail. Only visible cells are exposed. Remapping a key or restarting an editor invalidates old semantic targets; disabled or hidden keyboards reject actions.
- Compact candidates, expanded candidates and pinyin choices keep their native accessible views. Expanded-page selection, long press, filtering, paging, Enter and Backspace cannot bypass the page's disabled-input guard during transitions.

Ordinary touch gestures, multi-finger ordering, key painting and the Rime command queue are not replaced by a second accessibility input engine. There is no automatic speech of committed text or clipboard content.

## Cloud verification

The signed compatibility workflow builds the application and instrumentation as Release with the distribution certificate. Its accessibility job runs AccessibilityDeviceTest on API 35 x86_64 under both gesture and three-button navigation. The dedicated job disables automatic test retries; original logs and per-case JSON outcomes are retained in accessibility-device-evidence. The existing full device regression also includes these tests, and the API 23/36 offline-upgrade checks remain enabled.

The accessibility tests ask UiAutomation to enable touch exploration and assert that AccessibilityManager actually reports it enabled. They restore service flags, orientation and modified preferences afterward. They check:

1. Hovering across keys emits individual hover events and commits no text. Focusing and activating a key commits exactly once; a custom alternate action reaches the editor.
2. Uppercase, caps lock, deletion, Space and Enter work through accessible clicks. Full-pinyin and Xiaohe candidates can be selected from compact/expanded native views in portrait and landscape while retaining editor focus.
3. Custom node bounds match the live keyboard. Old remapped, disabled, scrolled-off and restarted-editor nodes cannot act on replacement targets. Numeric and symbol scrolling remain accessible.
4. Cached native candidate actions cannot bypass disabled input.

Only synthetic fixtures and aggregate pass/fail outcomes are saved. Each JSON explicitly records realTalkBackSpeechVerified=false. UiAutomation exercises the platform accessibility protocol, not an installed TalkBack service or a speech synthesizer. Do not turn protocol success into a claim that actual spoken output, swipe order or double-tap behavior has been manually accepted.

## Physical TalkBack acceptance

Use the separately named GitHub-built accessibility candidate, retaining the accepted compatibility APK as a baseline. Record candidate checksum/commit, model, Android version and navigation mode. Never uninstall or clear existing data for an upgrade check.

- [ ] Enable TalkBack and select Aeix. Explore letters, punctuation, Space, Shift, Backspace, language/page keys and the current Enter action; each should be identifiable without typing during exploration.
- [ ] Move accessibility focus with left/right swipes and activate keys with TalkBack's double tap. Check lowercase, one-shot uppercase, caps lock, deletion and switching languages without lost editor focus or duplicate commits.
- [ ] Use the focused key's accessibility actions for alternate characters, caps lock and the input-method picker. Check custom key contents and layouts.
- [ ] Select full-pinyin and Xiaohe candidates in the compact row and expanded page. Check pinyin filters, single-character filtering, paging, candidate copying and post-commit predictions.
- [ ] Scroll symbol pages/categories and the numeric symbol rail with TalkBack. Check portrait/landscape and gesture/three-button navigation where supported.
- [ ] Repeat with password/restricted fields and app switches. Confirm no additional editor-text or sensitive-clipboard announcement is introduced, and preserve existing privacy and learning behavior.
- [ ] Disable TalkBack and repeat normal taps, long-press alternatives, two-thumb typing, Space cursor motion and Backspace gestures.

Actual speech pronunciation, TalkBack gesture behavior across versions and all symbol-name fallbacks remain physical acceptance items. Portable settings/layout backup is not part of this stage.
