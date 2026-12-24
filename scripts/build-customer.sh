#!/usr/bin/env bash
# Build a white-label customer app from customers/<id>.json — docs/WHITE_LABEL.md.
#
#   ./scripts/build-customer.sh <customer-id> [apk|aab|both]
#
# Reads customers/<customer-id>.json, renders the customer palette into a brand
# properties file (ifix.brandFile) and calls scripts/build-apk.sh, which runs the
# same Gradle brand injection used for the official build (icons, splash, palette).
#
# Optional env: VERSION_NAME / VERSION_CODE (default: android/gradle.properties)
#               TARGET kept for compatibility with build-apk.sh usage.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CUST="${1:?usage: $0 <customer-id> [apk|aab|both]   (customer-id = customers/<customer-id>.json)}"
TARGET="${2:-apk}"
CFG="$ROOT/customers/$CUST.json"
[ -f "$CFG" ] || { echo "customers/$CUST.json not found — see customers/README.md"; exit 1; }
command -v python3 >/dev/null 2>&1 || { echo "python3 is required to read the customer config"; exit 1; }

# 1) Validate and flatten the customer JSON -> shell env + brand.properties
BRAND_FILE="$(mktemp /tmp/ifix-brand-XXXXXX.properties)"
trap 'rm -f "$BRAND_FILE"' EXIT
BRAND_ENV="$(python3 - "$CFG" "$BRAND_FILE" <<'PY'
import json, re, shlex, sys

cfg = json.load(open(sys.argv[1], encoding="utf-8"))
brand = cfg.get("brand") or {}

flat = {
    {"iconBg": "icon.bg", "gradientTop": "gradient.top", "gradientBottom": "gradient.bottom"}[k]: v
    for k, v in brand.items() if k in ("iconBg", "gradientTop", "gradientBottom")
}
for mode in ("dark", "light"):
    for k, v in (brand.get(mode) or {}).items():
        flat[f"{mode}.{k}"] = v

for k, v in flat.items():
    if not re.fullmatch(r"#[0-9A-Fa-f]{6}", str(v)):
        sys.exit(f"brand color {k}={v} must be #RRGGBB — see customers/README.md")

with open(sys.argv[2], "w", encoding="utf-8") as f:
    for k, v in flat.items():
        f.write(f"{k}={v}\n")

for key, name in (("appName", "IFIX_APP_NAME"), ("appIdSuffix", "IFIX_APP_ID_SUFFIX"),
                  ("apiBase", "IFIX_API_BASE"), ("certPin", "IFIX_CERT_PIN")):
    print(f"{name}=" + shlex.quote(str(cfg.get(key, ""))))
PY
)" || { echo "invalid customer config: $CFG (see error above)"; exit 1; }
eval "$BRAND_ENV"

[ -n "${IFIX_APP_NAME:-}" ] || { echo "$CFG: appName is required"; exit 1; }
[ -n "${IFIX_API_BASE:-}" ] || { echo "$CFG: apiBase is required (https://<domain>/api/v1/)"; exit 1; }

# 2) Version: explicit env wins, else android/gradle.properties
if [ -z "${VERSION_NAME:-}" ]; then
  VERSION_NAME="$(sed -n 's/^ifix.versionName=//p' "$ROOT/android/gradle.properties" | tail -n1)"
fi
if [ -z "${VERSION_CODE:-}" ]; then
  VERSION_CODE="$(sed -n 's/^ifix.versionCode=//p' "$ROOT/android/gradle.properties" | tail -n1)"
fi
VERSION_NAME="${VERSION_NAME:-1.0.0}"
VERSION_CODE="${VERSION_CODE:-1}"

echo "==> white-label customer: $CUST"
echo "    app name    : $IFIX_APP_NAME"
echo "    package id  : com.ifixvpn.android$IFIX_APP_ID_SUFFIX"
echo "    api base    : $IFIX_API_BASE"
echo "    palette     : $(grep -c . "$BRAND_FILE") colors from $CFG"
echo "    version     : $VERSION_NAME ($VERSION_CODE)"

# 3) Same builder as the official app, plus the brand file
APP_NAME="$IFIX_APP_NAME" \
APP_ID_SUFFIX="$IFIX_APP_ID_SUFFIX" \
API_BASE="$IFIX_API_BASE" \
CERT_PIN="$IFIX_CERT_PIN" \
VERSION_NAME="$VERSION_NAME" \
VERSION_CODE="$VERSION_CODE" \
BRAND_FILE="$BRAND_FILE" \
"$ROOT/scripts/build-apk.sh" "$TARGET"
