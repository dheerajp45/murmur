#!/usr/bin/env bash
# Builds and signs murmur.apk on Linux/macOS (used by GitHub Actions).
# Requires: JDK (javac/jar), Android SDK (aapt2, d8, zipalign, apksigner, android.jar)
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$sdk" ]; then
  echo "ANDROID_HOME / ANDROID_SDK_ROOT is not set" >&2
  exit 1
fi

bt="$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)"
platform="$(ls -d "$sdk"/platforms/android-* | sort -V | tail -1)"
android_jar="$platform/android.jar"

build="$here/build"
rm -rf "$build"
mkdir -p "$build/res" "$build/gen" "$build/classes" "$build/dex"

echo "[1/6] compiling resources"
"$bt/aapt2" compile --dir "$here/res" -o "$build/res/compiled.zip"

echo "[2/6] linking resources"
"$bt/aapt2" link -o "$build/base.apk" -I "$android_jar" \
  --manifest "$here/AndroidManifest.xml" --java "$build/gen" "$build/res/compiled.zip"

echo "[3/6] compiling java"
mapfile -t sources < <(find "$here/java" "$build/gen" -name '*.java')
javac -source 8 -target 8 -Xlint:-options -classpath "$android_jar" \
  -d "$build/classes" "${sources[@]}"

echo "[4/6] dexing"
mapfile -t classes < <(find "$build/classes" -name '*.class')
"$bt/d8" --release --lib "$android_jar" --output "$build/dex" "${classes[@]}"

echo "[5/6] packaging"
cp "$build/base.apk" "$build/unsigned.apk"
(cd "$build/dex" && jar uf "$build/unsigned.apk" classes.dex)
"$bt/zipalign" -f -p 4 "$build/unsigned.apk" "$build/aligned.apk"

echo "[6/6] signing"
: "${KEYSTORE_PASSWORD:?KEYSTORE_PASSWORD is required}"
"$bt/apksigner" sign \
  --ks "$here/murmur.keystore" \
  --ks-pass "pass:$KEYSTORE_PASSWORD" \
  --key-pass "pass:${KEY_PASSWORD:-$KEYSTORE_PASSWORD}" \
  --ks-key-alias "${KEY_ALIAS:-murmur}" \
  --out "$build/murmur.apk" "$build/aligned.apk"

echo "APK ready: $build/murmur.apk"
