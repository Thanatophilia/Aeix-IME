# Engine and data provenance

The Android UI and JNI adapter in this repository are Aeix implementations. No Trime/Fcitx frontend code is included.

| Component | Pinned source | License notice |
| --- | --- | --- |
| librime 1.18.0 | https://github.com/rime/librime/tree/1c0a468e7fff2b2763400abe1e892ed66d08b00e | Upstream LICENSE |
| Full-pinyin dictionary | https://github.com/rime/rime-pinyin-simp/tree/0c6861ef7420ee780270ca6d993d18d4101049d0 | Upstream Apache-2.0 LICENSE and AUTHORS; derived from Android Pinyin IME |
| Xiaohe double-pinyin spelling and preedit mappings | Adapted from https://github.com/rime/rime-double-pinyin/tree/01a13287cbd27819be1c34fa1ddc1b3643d5001b | GPL-3.0; upstream LICENSE is staged into the APK |
| Boost 1.88.0 | https://archives.boost.io/release/1.88.0/source/ | LICENSE_1_0.txt; archive SHA-256 checked in ci/prepare-rime.sh |
| yaml-cpp, LevelDB, marisa-trie, OpenCC | Commits pinned by librime's submodules | Respective upstream license files |
| Darts clone and RapidJSON 1.1.0 | Bundled OpenCC dependency sources | Darts COPYING.md and RapidJSON license.txt; only the RapidJSON headers are compiled |
| Android NDK libc++ runtime | NDK 28.2.13676358 | NDK/toolchain NOTICE files staged during the CI build |

`ci/prepare-rime.sh` stages these notices into `app/src/main/assets/licenses/` for distribution inside the APK. Engine sources and dependencies are fetched at build time; the resulting APK includes the native engine and the full dictionary. Input does not fetch network data.

The `aeix_pinyin` schema is maintained here, with the upstream pinyin_simp dictionary. The `aeix_flypy` schema adapts the official Xiaohe double-pinyin key and preedit mappings to the same dictionary, omitting reverse-stroke lookup and external presets. `ci/prepare-rime.sh` stages its GPL-3.0 notice and applies the small patch in `native/patches/` to the pinned librime script translator so Aeix can constrain the existing syllable graph for the candidate-page pinyin rail; the patch retains the upstream BSD license and does not add an engine dependency.

## Prediction-data research (not bundled in the APK)

The sources manifest under tools/prediction pins the public [simplified Essay vocabulary](https://github.com/rime/rime-essay-simp/tree/dc06d4c96ae72ad46b29e3aa824a5d1e8f721fd0) and [Octagram simplified compact word model](https://github.com/lotem/rime-octagram-data/tree/f8ce3b534733e489a8470a7c2adf5a154e8ea069), both LGPL-3.0. The generator verifies SHA-256 values and includes their notices with generated research artifacts. The build-only Darts-clone lookup check uses its BSD-2-Clause header; the independent encoding check follows the BSD-licensed Octagram format reference. These research inputs are not added to the APK or its input engine.
