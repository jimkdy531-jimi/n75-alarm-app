#!/usr/bin/env bash
# 빌드된 APK 를 GitHub Release(v1.0.0)에 올린다.
set -euo pipefail
TAG="v1.0.0"
: "${GH_TOKEN:?GH_TOKEN missing}"

if gh release view "$TAG" > /dev/null 2>&1; then
  echo "release $TAG already exists"
else
  gh release create "$TAG" --title "N75 알람 $TAG" --notes-file RELEASE_NOTES.md
fi
gh release upload "$TAG" out/N75-Alarm-v1.0.0.apk --clobber
gh release view "$TAG" --json assets --jq '.assets[] | "\(.name) \(.size)"'
