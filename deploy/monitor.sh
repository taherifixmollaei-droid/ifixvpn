#!/usr/bin/env bash
# Health watchdog. Cron every 5 minutes:  */5 * * * * /opt/ifixvpn/deploy/monitor.sh
# Checks: API /healthz, DB reachable through the API, disk space, TLS certificate expiry, last backup age.
# Alerts go to Telegram (TELEGRAM_BOT_TOKEN / TELEGRAM_CHAT_ID from /opt/ifixvpn/backend/.env or the environment) and
# are sent once per problem (state kept in /var/tmp), plus a "recovered" message.
set -uo pipefail

ENV_FILE=${ENV_FILE:-/opt/ifixvpn/backend/.env}
[ -r "$ENV_FILE" ] && set -a && . "$ENV_FILE" && set +a
BASE=${PUBLIC_URL:-http://127.0.0.1:8080}
STATE=/var/tmp/ifixvpn-monitor.state
DISK_LIMIT=${DISK_LIMIT:-90}            # percent
CERT_DAYS=${CERT_DAYS:-14}
BACKUP_DIR=${BACKUP_DIR:-/var/backups/ifixvpn}

problems=()

curl -fsS -m 8 "$BASE/healthz" >/dev/null 2>&1 || problems+=("API پاسخ نمی‌دهد ($BASE/healthz)")
curl -fsS -m 8 "http://127.0.0.1:8080/api/v1/store/plans" >/dev/null 2>&1 || problems+=("API فروشگاه/دیتابیس خطا می‌دهد")

use=$(df --output=pcent / | tail -1 | tr -dc '0-9')
[ "${use:-0}" -ge "$DISK_LIMIT" ] && problems+=("دیسک ${use}% پر است")

case "$BASE" in https://*)
  host=${BASE#https://}; host=${host%%/*}
  end=$(echo | openssl s_client -servername "$host" -connect "$host:443" 2>/dev/null | openssl x509 -noout -enddate 2>/dev/null | cut -d= -f2)
  if [ -n "$end" ]; then
    left=$(( ( $(date -d "$end" +%s) - $(date +%s) ) / 86400 ))
    [ "$left" -lt "$CERT_DAYS" ] && problems+=("گواهی TLS تا ${left} روز دیگر منقضی می‌شود")
  fi;;
esac

if [ -d "$BACKUP_DIR" ]; then
  newest=$(find "$BACKUP_DIR" -name 'ifixvpn-*.sql.gz' -mtime -2 | head -1)
  [ -z "$newest" ] && problems+=("بک‌آپ دیتابیس بیش از ۲ روز قدیمی است")
fi

send() {
  [ -n "${TELEGRAM_BOT_TOKEN:-}" ] && [ -n "${TELEGRAM_CHAT_ID:-}" ] || { echo "$1"; return; }
  curl -fsS -m 10 "https://api.telegram.org/bot${TELEGRAM_BOT_TOKEN}/sendMessage" \
    --data-urlencode "chat_id=${TELEGRAM_CHAT_ID}" --data-urlencode "text=$1" >/dev/null 2>&1 || true
}

now=$(printf '%s\n' "${problems[@]:-}" | sed '/^$/d' | sort)
prev=$(cat "$STATE" 2>/dev/null || true)
if [ "$now" != "$prev" ]; then
  if [ -n "$now" ]; then send "🚨 IFIXVPN مشکل:
$now"; else send "✅ IFIXVPN به حالت عادی برگشت"; fi
  printf '%s' "$now" > "$STATE"
fi
