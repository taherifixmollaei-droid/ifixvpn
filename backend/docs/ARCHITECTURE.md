# IFIXVPN Architecture

## Components
- Backend (Fastify + Postgres): license lifecycle, device sessions, store orders, admin API
- Android app: license activation, server list, Xray TUN VPN
- Admin UI: static SPA under /admin/
- Store: static site + /api/v1/store/* (also on Vercel)
- Marzban: optional external panel; configs imported as servers rows

## License flow
1. Admin creates license or store fulfills order -> licenses row
2. App POST /api/v1/license/activate with key + device_id -> ifix_activate binds device, returns JWT
3. App uses Bearer JWT for GET /servers and POST /license/refresh
4. DB functions remain source of truth for expiry / revoke / device limit

## Security notes
- Device JWT: HS256, short TTL, refresh allowed with max age
- Admin JWT: 8h TTL; TOTP enforced when totp_enabled
- CORS allowlist only
- Subscription fetch: SSRF guard (assertPublicUrl)
- Android session: EncryptedSharedPreferences
