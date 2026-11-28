#!/usr/bin/env bash
# GitHub Actions 용 릴리스 빌드 스크립트 (v2 범용 버스 알람).
# 시크릿: N75_KEYSTORE_BASE64, N75_KEYSTORE_PASSWORD  (v1.0.0 과 같은 서명 키 → 덮어쓰기 업데이트 가능)
set -euo pipefail

APP_VERSION="2.0.1"
APK_NAME="Bus-Alarm-v${APP_VERSION}.apk"

echo "::group::keystore"
if [ -z "${N75_KEYSTORE_BASE64:-}" ]; then
  echo "::error::secret N75_KEYSTORE_BASE64 is missing"
  exit 1
fi
if [ -z "${N75_KEYSTORE_PASSWORD:-}" ]; then
  echo "::error::secret N75_KEYSTORE_PASSWORD is missing"
  exit 1
fi
KS="${RUNNER_TEMP:-/tmp}/n75-release.p12"
printf '%s' "$N75_KEYSTORE_BASE64" | base64 -d > "$KS"
chmod 600 "$KS"
export KEYSTORE_PATH="$KS"
export KEYSTORE_PASSWORD="$N75_KEYSTORE_PASSWORD"
export KEY_ALIAS="n75release"
export KEY_PASSWORD="$N75_KEYSTORE_PASSWORD"
keytool -list -keystore "$KS" -storetype PKCS12 -storepass "$KEYSTORE_PASSWORD" | head -5
echo "::endgroup::"

echo "::group::android sdk"
# 러너에 미리 설치된 Android SDK 를 쓴다 (android-actions/setup-android 의 'tools' 패키지 오류 회피).
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
if ! command -v sdkmanager > /dev/null 2>&1; then
  for d in "$ANDROID_HOME/cmdline-tools/latest/bin" "$ANDROID_HOME"/cmdline-tools/*/bin "$ANDROID_HOME/tools/bin"; do
    if [ -x "$d/sdkmanager" ]; then
      PATH="$d:$PATH"
      break
    fi
  done
  export PATH
fi
sdkmanager --version
yes | sdkmanager --licenses > /dev/null 2>&1 || true
sdkmanager "platforms;android-34" "build-tools;34.0.0" > /dev/null
echo "::endgroup::"

echo "::group::robolectric runtime (UI smoke tests)"
if [ -z "${ROBOLECTRIC_JAR_DIR:-}" ]; then
  RB_DIR="${RUNNER_TEMP:-/tmp}/robolectric-jars"
  mkdir -p "$RB_DIR"
  RB_JAR="android-all-instrumented-14-robolectric-10818077-i4.jar"
  RB_URL="https://repo1.maven.org/maven2/org/robolectric/android-all-instrumented/14-robolectric-10818077-i4/${RB_JAR}"
  if curl -fsSL -o "$RB_DIR/$RB_JAR" "$RB_URL"; then
    export ROBOLECTRIC_JAR_DIR="$RB_DIR"
    echo "robolectric jar ready: $RB_DIR/$RB_JAR"
  else
    echo "::warning::Robolectric jar download failed - UI smoke tests will be skipped"
  fi
fi
echo "::endgroup::"

echo "::group::unit tests"
cd "${GITHUB_WORKSPACE:-$(pwd)}"
echo "sdk.dir=$ANDROID_HOME" > local.properties
gradle :app:testReleaseUnitTest --no-daemon --console=plain
echo "::endgroup::"

echo "::group::gradle assembleRelease"
gradle :app:assembleRelease --no-daemon --console=plain
echo "::endgroup::"

mkdir -p out
cp app/build/outputs/apk/release/app-release.apk "out/${APK_NAME}"
ls -l out
sha256sum "out/${APK_NAME}"
