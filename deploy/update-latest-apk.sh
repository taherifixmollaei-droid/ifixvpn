#!/usr/bin/env bash
# Keeps /var/www/ifix-apk/latest.apk and latest-arm64.apk pointing at the newest
# universal/arm64 APK. Installed as /usr/local/bin/ifix-update-latest-apk by
# deploy scripts; also called by the Android CI deploy job after each release.
set -euo pipefail
DIR="${1:-/var/www/ifix-apk}"
cd "$DIR"
U="$(ls -1t IFIXVPN-*-universal-release.apk 2>/dev/null | head -1 || true)"
[ -n "$U" ] || { echo "ifix-update-latest-apk: no universal apk in $DIR"; exit 1; }
ln -sfn "$U" latest.apk
A="$(ls -1t IFIXVPN-*-arm64-v8a-release.apk 2>/dev/null | head -1 || true)"
if [ -n "$A" ]; then ln -sfn "$A" latest-arm64.apk; else rm -f latest-arm64.apk; fi
echo "ifix-update-latest-apk: latest.apk -> $U"
