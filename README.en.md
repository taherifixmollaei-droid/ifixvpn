<div align="center">

<img src="docs/assets/logo.png" width="120" alt="IFIXVPN">

# IFIXVPN

**Android VPN client on the Xray core, with server-side licensing and a remote admin panel**

[![Download](https://img.shields.io/badge/Download-latest-4F8CFF?style=for-the-badge&logo=android&logoColor=white)](https://mobile.kanganifix.com/download)
[![Buy a license](https://img.shields.io/badge/Buy-license-20C77A?style=for-the-badge)](https://mobile.kanganifix.com/)

![Android](https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Compose-7F52FF?logo=kotlin&logoColor=white)
![Xray](https://img.shields.io/badge/Core-Xray-0A0D14)
![Node](https://img.shields.io/badge/Backend-Node%2022%20%2B%20Fastify-339933?logo=node.js&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/DB-PostgreSQL%2016-4169E1?logo=postgresql&logoColor=white)

[فارسی](README.md) | English

</div>

---

## Features

- **License login**: validated on the server only, with device limits, expiry and revocation from the panel
- **Free trial**: one trial license per device, claimed in the app
- **One-tap connect**: pings every server and picks the fastest
- **Xray core**: VLESS, VMess, Trojan and Shadowsocks
- **Kill switch**, **per-app split tunneling**, favorites and auto-connect on launch
- **Remote updates**: update banner and mandatory-update lock from the panel
- **Persian RTL UI**: Vazirmatn font, light and dark themes
- **Built-in store**: card-to-card or Zarinpal payments, licenses issued automatically
- **Admin panel**: licenses, devices, configs, subscriptions, orders, versions and logs, with TOTP 2FA
- **Server health**: subscriptions resync every 30 minutes, dead servers are removed

## How it works

```mermaid
graph LR
    A[User enters license key] --> B[Backend checks license and device]
    B -->|valid| C[12h token + server list]
    B -->|invalid or expired| X[Buy / renew page]
    C --> D[Ping servers, pick the best]
    D --> E[Secure tunnel via Xray]
```

Users cannot add or import servers. The server list comes only from the backend and is never stored on the device. The APK contains no admin keys.

## Project layout

| Path | Contents |
|---|---|
| `android/` | Kotlin + Jetpack Compose app, Xray core from `libv2ray.aar` |
| `backend/` | Node 22 + Fastify + PostgreSQL API, admin panel and store |
| `store/` | Standalone store for Vercel |
| `deploy/` | Ubuntu installer, systemd, nginx, docker-compose, backups |
| `scripts/` | `build-apk.sh`, `smoke.sh` |
| `docs/` | Setup, API, architecture, brand, release docs |

## Quick start

```bash
sudo DOMAIN=api.example.com EMAIL=you@example.com ./deploy/install.sh
API_BASE=https://api.example.com/api/v1/ VERSION_NAME=1.0.0 VERSION_CODE=1 ./scripts/build-apk.sh both
```

Full guide (Persian): [SETUP.md](SETUP.md).

## License

Proprietary. All rights reserved. See [LICENSE](LICENSE).

## Credits

[Xray-core](https://github.com/XTLS/Xray-core), [AndroidLibXrayLite](https://github.com/2dust/AndroidLibXrayLite), [Vazirmatn](https://github.com/rastikerdar/vazirmatn) (SIL OFL), [Fastify](https://fastify.dev), [PostgreSQL](https://www.postgresql.org).
