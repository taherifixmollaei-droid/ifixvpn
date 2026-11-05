#!/usr/bin/env bash
# Daily DB backup (cron: 0 3 * * * /opt/ifixvpn/deploy/backup.sh). Keeps 14 days.
set -euo pipefail
DIR=/var/backups/ifixvpn; mkdir -p "$DIR"; chmod 700 "$DIR"
sudo -u postgres pg_dump ifixvpn | gzip > "$DIR/ifixvpn-$(date +%F).sql.gz"
find "$DIR" -name 'ifixvpn-*.sql.gz' -mtime +14 -delete
