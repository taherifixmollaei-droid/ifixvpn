#!/usr/bin/env bash
# Runs ON THE SERVER. Installs a backend release bundle built by GitHub Actions
# (.github/workflows/backend-deploy.yml) into APP_DIR and restarts the service.
# Rolls back to the previous release if the health check fails.
#
#   bash remote-deploy.sh /path/to/backend-release.tgz
#
# The bundle contains: dist/ migrations/ public/ package.json package-lock.json
# .env on the server is never touched. TypeScript is NOT needed on the server.
set -euo pipefail

BUNDLE="${1:?usage: remote-deploy.sh <backend-release.tgz>}"
APP_DIR="${APP_DIR:-/opt/ifixvpn/backend}"
SERVICE="${SERVICE:-ifixvpn-backend}"
APP_USER="${APP_USER:-ifixvpn}"
HEALTH_URL="${HEALTH_URL:-http://127.0.0.1:8080/healthz}"
SUDO="${SUDO-sudo}"
# runtime-only parts we replace; anything else in APP_DIR (.env, extra files) is left alone
PARTS=(dist migrations public node_modules package.json package-lock.json)

log() { echo "==> $*"; }

command -v node >/dev/null || { echo "node is not installed on the server"; exit 1; }
NODE_MAJOR="$(node -v | sed 's/^v//' | cut -d. -f1)"
[ "$NODE_MAJOR" -ge 20 ] || { echo "node $(node -v) is too old, need 20+"; exit 1; }
[ -d "$APP_DIR" ] || { echo "$APP_DIR does not exist — run deploy/install.sh first"; exit 1; }
$SUDO test -f "$APP_DIR/.env" || { echo "$APP_DIR/.env is missing"; exit 1; }

# 1. unpack + install production dependencies in a staging dir the SSH user owns
STAGE="$(mktemp -d "${TMPDIR:-/tmp}/ifixvpn-release.XXXXXX")"
trap 'rm -rf "$STAGE"' EXIT
tar -xzf "$BUNDLE" -C "$STAGE"
for p in dist migrations public package.json package-lock.json; do
  [ -e "$STAGE/$p" ] || { echo "bundle is missing $p"; exit 1; }
done
[ -f "$STAGE/dist/server.js" ] || { echo "bundle has no dist/server.js"; exit 1; }
log "npm ci --omit=dev (node $(node -v))"
(cd "$STAGE" && npm ci --omit=dev --no-audit --no-fund --loglevel=error)

# 2. keep the current release for rollback
PREV="$APP_DIR.prev"
log "backup current release -> $PREV"
$SUDO rm -rf "$PREV"
$SUDO mkdir -p "$PREV"
for p in "${PARTS[@]}"; do
  if $SUDO test -e "$APP_DIR/$p"; then $SUDO cp -a "$APP_DIR/$p" "$PREV/"; fi
done

swap_in() { # src-dir
  local src="$1"
  for p in "${PARTS[@]}"; do
    [ -e "$src/$p" ] || continue
    if [ "$p" = dist ] || [ "$p" = node_modules ]; then
      # build output and dependencies must match the release exactly
      $SUDO rsync -a --delete "$src/$p/" "$APP_DIR/$p/"
    elif [ -d "$src/$p" ]; then
      # public/ may hold server-only files (e.g. og.png), so nothing is deleted there
      $SUDO rsync -a "$src/$p/" "$APP_DIR/$p/"
    else
      $SUDO install -m 644 "$src/$p" "$APP_DIR/$p"
    fi
  done
  if id "$APP_USER" >/dev/null 2>&1; then
    for p in "${PARTS[@]}"; do
      if $SUDO test -e "$APP_DIR/$p"; then $SUDO chown -R "$APP_USER:$APP_USER" "$APP_DIR/$p"; fi
    done
  fi
}

healthy() {
  for _ in $(seq 1 20); do
    if curl -fsS -m 3 "$HEALTH_URL" >/dev/null 2>&1; then return 0; fi
    sleep 1
  done
  return 1
}

# 3. install the new release and restart
log "install new release into $APP_DIR"
swap_in "$STAGE"
log "restart $SERVICE"
$SUDO systemctl restart "$SERVICE"

if healthy; then
  curl -fsS "$HEALTH_URL"; echo
  echo BACKEND_DEPLOY_OK
  exit 0
fi

# 4. rollback
echo "!! health check failed — last log lines:"
$SUDO journalctl -u "$SERVICE" -n 40 --no-pager || true
log "rolling back to previous release"
swap_in "$PREV"
$SUDO systemctl restart "$SERVICE"
if healthy; then
  echo "rolled back; previous release is running"
else
  echo "!! previous release is not healthy either — check the server"
fi
exit 1
