#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
vendor="$PWD/native/vendor"
assets="$PWD/app/src/main/assets"
mkdir -p "$vendor" "$assets/rime" "$assets/licenses"

# Official librime 1.18.0 and its pinned dependencies. No third-party JNI code.
rime_revision=1c0a468e7fff2b2763400abe1e892ed66d08b00e
if [ ! -d "$vendor/librime/.git" ]; then
    git init "$vendor/librime"
    git -C "$vendor/librime" remote add origin https://github.com/rime/librime.git
fi
git -C "$vendor/librime" fetch --depth 1 origin "$rime_revision"
git -C "$vendor/librime" checkout --force --detach "$rime_revision"
git -C "$vendor/librime" submodule update --init --depth 1 deps/leveldb deps/yaml-cpp deps/marisa-trie deps/opencc
git -C "$vendor/librime" apply --unidiff-zero "$PWD/native/patches/librime-pinyin-choice-hook.patch"
git -C "$vendor/librime" apply --unidiff-zero "$PWD/native/patches/librime-editor-privacy.patch"

boost_sha=46d9d2c06637b219270877c9e16155cbd015b6dc84349af064c088e9b5b12f7b
if [ ! -f "$vendor/boost_1_88_0/boost/version.hpp" ]; then
    curl -fL --retry 3 https://archives.boost.io/release/1.88.0/source/boost_1_88_0.tar.bz2 -o "$vendor/boost.tar.bz2"
    printf '%s  %s\n' "$boost_sha" "$vendor/boost.tar.bz2" | sha256sum -c -
    tar -xjf "$vendor/boost.tar.bz2" -C "$vendor"
    rm "$vendor/boost.tar.bz2"
fi

# Android Pinyin-derived full dictionary, Apache-2.0. Pin data as well as code.
pinyin_revision=0c6861ef7420ee780270ca6d993d18d4101049d0
for name in pinyin_simp.dict.yaml LICENSE AUTHORS; do
    destination="$assets/rime/$name"
    if [ "$name" != pinyin_simp.dict.yaml ]; then destination="$assets/licenses/pinyin-simp-$name"; fi
    curl -fL --retry 3 "https://raw.githubusercontent.com/rime/rime-pinyin-simp/$pinyin_revision/$name" -o "$destination"
done

# Xiaohe double-pinyin spelling and preedit mappings, adapted to the bundled
# pinyin_simp dictionary. Keep the upstream GPL-3.0 notice in the APK.
double_pinyin_revision=01a13287cbd27819be1c34fa1ddc1b3643d5001b
curl -fL --retry 3 "https://raw.githubusercontent.com/rime/rime-double-pinyin/$double_pinyin_revision/LICENSE" \
    -o "$assets/licenses/rime-double-pinyin-LICENSE"
curl -fL --retry 3 "https://raw.githubusercontent.com/rime/rime-double-pinyin/$double_pinyin_revision/AUTHORS" \
    -o "$assets/licenses/rime-double-pinyin-AUTHORS"

cp "$vendor/librime/deps/opencc/deps/darts-clone-0.32h/COPYING.md" "$assets/licenses/darts-clone-COPYING.md"
curl -fL --retry 3 https://raw.githubusercontent.com/Tencent/rapidjson/f54b0e47a08782a6131cc3d60f94d038fa6e0a51/license.txt -o "$assets/licenses/rapidjson-LICENSE"
# The NDK's C++ runtime ships beside the engine in the APK.
ndk_directory="${ANDROID_HOME:-}/ndk/28.2.13676358"
if [ -d "$ndk_directory" ]; then
    for notice in "$ndk_directory"/NOTICE* "$ndk_directory"/toolchains/llvm/prebuilt/linux-x86_64/NOTICE*; do
        if [ -f "$notice" ]; then cp "$notice" "$assets/licenses/android-ndk-$(basename "$notice")"; fi
    done
fi
cp "$vendor/librime/LICENSE" "$assets/licenses/librime-LICENSE"
cp "$PWD/LICENSE" "$assets/licenses/aeix-GPL-3.0-or-later.txt"
cp "$vendor/boost_1_88_0/LICENSE_1_0.txt" "$assets/licenses/boost-LICENSE"
for dependency in leveldb yaml-cpp marisa-trie opencc; do
    source="$vendor/librime/deps/$dependency"
    for license in LICENSE LICENSE.txt COPYING COPYING.md COPYING.LGPL COPYING.BSD; do
        if [ -f "$source/$license" ]; then cp "$source/$license" "$assets/licenses/$dependency-$license"; fi
    done
done
