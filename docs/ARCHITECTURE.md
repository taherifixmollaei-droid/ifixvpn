# IFIXVPN Architecture

## Components
- Android app (android/): Compose UI + libv2ray TUN VPN. License JWT in EncryptedSharedPreferences.
- Backend (backend/): Fastify + PostgreSQL. Owns licenses, devices, servers, store orders.
- Admin UI (backend/public/admin/): static panel at /admin/.
- Store (backend/public/store/ + Vercel): public plans and checkout.
- Marzban: separate control plane for Xray nodes; IFIX only stores share-links in servers table.

## License flow
1. Admin creates license or customer buys plan -> row in licenses.
2. App POST /api/v1/license/activate with key + device_id -> ifix_activate() binds device, returns device JWT.
3. App POST /api/v1/license/refresh re-validates (DB is source of truth).
4. GET /api/v1/servers requires valid device token; supports ETag / 304.

## Security notes
- Admin login: scrypt password + TOTP when totp_enabled.
- Roles: owner | support | viewer (destructive routes need owner).
- CORS allowlist only. No public license enumeration endpoint.
- Subscription URL fetch guarded by SSRF checks (netguard).

## Ops
- Sub auto-sync every SUB_REFRESH_MINUTES (default 30).
- Migrations in backend/migrations/ applied on process start.
- APK CI: GitHub Actions on tag v*.
