<div align="center">

<img src="docs/assets/logo.png" width="120" alt="IFIXVPN">

# IFIXVPN

**کلاینت VPN اندروید با هسته‌ی Xray، لایسنس اختصاصی و پنل مدیریت**

[![دانلود](https://img.shields.io/badge/دانلود-آخرین%20نسخه-4F8CFF?style=for-the-badge&logo=android&logoColor=white)](https://mobile.kanganifix.com/download)
[![خرید لایسنس](https://img.shields.io/badge/خرید-لایسنس-20C77A?style=for-the-badge)](https://mobile.kanganifix.com/)

![Android](https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Compose-7F52FF?logo=kotlin&logoColor=white)
![Xray](https://img.shields.io/badge/Core-Xray-0A0D14)
![Node](https://img.shields.io/badge/Backend-Node%2022%20%2B%20Fastify-339933?logo=node.js&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/DB-PostgreSQL%2016-4169E1?logo=postgresql&logoColor=white)
[![Backend CI](https://github.com/taherifixmollaei-droid/ifixvpn/actions/workflows/backend.yml/badge.svg)](https://github.com/taherifixmollaei-droid/ifixvpn/actions/workflows/backend.yml)

فارسی | [English](README.en.md)

</div>

---

## ویژگی‌ها

| | ویژگی | توضیح |
|---|---|---|
| 🔑 | ورود با لایسنس | لایسنس فقط سمت سرور اعتبارسنجی می‌شود؛ محدودیت تعداد دستگاه، تاریخ انقضا و ابطال از پنل |
| 🎁 | نسخه‌ی آزمایشی | دریافت لایسنس آزمایشی از داخل اپ، یک بار برای هر دستگاه |
| ⚡ | اتصال با یک لمس | پینگ همه‌ی سرورها و انتخاب خودکار سریع‌ترین |
| 🧠 | هسته‌ی Xray | پشتیبانی از VLESS، VMess، Trojan و Shadowsocks |
| 🛡️ | Kill Switch | جلوگیری از نشت ترافیک وقتی اتصال قطع می‌شود؛ بازسازی خودکار تونل پس از کشته شدن سرویس |
| 📱 | تونل‌زنی انتخابی | انتخاب اپ‌هایی که از VPN رد نشوند |
| ⭐ | سرورهای محبوب | علامت‌گذاری سرورها و اتصال خودکار هنگام باز کردن اپ و روشن شدن گوشی |
| 🔁 | اتصال مجدد و جابه‌جایی خودکار | تلاش مجدد با وقفه و در صورت نیاز پرش به سرور بعدیِ در دسترس |
| 🌐 | پوشش IPv6 | مسیریابی کامل IPv4 و IPv6 داخل تونل؛ بدون نشت IP |
| 🔄 | آپدیت از پنل | بنر نسخه‌ی جدید و حالت آپدیت اجباری |
| 🌙 | طراحی فارسی | رابط راست‌به‌چپ، فونت وزیرمتن، تم روشن و تیره |
| 🛒 | فروشگاه داخلی | خرید و تمدید با کارت‌به‌کارت یا زرین‌پال، صدور خودکار لایسنس |
| 🖥️ | پنل مدیریت | لایسنس، دستگاه، کانفیگ، ساب، سفارش، نسخه و لاگ؛ ورود دومرحله‌ای (TOTP) |
| 🩺 | پایش سرورها | همگام‌سازی خودکار ساب هر ۳۰ دقیقه و حذف سرورهای از کار افتاده |

---

## نحوه‌ی کار

```mermaid
graph LR
    A[کاربر کد لایسنس را وارد می‌کند] --> B[بک‌اند لایسنس و دستگاه را بررسی می‌کند]
    B -->|معتبر| C[توکن ۱۲ ساعته + لیست سرورها]
    B -->|نامعتبر یا منقضی| X[صفحه‌ی خرید و تمدید]
    C --> D[پینگ سرورها و انتخاب بهترین]
    D --> E[اتصال امن با هسته‌ی Xray]
    E --> F{لایسنس هنوز معتبر است؟}
    F -->|بله| E
    F -->|خیر| X
```

- کاربر نمی‌تواند سرور اضافه یا وارد کند؛ لیست سرورها فقط از بک‌اند می‌آید و روی گوشی ذخیره نمی‌شود.
- هیچ کلید ادمینی داخل APK نیست؛ اپ فقط با `/api/v1` صحبت می‌کند.

---

## دانلود و نصب

1. آخرین نسخه را از [صفحه‌ی دانلود](https://mobile.kanganifix.com/download) بگیرید.
2. در تنظیمات گوشی، نصب از منابع ناشناس را برای مرورگر یا فایل‌منیجر فعال کنید.
3. فایل APK را نصب کنید (اندروید ۷ یا بالاتر).
4. اپ را باز کنید و کد لایسنس را وارد کنید، یا نسخه‌ی آزمایشی را بگیرید.
5. اجازه‌ی VPN و اعلان را بدهید و دکمه‌ی اتصال را بزنید.

لایسنس ندارید؟ از [فروشگاه IFIXVPN](https://mobile.kanganifix.com/) بخرید یا تمدید کنید. مشکل دارید؟ [SUPPORT.md](SUPPORT.md) را ببینید.

---

## ساختار پروژه

```
ifixvpn/
├── android/     اپ Kotlin + Jetpack Compose، هسته‌ی Xray از libv2ray.aar
├── backend/     API با Node 22 + Fastify + PostgreSQL، پنل (/admin) و فروشگاه
├── store/       نسخه‌ی مستقل فروشگاه برای Vercel (PWA — قابل نصب روی گوشی)
├── deploy/      install.sh اوبونتو، systemd، nginx، docker-compose، بک‌آپ
├── scripts/     build-apk.sh، build-customer.sh و smoke.sh
└── docs/        راهنمای نصب، API، معماری، برند و انتشار
```

```
اپ اندروید ──HTTPS──► بک‌اند (Fastify + PostgreSQL) ◄── پنل مدیریت (/admin)
                             ▲
                     فروشگاه (/) ── زرین‌پال / کارت‌به‌کارت
```

---

## راه‌اندازی سریع

```bash
git clone https://github.com/taherifixmollaei-droid/ifixvpn.git && cd ifixvpn
sudo DOMAIN=api.example.com EMAIL=you@example.com ./deploy/install.sh
```

بیلد اپ:

```bash
API_BASE=https://api.example.com/api/v1/ VERSION_NAME=1.0.0 VERSION_CODE=1 ./scripts/build-apk.sh both
```

بیلد اختصاصی مشتری (white-label): یک فایل `customers/<id>.json` و یک دستور `./scripts/build-customer.sh <id>` — جزئیات در [docs/WHITE_LABEL.md](docs/WHITE_LABEL.md).

---

## مستندات

| سند | محتوا |
|---|---|
| [SETUP.md](SETUP.md) | راه‌اندازی کامل از صفر |
| [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) | راهنمای فنی، پنل، فروشگاه، محدودیت‌های شناخته‌شده |
| [docs/API.md](docs/API.md) | قرارداد API |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | معماری |
| [docs/CI_DEPLOY.md](docs/CI_DEPLOY.md) | بیلد و دیپلوی با GitHub Actions |
| [docs/RELEASE_CHECKLIST.md](docs/RELEASE_CHECKLIST.md) | چک‌لیست انتشار |
| [docs/BRAND.md](docs/BRAND.md) | هویت بصری و سیستم طراحی |
| [docs/WHITE_LABEL.md](docs/WHITE_LABEL.md) | بیلد اختصاصی مشتری (white-label) |
| [SUPPORT.md](SUPPORT.md) | راهنمای مشتری و پشتیبانی |
| [PRIVACY.md](PRIVACY.md) | حریم خصوصی |

---

## انتشار نسخه

با push یک تگ مثل `v1.4.8`، workflow «Android build» نسخه‌ی امضاشده را می‌سازد، روی سرور دانلود می‌گذارد و یک GitHub Release با فایل‌های APK و چک‌سام SHA-256 می‌سازد.

```bash
git tag v1.4.8 && git push origin v1.4.8
```

---

## مجوز

این نرم‌افزار اختصاصی است و همه‌ی حقوق آن محفوظ است. جزئیات در [LICENSE](LICENSE).

## قدردانی

- [Xray-core](https://github.com/XTLS/Xray-core): هسته‌ی پراکسی
- [AndroidLibXrayLite](https://github.com/2dust/AndroidLibXrayLite): کتابخانه‌ی اندروید هسته
- [Vazirmatn](https://github.com/rastikerdar/vazirmatn): فونت فارسی (SIL OFL)
- [Fastify](https://fastify.dev) و [PostgreSQL](https://www.postgresql.org)

<div align="center">
<sub>© 2026 IFIXVPN. همه‌ی حقوق محفوظ است.</sub>
</div>
