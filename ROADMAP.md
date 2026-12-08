# Aeix IME Roadmap

This document records the product direction discussed with the project owner. It is a planning guide; items without an explicit decision are marked open rather than treated as requirements.

## Product goal

Build an Android input method with an independent, customizable keyboard frontend and fully offline Chinese input. The frontend owns Android IME behavior, drawing, touch handling, candidates, and settings. librime provides the local input engine and dictionary.

## Design principles

- Keep the keyboard responsive and fully usable without network access.
- Use a custom View and Canvas for the keyboard. Keep drawing and hit testing driven by the same layout model so key geometry stays consistent.
- Keep the measured keyboard height separate from the floating pinyin preedit and system navigation insets.
- Keep the idle toolbar and active candidate row in the same permanent top-bar slot. The preedit remains a separate floating popup above that area.
- Validate behavior on real Android IME windows, in portrait and landscape, with gesture and three-button navigation.

## Current baseline: v0.3.1

The previous tagged release is v0.2.3. The current implementation redesigns the candidate page around pinyin choices and a separate candidate grid.

- Android IME frontend with a Canvas QWERTY keyboard: letters, Shift, Backspace, symbols, comma, language switch, Space, period, and Enter.
- Shift supports one-shot uppercase and double-tap caps lock. Backspace repeats while held and stops on release, slide-off, cancellation, or keyboard dismissal.
- Tap the language key to switch English/Chinese; long-press it to open Android's input-method picker.
- Offline full pinyin through bundled librime and a simplified-Chinese dictionary, with a shared candidate/toolbar slot, candidate paging, and a floating pinyin preedit.
- The preedit popup grows with typed letters, shrinks when deleted, and is capped at the available keyboard width. It does not contribute to keyboard height or resize the app.
- Keyboard height defaults to 34% and is adjustable from 20% to 50%. Portrait and landscape heights are stored separately. System navigation insets and adjustable bottom spacing are handled outside the keyboard-height budget.
- Android 35 emulator checks cover offline operation, portrait/landscape, gesture/three-button navigation, keyboard geometry, and preedit resizing.

## Completed in v0.3.1: candidate page redesign

The compact top-bar candidate row keeps its horizontal scroll and previous/next controls. The expanded page uses three areas in the existing key view: complete pinyin syllable splits on the left, an adaptive candidate grid in the center, and Backspace/page/Enter actions on the right. The top bar shows the page number and a collapse action. Candidate, split, and action cells share geometry for drawing, touch, and accessibility. Selecting a candidate commits it and closes the expanded page. Selecting a split replays the raw full-pinyin code to Rime with apostrophe boundaries; separators stay hidden in the host editor and floating preedit. The floating preedit remains independent, and opening/closing the page does not resize the host app or keyboard.

The split rail derives complete syllable paths from the same bundled simplified-Chinese dictionary, including the active path reported by Rime. This gives the user a working pronunciation choice without a librime fork. It may offer a different set or ordering from CyIME's Prism-graph alternatives; matching those alternatives remains a possible engine-level refinement.

## Next: offline double pinyin

Add double-pinyin input while preserving full pinyin. Both modes must work with the bundled engine and dictionary without network access.

- Provide an input-mode/solution setting that is discoverable from the keyboard settings flow.
- Investigate engine-backed alternate syllable segmentation and candidate-page choices for ambiguous pinyin input.
- Keep composition, candidates, paging, selection, Backspace, punctuation, language switching, and the floating preedit consistent across input modes.
- Add device checks for scheme mapping, candidate conversion, editing, mode switching, and offline operation.

The initial double-pinyin scheme or schemes have not yet been chosen.

## Then: customizable key size and layout

Let users adjust key dimensions and keyboard arrangement. Keep one layout model as the source for both Canvas drawing and touch hit testing.

- Design a layout editor with a clear preview and a way to restore the default layout.
- Persist custom geometry and apply it to the real IME keyboard.
- Verify hit targets continue to match the visible keys, including special keys and the bottom row.

The layout-editor interaction and whether custom layouts need separate portrait and landscape profiles remain open.

## Later: grow the shared toolbar

Add future keyboard tools in the existing top-bar region shared with candidates. Keep composition text in its separate floating popup; showing tools or candidates must not move or resize the keys or the host app.

Specific tools and their priority have not yet been decided.

## Release readiness

Before treating builds as stable end-user releases:

- Configure and safely back up a persistent release-signing key, then verify that signed upgrades install over the preceding release.
- Choose the Aeix project license after reviewing the upstream licenses and notices. No non-commercial restriction has been requested.
- Keep the offline guarantee and Android device checks in the release validation.

The signing setup and project license remain open decisions. The v0.2.3 GitHub asset is a debug APK for testing.
