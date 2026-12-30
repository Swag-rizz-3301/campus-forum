#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ]; then
  echo "Please set ANDROID_HOME or ANDROID_SDK_ROOT to your Android SDK path." >&2
  exit 1
fi

if ! command -v javac >/dev/null 2>&1; then
  echo "javac not found. Please install JDK 17 and put it on PATH." >&2
  exit 1
fi

PLATFORM="${ANDROID_PLATFORM:-android-34}"
JAR="$SDK/platforms/$PLATFORM/android.jar"
if [ ! -f "$JAR" ]; then
  echo "Android platform jar not found: $JAR" >&2
  exit 1
fi

if [ -n "${BUILD_TOOLS_VERSION:-}" ]; then
  BT="$SDK/build-tools/$BUILD_TOOLS_VERSION"
else
  BT="$(find "$SDK/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
fi
if [ -z "${BT:-}" ] || [ ! -x "$BT/aapt2" ]; then
  echo "Android build-tools not found under: $SDK/build-tools" >&2
  exit 1
fi

VERSION_CODE="${VERSION_CODE:-107}"
VERSION_NAME="${VERSION_NAME:-1.106-beta}"

rm -rf build
mkdir -p build/classes build/dex build/gen

"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/base.apk -I "$JAR" \
  --manifest AndroidManifest.xml --java build/gen build/res.zip \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME"

# shellcheck disable=SC2046
javac -encoding UTF-8 -source 8 -target 8 -cp "$JAR" -d build/classes \
  $(find src build/gen -name '*.java')

"$BT/d8" --lib "$JAR" --min-api 26 --output build/dex \
  $(find build/classes -name '*.class')
cp build/dex/classes.dex build/classes.dex
(cd build && zip -q base.apk classes.dex)
"$BT/zipalign" -f 4 build/base.apk build/aligned.apk

if [ -n "${KEYSTORE_PATH:-}" ]; then
  : "${KEYSTORE_PASSWORD:?KEYSTORE_PASSWORD is required when KEYSTORE_PATH is set}"
  : "${KEY_ALIAS:?KEY_ALIAS is required when KEYSTORE_PATH is set}"
  : "${KEY_PASSWORD:?KEY_PASSWORD is required when KEYSTORE_PATH is set}"
  OUT="build/campus-forum-signed.apk"
  "$BT/apksigner" sign --ks "$KEYSTORE_PATH" \
    --ks-pass "pass:$KEYSTORE_PASSWORD" \
    --ks-key-alias "$KEY_ALIAS" \
    --key-pass "pass:$KEY_PASSWORD" \
    --out "$OUT" build/aligned.apk
else
  OUT="build/campus-forum-debug.apk"
  DEBUG_KS="build/debug.keystore"
  if [ ! -f "$DEBUG_KS" ]; then
    keytool -genkeypair -v \
      -keystore "$DEBUG_KS" \
      -storepass android -keypass android \
      -alias androiddebugkey \
      -keyalg RSA -keysize 2048 -validity 10000 \
      -dname "CN=Android Debug,O=Android,C=US" >/dev/null
  fi
  "$BT/apksigner" sign --ks "$DEBUG_KS" \
    --ks-pass pass:android \
    --ks-key-alias androiddebugkey \
    --key-pass pass:android \
    --out "$OUT" build/aligned.apk
fi

"$BT/apksigner" verify --verbose "$OUT" | head -n 5
"$BT/aapt2" dump badging "$OUT" | head -n 5
ls -lh "$OUT"
