#!/usr/bin/env bash
set -euo pipefail
DIR=/var/backups/ifixvpn
mkdir -p "$DIR"
chmod 700 "$DIR"
STAMP=$(date +%F)
ENV_FILE=/opt/ifixvpn/backend/.env
if [ -f "$ENV_FILE" ] && grep -q DATABASE_URL "$ENV_FILE"; then
  set -a
  # shellcheck disable=SC1091
  source <(grep -E '^DATABASE_URL=' "$ENV_FILE")
  set +a
  pg_dump "$DATABASE_URL" | gzip > "$DIR/ifixvpn-$STAMP.sql.gz"
else
  sudo -u postgres pg_dump ifixvpn | gzip > "$DIR/ifixvpn-$STAMP.sql.gz"
fi
[ -f "$ENV_FILE" ] && install -m 600 "$ENV_FILE" "$DIR/env-$STAMP" || true
find "$DIR" -name 'ifixvpn-*.sql.gz' -mtime +14 -delete
find "$DIR" -name 'env-*' -mtime +14 -delete
echo "backup ok $STAMP"
