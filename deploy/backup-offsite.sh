#!/usr/bin/env bash
# Daily off-site bundle — unlike the previous Drive flow, this one INCLUDES a
# database dump, so a lost server no longer means lost licenses/orders.
# Output: /var/backups/ifixvpn-offsite/IFIXVPN-server-<date>.tar.gz
# Pair it with your drive-uploader (rclone, ...) in cron at 03:30.
set -euo pipefail
OUT="${1:-/var/backups/ifixvpn-offsite}"
STAMP="$(date +%F)"
APP=/opt/ifixvpn/backend
mkdir -p "$OUT"; chmod 700 "$OUT"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
if [ -f "$APP/.env" ] && grep -q '^DATABASE_URL=' "$APP/.env"; then
  set -a; source <(grep -E '^DATABASE_URL=' "$APP/.env" | head -1); set +a
  pg_dump "$DATABASE_URL" | gzip > "$TMP/db-$STAMP.sql.gz"
else
  sudo -u postgres pg_dump ifixvpn | gzip > "$TMP/db-$STAMP.sql.gz"
fi
[ -f "$APP/.env" ] && cp "$APP/.env" "$TMP/backend.env"
[ -f /etc/nginx/sites-available/ifixvpn ] && cp /etc/nginx/sites-available/ifixvpn "$TMP/nginx-ifixvpn"
[ -f /root/ifixvpn-secrets/ifixvpn-release.jks ] && \
  cp /root/ifixvpn-secrets/ifixvpn-release.jks /root/ifixvpn-secrets/keystore.properties "$TMP/"
[ -d /var/www/ifix-apk ] && cp -a /var/www/ifix-apk/. "$TMP/apk/"
tar -czf "$OUT/IFIXVPN-server-$STAMP.tar.gz" -C "$TMP" .
chmod 600 "$OUT/IFIXVPN-server-$STAMP.tar.gz"
find "$OUT" -name 'IFIXVPN-server-*.tar.gz' -mtime +14 -delete
echo "backup-offsite ok: $OUT/IFIXVPN-server-$STAMP.tar.gz"
