#!/usr/bin/env bash
# IFIXVPN — نصب خودکار روی Ubuntu 22.04 / 24.04
#
# استفاده (با root):
#   DOMAIN=api.example.com EMAIL=you@example.com ./deploy/install.sh
#
# اختیاری:
#   ADMIN_USER=admin ADMIN_PASS='MyStrongPass1' DOMAIN=... EMAIL=... ./deploy/install.sh
#
set -euo pipefail

: "${DOMAIN:?DOMAIN را تنظیم کنید — مثال: DOMAIN=api.example.com}"
: "${EMAIL:?EMAIL را برای Let's Encrypt تنظیم کنید}"

APP_DIR=/opt/ifixvpn
SRC_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DB_NAME=ifixvpn
DB_USER=ifix
ADMIN_USER="${ADMIN_USER:-admin}"

if [ "$(id -u)" -ne 0 ]; then
  echo "با root اجرا کنید: sudo DOMAIN=... EMAIL=... ./deploy/install.sh"
  exit 1
fi

export DEBIAN_FRONTEND=noninteractive

echo "==> [1/8] بسته های سیستم"
apt-get update -y
apt-get install -y curl ca-certificates gnupg nginx certbot python3-certbot-nginx \
  postgresql postgresql-contrib ufw openssl rsync

NODE_MAJOR=0
if command -v node >/dev/null 2>&1; then
  NODE_MAJOR="$(node -v | sed 's/^v//' | cut -d. -f1)"
fi
if [ "${NODE_MAJOR:-0}" -lt 22 ]; then
  echo "    نصب Node.js 22..."
  curl -fsSL https://deb.nodesource.com/setup_22.x | bash -
  apt-get install -y nodejs
fi
echo "    node=$(node -v)  npm=$(npm -v)"

echo "==> [2/8] کاربر سیستم و کپی سورس"
id ifixvpn >/dev/null 2>&1 || useradd --system --home "$APP_DIR" --shell /usr/sbin/nologin ifixvpn
mkdir -p "$APP_DIR"
rsync -a --delete \
  --exclude node_modules --exclude dist --exclude .env \
  "$SRC_DIR/backend/" "$APP_DIR/backend/"

echo "==> [3/8] دیتابیس PostgreSQL"
ENV_FILE="$APP_DIR/backend/.env"
NEW_ADMIN=0
if [ -f "$ENV_FILE" ]; then
  echo "    .env موجود است — نگه داشته شد"
else
  DB_PASS="$(openssl rand -hex 24)"
  JWT_SECRET="$(openssl rand -hex 48)"
  sudo -u postgres psql -v ON_ERROR_STOP=1 <<SQL
DO \$\$ BEGIN
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = '$DB_USER') THEN
    CREATE ROLE $DB_USER LOGIN PASSWORD '$DB_PASS';
  ELSE
    ALTER ROLE $DB_USER PASSWORD '$DB_PASS';
  END IF;
END \$\$;
SQL
  sudo -u postgres psql -tAc "SELECT 1 FROM pg_database WHERE datname='$DB_NAME'" | grep -q 1 \
    || sudo -u postgres createdb -O "$DB_USER" "$DB_NAME"
  sudo -u postgres psql -d "$DB_NAME" -c "GRANT ALL ON SCHEMA public TO $DB_USER;" || true

  if [ -z "${ADMIN_PASS:-}" ]; then
    ADMIN_PASS="$(openssl rand -base64 18 | tr -d '=+/' | cut -c1-16)A9"
  fi
  cat > "$ENV_FILE" <<ENV
PORT=8080
HOST=127.0.0.1
DATABASE_URL=postgres://$DB_USER:$DB_PASS@127.0.0.1:5432/$DB_NAME
JWT_SECRET=$JWT_SECRET
DEVICE_TOKEN_TTL_HOURS=12
PUBLIC_URL=https://$DOMAIN
SUB_REFRESH_MINUTES=30
LOG_LEVEL=info
CORS_ORIGINS=
ZARINPAL_MERCHANT_ID=
ENV
  echo "$ADMIN_PASS" > /root/ifixvpn-admin-password.txt
  chmod 600 /root/ifixvpn-admin-password.txt
  NEW_ADMIN=1
fi
chmod 600 "$ENV_FILE"
chown ifixvpn:ifixvpn "$ENV_FILE" 2>/dev/null || true

echo "==> [4/8] npm install + build"
cd "$APP_DIR/backend"
npm ci --no-audit --no-fund 2>/dev/null || npm install --no-audit --no-fund
npm run build
chown -R ifixvpn:ifixvpn "$APP_DIR"

if [ "$NEW_ADMIN" = 1 ]; then
  echo "==> ساخت ادمین اولیه"
  sudo -u ifixvpn bash -c "set -a; . '$ENV_FILE'; set +a; node dist/cli.js create-admin '$ADMIN_USER' '$ADMIN_PASS'"
fi

echo "==> [5/8] systemd"
install -m 644 "$SRC_DIR/deploy/ifixvpn-backend.service" /etc/systemd/system/ifixvpn-backend.service
systemctl daemon-reload
systemctl enable --now ifixvpn-backend
systemctl restart ifixvpn-backend

echo "==> [6/8] Nginx"
sed "s/__DOMAIN__/$DOMAIN/g" "$SRC_DIR/deploy/nginx.conf" > /etc/nginx/sites-available/ifixvpn
ln -sf /etc/nginx/sites-available/ifixvpn /etc/nginx/sites-enabled/ifixvpn
rm -f /etc/nginx/sites-enabled/default
nginx -t && systemctl reload nginx

echo "==> [7/8] TLS (Let's Encrypt)"
if certbot --nginx -d "$DOMAIN" -m "$EMAIL" --agree-tos --non-interactive --redirect; then
  echo "    SSL OK"
else
  echo "!! certbot ناموفق بود. DNS را چک کنید، بعد:"
  echo "   certbot --nginx -d $DOMAIN -m $EMAIL --agree-tos --redirect"
fi

echo "==> [8/8] فایروال + بکاپ روزانه"
ufw allow OpenSSH >/dev/null || true
ufw allow "Nginx Full" >/dev/null || true
ufw --force enable >/dev/null || true

mkdir -p /opt/ifixvpn/deploy
install -m 755 "$SRC_DIR/deploy/backup.sh" /opt/ifixvpn/deploy/backup.sh
(crontab -l 2>/dev/null | grep -v ifixvpn/deploy/backup.sh; echo "15 3 * * * /opt/ifixvpn/deploy/backup.sh >> /var/log/ifixvpn-backup.log 2>&1") | crontab - || true

sleep 2
echo
if curl -fsS "http://127.0.0.1:8080/healthz"; then
  echo
  echo "============================================"
  echo "  نصب IFIXVPN تمام شد"
  echo "============================================"
  echo "  فروشگاه:     https://$DOMAIN/"
  echo "  پنل ادمین:   https://$DOMAIN/admin/"
  echo "  API برای APK: https://$DOMAIN/api/v1/"
  if [ "$NEW_ADMIN" = 1 ]; then
    echo "  کاربر ادمین: $ADMIN_USER"
    echo "  رمز: /root/ifixvpn-admin-password.txt"
  fi
  echo "  بکاپ روزانه: cron 03:15"
  echo "============================================"
else
  echo "!! سرویس بالا نیامد:"
  journalctl -u ifixvpn-backend -n 40 --no-pager || true
  exit 1
fi
