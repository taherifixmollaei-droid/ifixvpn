#!/usr/bin/env bash
# End-to-end check of a RUNNING backend (after install.sh / docker compose up). Creates and then deletes a test license.
#
#   BASE=https://api.example.com ADMIN_USER=admin ADMIN_PASS='...' ADMIN_OTP=123456 ./scripts/smoke.sh
#
# Admin 2FA is mandatory: pass the current 6-digit code from your authenticator app as ADMIN_OTP
# (or ADMIN_TOTP_SECRET=<base32 secret> to compute it, e.g. in CI).
#
# Needs at least one active server in the panel (add a real config/subscription first); nothing fake is inserted.
set -euo pipefail
: "${BASE:?set BASE=https://your-domain}"
: "${ADMIN_USER:?}"; : "${ADMIN_PASS:?}"
BASE="${BASE%/}"

json() { python3 -c 'import sys,json; d=json.load(sys.stdin); print(eval(sys.argv[1], {"d": d}))' "$1"; }
call() { # method path [json-body] [bearer]
  local m="$1" p="$2" b="${3:-}" t="${4:-}"
  curl -sS -m 20 -X "$m" "$BASE$p" -H 'content-type: application/json' ${t:+-H "authorization: Bearer $t"} ${b:+-d "$b"} -w '\n%{http_code}'
}
body() { sed '$d'; }
code() { tail -n1; }
ok=0; fail=0
check() { if [ "$2" = "$3" ]; then echo "  ok   $1"; ok=$((ok+1)); else echo "  FAIL $1 (got '$2', want '$3')"; fail=$((fail+1)); fi; }

echo "health";           r=$(curl -sS -m 10 -o /dev/null -w '%{http_code}' "$BASE/healthz"); check "GET /healthz" "$r" 200

if [ -z "${ADMIN_OTP:-}" ] && [ -n "${ADMIN_TOTP_SECRET:-}" ]; then
  ADMIN_OTP=$(python3 -c 'import sys,time,hmac,hashlib,base64,struct
s=sys.argv[1].upper(); k=base64.b32decode(s+"="*(-len(s)%8))
h=hmac.new(k,struct.pack(">Q",int(time.time())//30),hashlib.sha1).digest(); o=h[-1]&15
print("%06d"%((struct.unpack(">I",h[o:o+4])[0]&0x7fffffff)%1000000))' "$ADMIN_TOTP_SECRET")
fi
echo "admin login";      r=$(call POST /admin/api/login "{\"username\":\"$ADMIN_USER\",\"password\":\"$ADMIN_PASS\",\"otp\":\"${ADMIN_OTP:-}\"}")
check "login" "$(echo "$r" | code)" 200
if [ "$(echo "$r" | code)" != 200 ]; then
  echo "  admin login failed: $(echo "$r" | body)"
  echo "  2FA is mandatory: set ADMIN_OTP=<6-digit code> (enable 2FA in /admin/ first)."
  exit 1
fi
AT=$(echo "$r" | body | json 'd["token"]')

echo "create license";   r=$(call POST /admin/api/licenses '{"label":"smoke-test","max_devices":1,"duration_days":1}' "$AT")
check "create" "$(echo "$r" | code)" 200
LID=$(echo "$r" | body | json 'd["licenses"][0]["id"]'); KEY=$(echo "$r" | body | json 'd["licenses"][0]["key"]')

echo "activate";         r=$(call POST /api/v1/license/activate "{\"license_key\":\"$KEY\",\"device_id\":\"smoke-dev-1\",\"device_name\":\"smoke\",\"app_version\":\"0.0.0\"}")
check "activate device 1" "$(echo "$r" | code)" 200
DT=$(echo "$r" | body | json 'd["token"]')

echo "device limit";     r=$(call POST /api/v1/license/activate "{\"license_key\":\"$KEY\",\"device_id\":\"smoke-dev-2\"}")
check "second device blocked" "$(echo "$r" | code)" 403
check "error code" "$(echo "$r" | body | json 'd["code"]')" device_limit

echo "wrong key";        r=$(call POST /api/v1/license/activate '{"license_key":"AAAA-AAAA-AAAA-AAAA","device_id":"x-device"}')
check "unknown key" "$(echo "$r" | code)" 404

echo "servers";          r=$(call GET /api/v1/servers "" "$DT")
check "list with token" "$(echo "$r" | code)" 200
echo "       servers delivered: $(echo "$r" | body | json 'len(d["servers"])')"
r=$(call GET /api/v1/servers); check "list without token" "$(echo "$r" | code)" 401

echo "refresh";          r=$(call POST /api/v1/license/refresh "{}" "$DT"); check "refresh" "$(echo "$r" | code)" 200

echo "revoke license";   r=$(call PATCH "/admin/api/licenses/$LID" '{"status":"revoked"}' "$AT"); check "revoke" "$(echo "$r" | code)" 200
r=$(call POST /api/v1/license/refresh "{}" "$DT"); check "refresh after revoke" "$(echo "$r" | code)" 403
r=$(call GET /api/v1/servers "" "$DT");            check "servers after revoke" "$(echo "$r" | code)" 403

echo "store";            r=$(call GET /api/v1/store/plans); check "public plans" "$(echo "$r" | code)" 200
r=$(call GET /api/v1/app/config); check "app config" "$(echo "$r" | code)" 200
r=$(call GET /api/v1/store/orders/doesnotexist); check "unknown order" "$(echo "$r" | code)" 404

echo "cleanup";          r=$(call DELETE "/admin/api/licenses/$LID" "" "$AT"); check "delete test license" "$(echo "$r" | code)" 200

echo; echo "passed=$ok failed=$fail"; [ "$fail" -eq 0 ]
