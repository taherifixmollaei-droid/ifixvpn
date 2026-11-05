# IFIXVPN API contract (v1)

Base: `https://<your-domain>/api/v1`. All bodies JSON. Device endpoints use `Authorization: Bearer <device token>`.

## App endpoints

| Endpoint | Auth | Purpose |
|---|---|---|
| POST /license/activate | none (10/min) | `{license_key, device_id, device_name?, app_version?}` -> `{ok, token, license_expires_at, max_devices, devices_used}`. Binds the device; starts the expiry clock on first use if the license has `duration_days`. |
| POST /license/refresh | device token (an expired token up to 30 days old is accepted, the DB decides) | re-validates license + device, returns a new 12 h token |
| GET  /servers | device token | `{ok, servers:[{id,name,link}], updated_at}` (share links vless/vmess/trojan/ss). Re-checks license/device on every call. |
| GET  /app/version?v=1.0.0 | none | `{ok, update_available, version?, download_url?, notes?, mandatory?}` |
| GET  /app/config | none | `{ok, store_url, support_url}`: where the app sends people to buy/renew and get support |
| POST /app/crash | none (5/min, 32 KB) | `{app_version?, android?, device?, trace}` crash report from the app (keeps the latest 1000) |
| GET  /healthz (no prefix) | none | `{ok:true}` |

Errors: HTTP 4xx/5xx with `{ok:false, code, message}` (message is Persian).

| code | HTTP | meaning |
|---|---|---|
| invalid_license | 404 | unknown / malformed key |
| expired | 403 | license expired |
| revoked | 403 | license revoked by admin |
| device_limit | 403 | max devices reached (revoke a device in the panel to free a slot) |
| device_revoked | 403 | this device was removed from the license |
| invalid_token | 401 | token missing/forged/too old: the app re-activates silently with the saved key |
| rate_limited | 429 | too many requests |

The app wipes its local session on invalid_license / expired / revoked / device_revoked / device_limit. Connecting always performs an online refresh first; there is no offline grace.

## Admin API (`/admin/api`, panel at `/admin/`)

`POST /login {username,password}` -> admin JWT (8 h, 5 attempts/min). Everything else needs `Authorization: Bearer <admin token>`.

| Route | Purpose |
|---|---|
| GET /stats | dashboard counters |
| GET/POST /licenses, PATCH/DELETE /licenses/:id | list (search `q`, `limit`, `offset`), create (`count` up to 200, `max_devices`, `duration_days`, `label`, `note`), update (`status`, `max_devices`, `extend_days`, `expires_at`, `label`, `note`), delete |
| GET /licenses/:id/devices, PATCH/DELETE /devices/:id | list, revoke/restore (`{revoked}`), delete |
| GET/POST /servers, PATCH/DELETE /servers/:id | manual configs: POST `{links, name?}` accepts many links or a base64 body |
| GET/POST /subscriptions, POST /subscriptions/:id/refresh, DELETE /subscriptions/:id | subscription URLs (synced every `SUB_REFRESH_MINUTES`, default 30) |
| GET/POST /versions, DELETE /versions/:id | app releases for the update prompt |
| GET /logs | audit log |
| POST /password | change admin password |

Create the first admin: `node dist/cli.js create-admin <user> <password>` (install.sh does this).

## Store API (public website, same `/api/v1` prefix, no login)

| Route | Purpose |
|---|---|
| GET /store/plans | `{store:{name,support_url,methods:["card","zarinpal"]}, plans:[{id,name,description,price,duration_days,max_devices,badge}], app}` (active plans with price > 0) |
| POST /store/orders (10/min) | `{plan_id, contact, method, renew_key?}` -> `{order_id, payment}`. `payment` carries card details (card) or `pay_url` (zarinpal). `renew_key` extends that license instead of creating a new one. |
| POST /store/orders/:id/receipt | `{tracking}` card-to-card reference so the admin can match the bank statement |
| GET /store/orders/:id | status `pending|paid|rejected|expired`; `license_key` is returned only when paid. The id is an unguessable 80-bit token. |
| GET /store/zarinpal/callback | gateway return: server-side verify, then fulfil, then redirect to `/?order=<id>` |

Unpaid orders without a receipt expire after 24 h. Paying twice never issues two licenses (fulfilment is one atomic SQL function).

Admin additions (`/admin/api`): `GET/POST/PATCH/DELETE /plans`, `GET /orders?status=`, `POST /orders/:id/approve`, `POST /orders/:id/reject`, `GET/PUT /settings` (store name, support link, card number/owner/bank, payment note).

## Ops additions (`/admin/api`)

| Route | Purpose |
|---|---|
| POST /login | now also accepts `otp`; when 2FA is on and `otp` is missing the reply is 401 `otp_required`; wrong/reused code 401 `bad_otp` |
| GET /2fa, POST /2fa/setup, POST /2fa/enable `{otp}`, POST /2fa/disable `{password, otp}` | TOTP (RFC 6238, SHA-1, 6 digits, 30 s, ±1 step; each time step usable once) |
| GET /reports/sales?days=30 | totals, daily revenue (Asia/Tehran days), by plan, by method |
| GET /reports/orders.csv | all orders as CSV (formula-injection-safe) |
| GET /crashes, DELETE /crashes | crash reports from the app |

Telegram: with `TELEGRAM_BOT_TOKEN` + `TELEGRAM_CHAT_ID` set, the server sends a message when a card receipt arrives and when a gateway payment succeeds (best effort, never blocks the request).
