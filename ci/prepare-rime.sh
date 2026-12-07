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
git -C "$vendor/librime" checkout --detach "$rime_revision"
git -C "$vendor/librime" submodule update --init --depth 1 deps/leveldb deps/yaml-cpp deps/marisa-trie deps/opencc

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
cp "$vendor/librime/LICENSE" "$assets/licenses/librime-LICENSE"
cp "$vendor/boost_1_88_0/LICENSE_1_0.txt" "$assets/licenses/boost-LICENSE"
for dependency in leveldb yaml-cpp marisa-trie opencc; do
    source="$vendor/librime/deps/$dependency"
    for license in LICENSE LICENSE.txt COPYING COPYING.md COPYING.LGPL COPYING.BSD; do
        if [ -f "$source/$license" ]; then cp "$source/$license" "$assets/licenses/$dependency-$license"; fi
    done
done
