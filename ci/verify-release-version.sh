#!/usr/bin/env bash
set -euo pipefail

tag="$1"
case "$tag" in
    v[0-9]*.[0-9]*.[0-9]*) ;;
    *) echo "invalid release tag: $tag" >&2; exit 1 ;;
esac

expected="$(printf '%s' "$tag" | sed 's/^v//')"
actual="$(sed -n 's/^[[:space:]]*versionName = "\([^"]*\)".*/\1/p' app/build.gradle.kts | head -n 1)"
test -n "$actual" || { echo 'versionName not found in app/build.gradle.kts' >&2; exit 1; }
test "$actual" = "$expected" || {
    echo "release tag $tag does not match app versionName $actual" >&2
    exit 1
}

echo "release tag $tag matches app versionName $actual"
