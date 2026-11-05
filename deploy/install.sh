#!/usr/bin/env bash
# IFIXVPN backend installer for Ubuntu 22.04/24.04. Run as root:
#   DOMAIN=api.example.com EMAIL=you@example.com ./deploy/install.sh
set -euo pipefail

: "${DOMAIN:?set DOMAIN=your.domain}"
: "${EMAIL:?set EMAIL=you@example.com for Lets Encrypt}"
APP_DIR=/opt/ifixvpn
SRC_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DB_NAME=ifixvpn; DB_USER=ifix
ADMIN_USER="${ADMIN_USER:-admin}"

[ "$(id -u)" -eq 0 ] || { echo "run as root"; exit 1; }
export DEBIAN_FRONTEND=noninteractive

echo "==> packages"
apt-get update -y
apt-get install -y curl ca-certificates gnupg nginx certbot python3-certbot-nginx postgresql ufw openssl rsync
NODE_MAJOR=0
command -v node >/dev/null && NODE_MAJOR="$(node -v | sed 's/^v//' | cut -d. -f1)"
if [ "$NODE_MAJOR" -lt 20 ]; then
  curl -fsSL https://deb.nodesource.com/setup_22.x | bash -
  apt-get install -y nodejs
fi

echo "==> system user + app dir"
id ifixvpn >/dev/null 2>&1 || useradd --system --home "$APP_DIR" --shell /usr/sbin/nologin ifixvpn
mkdir -p "$APP_DIR"
rsync -a --delete --exclude node_modules --exclude dist --exclude .env "$SRC_DIR/backend/" "$APP_DIR/backend/"

echo "==> database"
ENV_FILE="$APP_DIR/backend/.env"
if [ -f "$ENV_FILE" ]; then
  echo "    keeping existing $ENV_FILE"
else
  DB_PASS="$(openssl rand -hex 24)"; JWT_SECRET="$(openssl rand -hex 48)"
  sudo -u postgres psql -v ON_ERROR_STOP=1 <<SQL
DO \$\$ BEGIN
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = '$DB_USER') THEN CREATE ROLE $DB_USER LOGIN PASSWORD '$DB_PASS';
  ELSE ALTER ROLE $DB_USER PASSWORD '$DB_PASS'; END IF; END \$\$;
SQL
  sudo -u postgres psql -tAc "SELECT 1 FROM pg_database WHERE datname='$DB_NAME'" | grep -q 1 || sudo -u postgres createdb -O $DB_USER $DB_NAME
  cat > "$ENV_FILE" <<ENV
PORT=8080
HOST=127.0.0.1
DATABASE_URL=postgres://$DB_USER:$DB_PASS@127.0.0.1:5432/$DB_NAME
JWT_SECRET=$JWT_SECRET
DEVICE_TOKEN_TTL_HOURS=12
PUBLIC_URL=https://$DOMAIN
ZARINPAL_MERCHANT_ID=
ENV
  ADMIN_PASS="$(openssl rand -base64 18 | tr -d '=+/' | cut -c1-16)A9"
  echo "$ADMIN_PASS" > /root/ifixvpn-admin-password.txt; chmod 600 /root/ifixvpn-admin-password.txt
  NEW_ADMIN=1
fi
chmod 600 "$ENV_FILE"

echo "==> build"
cd "$APP_DIR/backend"
npm ci --no-audit --no-fund 2>/dev/null || npm install --no-audit --no-fund
npm run build
chown -R ifixvpn:ifixvpn "$APP_DIR"

if [ "${NEW_ADMIN:-0}" = 1 ]; then
  sudo -u ifixvpn bash -c "set -a; . $ENV_FILE; set +a; node dist/cli.js create-admin '$ADMIN_USER' '$ADMIN_PASS'"
fi

echo "==> systemd"
install -m 644 "$SRC_DIR/deploy/ifixvpn-backend.service" /etc/systemd/system/ifixvpn-backend.service
systemctl daemon-reload
systemctl enable --now ifixvpn-backend
systemctl restart ifixvpn-backend

echo "==> nginx"
sed "s/__DOMAIN__/$DOMAIN/g" "$SRC_DIR/deploy/nginx.conf" > /etc/nginx/sites-available/ifixvpn
ln -sf /etc/nginx/sites-available/ifixvpn /etc/nginx/sites-enabled/ifixvpn
rm -f /etc/nginx/sites-enabled/default
nginx -t && systemctl reload nginx

echo "==> TLS (Let's Encrypt)"
certbot --nginx -d "$DOMAIN" -m "$EMAIL" --agree-tos --non-interactive --redirect || echo "!! certbot failed: check that $DOMAIN points to this server, then rerun: certbot --nginx -d $DOMAIN"

echo "==> firewall"
ufw allow OpenSSH >/dev/null; ufw allow 'Nginx Full' >/dev/null; ufw --force enable >/dev/null

sleep 2
curl -fsS "http://127.0.0.1:8080/healthz" && echo
echo
echo "Done. Store: https://$DOMAIN/   Panel: https://$DOMAIN/admin/"
if [ "${NEW_ADMIN:-0}" = 1 ]; then echo "Admin user: $ADMIN_USER   password saved in /root/ifixvpn-admin-password.txt (change it in the panel, then delete the file)"; fi
echo "App API base to build into the APK: https://$DOMAIN/api/v1/"
