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
git -C "$vendor/librime" apply --unidiff-zero "$PWD/native/patches/librime-user-dictionary.patch"

boost_sha=46d9d2c06637b219270877c9e16155cbd015b6dc84349af064c088e9b5b12f7b
if [ ! -f "$vendor/boost_1_88_0/boost/version.hpp" ]; then
    curl -fL --retry 3 --retry-all-errors https://archives.boost.io/release/1.88.0/source/boost_1_88_0.tar.bz2 -o "$vendor/boost.tar.bz2"
    printf '%s  %s\n' "$boost_sha" "$vendor/boost.tar.bz2" | sha256sum -c -
    tar -xjf "$vendor/boost.tar.bz2" -C "$vendor"
    rm "$vendor/boost.tar.bz2"
fi

fetch_asset() {
    local repo="$1" revision="$2" name="$3" destination="$4" expected="$5"
    local url
    for url in "https://raw.githubusercontent.com/$repo/$revision/$name" \
               "https://api.github.com/repos/$repo/contents/$name?ref=$revision"; do
        if curl -fsSL --retry 3 --connect-timeout 15 -H 'Accept: application/vnd.github.raw+json' \
                "$url" -o "$destination.part" &&
                printf '%s  %s\n' "$expected" "$destination.part" | sha256sum -c -; then
            mv "$destination.part" "$destination"
            return 0
        fi
        echo "Failed to fetch or verify $url" >&2
    done
    rm -f "$destination.part"
    echo "::error::Could not download verified $repo/$name at $revision" >&2
    return 1
}

# Android Pinyin-derived full dictionary, Apache-2.0. Pin data as well as code.
pinyin_revision=0c6861ef7420ee780270ca6d993d18d4101049d0
fetch_asset rime/rime-pinyin-simp "$pinyin_revision" pinyin_simp.dict.yaml "$assets/rime/pinyin_simp.dict.yaml" \
    e341598343a0f0f2035bb1aafc34a7f3bb7887deeecb3f60796262aaa2983e6b
fetch_asset rime/rime-pinyin-simp "$pinyin_revision" LICENSE "$assets/licenses/pinyin-simp-LICENSE" \
    cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30
fetch_asset rime/rime-pinyin-simp "$pinyin_revision" AUTHORS "$assets/licenses/pinyin-simp-AUTHORS" \
    f4cff0fcbca4668ac449c24a53be547e162bc60cce63fdc5d5906801a452edc4

# Xiaohe double-pinyin spelling and preedit mappings, adapted to the bundled
# pinyin_simp dictionary. Keep the upstream GPL-3.0 notice in the APK.
double_pinyin_revision=01a13287cbd27819be1c34fa1ddc1b3643d5001b
fetch_asset rime/rime-double-pinyin "$double_pinyin_revision" LICENSE "$assets/licenses/rime-double-pinyin-LICENSE" \
    8ceb4b9ee5adedde47b31e975c1d90c73ad27b6b165a1dcd80c7c545eb65b903
fetch_asset rime/rime-double-pinyin "$double_pinyin_revision" AUTHORS "$assets/licenses/rime-double-pinyin-AUTHORS" \
    2054d01e692dd893d63667f2d873e7742af3df834b59a74ad1b6a22f5439647d

cp "$vendor/librime/deps/opencc/deps/darts-clone-0.32h/COPYING.md" "$assets/licenses/darts-clone-COPYING.md"
fetch_asset Tencent/rapidjson f54b0e47a08782a6131cc3d60f94d038fa6e0a51 license.txt "$assets/licenses/rapidjson-LICENSE" \
    a140e5d46fe734a1c78f1a3c3ef207871dd75648be71fdda8e309b23ab8b1f32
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
