#!/usr/bin/env bash
# Build the IFIXVPN Android app on Ubuntu 22.04/24.04 (also works on any Linux with apt).
#
#   API_BASE=https://api.example.com/api/v1/ ./scripts/build-apk.sh [apk|aab|both]
#
# Optional env: VERSION_NAME (1.0.0)  VERSION_CODE (1)  CERT_PIN (sha256/base64 of server public key)
#               APP_NAME (launcher label; default IFIXVPN)  APP_ID_SUFFIX (dotted suffix for a
#               dedicated package id, e.g. ".acme" — installs side by side with other builds)
#               ANDROID_HOME (default ~/android-sdk)  GRADLE_VERSION (8.7)  LIBV2RAY_URL
# Output: ./dist/<APP_NAME>-<version>-*.apk (and .aab)
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANDROID_DIR="$ROOT/android"
TARGET="${1:-apk}"
VERSION_NAME="${VERSION_NAME:-1.0.0}"
VERSION_CODE="${VERSION_CODE:-1}"
APP_NAME="${APP_NAME:-}"
APP_ID_SUFFIX="${APP_ID_SUFFIX:-}"
GRADLE_VERSION="${GRADLE_VERSION:-8.7}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
LIBV2RAY_URL="${LIBV2RAY_URL:-https://github.com/2dust/AndroidLibXrayLite/releases/latest/download/libv2ray.aar}"

: "${API_BASE:?set API_BASE=https://<your-domain>/api/v1/}"
case "$API_BASE" in
  https://*/api/v1/) ;;
  *) echo "API_BASE must look like https://<your-domain>/api/v1/ (https only, trailing slash)"; exit 1 ;;
esac
case "$TARGET" in apk|aab|both) ;; *) echo "usage: $0 [apk|aab|both]"; exit 1 ;; esac

need() { command -v "$1" >/dev/null 2>&1; }
SUDO=""; [ "$(id -u)" -eq 0 ] || SUDO="sudo"

echo "==> system packages"
if ! need java || ! need unzip || ! need curl || ! java -version 2>&1 | grep -q '"17\.'; then
  $SUDO apt-get update -y
  $SUDO apt-get install -y openjdk-17-jdk-headless unzip curl ca-certificates
fi
export JAVA_HOME="${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}" 

echo "==> Android SDK ($ANDROID_HOME)"
if [ ! -x "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" ]; then
  mkdir -p "$ANDROID_HOME/cmdline-tools"
  tmp="$(mktemp -d)"
  curl -fL --retry 3 -o "$tmp/cmdtools.zip" https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip
  unzip -q "$tmp/cmdtools.zip" -d "$tmp"
  rm -rf "$ANDROID_HOME/cmdline-tools/latest"
  mv "$tmp/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
  rm -rf "$tmp"
fi
SDKM="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
yes | "$SDKM" --licenses >/dev/null 2>&1 || true
"$SDKM" "platforms;android-34" "build-tools;34.0.0" >/dev/null

echo "==> Xray core (libv2ray.aar)"
AAR="$ANDROID_DIR/app/libs/libv2ray.aar"
mkdir -p "$ANDROID_DIR/app/libs"
if [ ! -s "$AAR" ]; then
  curl -fL --retry 3 -o "$AAR" "$LIBV2RAY_URL"
fi
unzip -tq "$AAR" >/dev/null || { echo "libv2ray.aar is corrupt; delete $AAR and retry"; exit 1; }
[ "$(stat -c%s "$AAR")" -gt 1000000 ] || { echo "libv2ray.aar looks too small"; exit 1; }

echo "==> Gradle $GRADLE_VERSION"
if [ -x "$ANDROID_DIR/gradlew" ]; then
  GRADLE="$ANDROID_DIR/gradlew"
else
  GRADLE_HOME="$HOME/.gradle-dist/gradle-$GRADLE_VERSION"
  if [ ! -x "$GRADLE_HOME/bin/gradle" ]; then
    mkdir -p "$HOME/.gradle-dist"
    tmp="$(mktemp -d)"
    curl -fL --retry 3 -o "$tmp/gradle.zip" https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip
    unzip -q "$tmp/gradle.zip" -d "$HOME/.gradle-dist"
    rm -rf "$tmp"
  fi
  GRADLE="$GRADLE_HOME/bin/gradle"
fi

echo "==> signing key"
KS_PROPS="$ANDROID_DIR/keystore.properties"
if [ ! -f "$KS_PROPS" ]; then
  KS_FILE="$ANDROID_DIR/ifixvpn-release.jks"
  if [ -f "$KS_FILE" ]; then echo "found $KS_FILE but no keystore.properties - create it from keystore.properties.example"; exit 1; fi
  PASS="$(head -c 24 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 24)"
  keytool -genkeypair -v -keystore "$KS_FILE" -alias ifixvpn -keyalg RSA -keysize 4096 -validity 36500 \
    -storepass "$PASS" -keypass "$PASS" -dname "CN=IFIX MOBILE, O=IFIX MOBILE, C=IR" >/dev/null 2>&1
  umask 077
  printf 'storeFile=ifixvpn-release.jks\nstorePassword=%s\nkeyAlias=ifixvpn\nkeyPassword=%s\n' "$PASS" "$PASS" > "$KS_PROPS"
  echo "!! A NEW signing key was created: $KS_FILE (+ keystore.properties)."
  echo "!! BACK IT UP NOW. Every future update must be signed with this exact key or users cannot update."
  echo "!! If you already have a keystore from earlier IFIXVPN builds, delete these two files and use yours instead."
fi

echo "==> build ($TARGET)"
cd "$ANDROID_DIR"
ARGS=(-Pifix.apiBase="$API_BASE" -Pifix.versionName="$VERSION_NAME" -Pifix.versionCode="$VERSION_CODE" -Pifix.certPin="${CERT_PIN:-}" -Pifix.appName="$APP_NAME" -Pifix.appIdSuffix="$APP_ID_SUFFIX" --no-daemon)
case "$TARGET" in
  apk)  "$GRADLE" "${ARGS[@]}" :app:assembleRelease ;;
  aab)  "$GRADLE" "${ARGS[@]}" :app:bundleRelease ;;
  both) "$GRADLE" "${ARGS[@]}" :app:assembleRelease :app:bundleRelease ;;
esac

echo "==> collect"
OUT="$ROOT/dist"; mkdir -p "$OUT"
OUT_PREFIX="${APP_NAME:-IFIXVPN}"
shopt -s nullglob
for f in "$ANDROID_DIR"/app/build/outputs/apk/release/*.apk; do
  cp "$f" "$OUT/$OUT_PREFIX-$VERSION_NAME-$(basename "${f%.apk}" | sed 's/^app-//').apk"
done
for f in "$ANDROID_DIR"/app/build/outputs/bundle/release/*.aab; do cp "$f" "$OUT/$OUT_PREFIX-$VERSION_NAME.aab"; done
ls -lh "$OUT"
if ls "$OUT"/*unsigned* >/dev/null 2>&1; then echo "!! unsigned APK produced: keystore.properties was not picked up"; exit 1; fi
echo "Done. Upload the APK, then register it in the admin panel (Versions tab) so users get the update prompt."
