#!/usr/bin/env bash
# 빌드된 APK 를 GitHub Release(v2.0.1)에 올린다.
set -euo pipefail
TAG="v2.0.1"
APK_NAME="Bus-Alarm-v2.0.1.apk"
: "${GH_TOKEN:?GH_TOKEN missing}"

if gh release view "$TAG" > /dev/null 2>&1; then
  echo "release $TAG already exists"
else
  gh release create "$TAG" --title "버스 알람 $TAG" --notes-file RELEASE_NOTES.md
fi
gh release upload "$TAG" "out/${APK_NAME}" --clobber
gh release view "$TAG" --json assets --jq '.assets[] | "\(.name) \(.size)"'
