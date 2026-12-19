# Changelog

## 0.8.26

Development baseline for the next Aeix IME release.

### Changes since v0.8.25

- Added prediction model management: the launcher's “联想模型管理” screen lists the built-in model, installed packs, and online packs from the `model-packs` release manifest; packs download over HTTPS on user request, import from local `.aixmodel` files through the system document picker, switch the active model, and delete installed packs.
- Model packs are verified by SHA-256 and size for the archive and every file, then validated as AIXPRED1 indexes before atomic installation in app-private storage; the built-in model remains the fallback.
- Added the INTERNET permission for user-initiated model list and pack downloads; keyboard input, local import, and all other features remain offline.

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
