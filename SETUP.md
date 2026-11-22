# راهنمای کامل راه‌اندازی IFIXVPN

این سند برای کسی است که **سورس پروژه** را گرفته و می‌خواهد از صفر (یا روی سرور خودش) سیستم را بالا بیاورد.

---

## پیش‌نیازها

| مورد | حداقل |
|------|--------|
| سرور | Ubuntu 22.04 یا 24.04، یک دامنه با DNS به IP سرور |
| RAM | حداقل ۲ گیگ (۴ گیگ بهتر) |
| Node.js | نسخه ۲۰ یا ۲۲ |
| PostgreSQL | ۱۴+ |
| برای بیلد اپ | JDK 17، Android SDK (یا GitHub Actions) |

---

## ساختار پروژه

```
ifixvpn/
├── android/          # اپ اندروید (Kotlin + Compose + Xray)
├── backend/          # API + پنل ادمین + استور استاتیک
├── store/            # نسخهٔ جدا برای دیپلوی روی Vercel
├── deploy/           # install.sh، nginx، docker، backup
├── scripts/          # build-apk، smoke test
├── docs/             # API و معماری
└── .github/workflows # CI بیلد
```

---

## مرحله ۱ — کلون / استخراج سورس

**از GitHub:**
```bash
git clone https://github.com/taherifixmollaei-droid/ifixvpn.git
cd ifixvpn
```

**از فایل tar.gz (Drive):**
```bash
tar -xzf ifixvpn-full-source.tar.gz
cd ifixvpn
```

---

## مرحله ۲ — نصب سریع سرور (پیشنهادی)

اگر دامنه آماده است (مثلاً `api.example.com`):

```bash
sudo DOMAIN=api.example.com EMAIL=you@example.com ./deploy/install.sh
```

این اسکریپت معمولاً این کارها را می‌کند:
- نصب Node، PostgreSQL، Nginx
- ساخت دیتابیس و یوزر
- دریافت SSL (Let's Encrypt)
- سرویس `ifixvpn-backend`
- باز کردن پورت‌های لازم

بعد از نصب:
- پنل: `https://دامنه/admin/`
- API: `https://دامنه/api/v1/`
- رمز ادمین اول: اغلب در `/root/ifixvpn-admin-password.txt`

> رمز را عوض کنید و فایل را پاک کنید.

---

## مرحله ۳ — نصب دستی بک‌اند (اگر install.sh ندارید)

```bash
# وابستگی‌های سیستم
sudo apt update
sudo apt install -y postgresql postgresql-contrib nginx curl

# Node 22 (مثال با NodeSource یا nvm)
curl -fsSL https://deb.nodesource.com/setup_22.x | sudo -E bash -
sudo apt install -y nodejs

# دیتابیس
sudo -u postgres psql -c "CREATE USER ifixvpn WITH PASSWORD 'یک_رمز_قوی';"
sudo -u postgres psql -c "CREATE DATABASE ifixvpn OWNER ifixvpn;"

cd backend
cp .env.example .env
nano .env
```

نمونه `.env`:

```env
PORT=8080
HOST=127.0.0.1
DATABASE_URL=postgres://ifixvpn:یک_رمز_قوی@127.0.0.1:5432/ifixvpn
JWT_SECRET=یک_رشته_تصادفی_حداقل_۳۲_کاراکتر
PUBLIC_URL=https://api.example.com
SUB_REFRESH_MINUTES=30
LOG_LEVEL=info
```

```bash
npm install
npm run build
# مایگریشن‌ها معمولاً با استارت سرور اجرا می‌شوند
node dist/server.js
```

ساخت ادمین:

```bash
npm run create-admin -- --username admin --password 'رمز_قوی_شما'
```

سرویس systemd نمونه:

```ini
# /etc/systemd/system/ifixvpn-backend.service
[Unit]
Description=IFIXVPN backend
After=network.target postgresql.service

[Service]
User=ifixvpn
WorkingDirectory=/opt/ifixvpn/backend
EnvironmentFile=/opt/ifixvpn/backend/.env
ExecStart=/usr/bin/node dist/server.js
Restart=always

[Install]
WantedBy=multi-user.target
```

Nginx باید `/api/` و `/admin/` را به `127.0.0.1:8080` پروکسی کند و استاتیک استور را سرو کند.

---

## مرحله ۴ — پنل ادمین

1. برو به `https://دامنه/admin/`
2. ورود با یوزر/رمز ادمین
3. **اگر ۲FA اجباری است:** یک‌بار Authenticator را با secret اسکن کن، بعد با کد ۶ رقمی وارد شو
4. کارها:
   - **لایسنس:** ساخت کد اشتراک (مدت، تعداد دستگاه)
   - **سرورها:** چسباندن لینک‌های `vless://` / `vmess://` / `trojan://` / `ss://`
   - **ساب:** آدرس subscription برای همگام‌سازی دوره‌ای
   - **پلن‌ها / سفارش‌ها:** فروشگاه
   - **نسخه‌ها:** لینک دانلود APK جدید

بدون حداقل یک لایسنس و یک سرور فعال، اپ عملاً قابل‌استفاده نیست.

---

## مرحله ۵ — بیلد اپ اندروید

آدرس API هنگام بیلد داخل اپ hardcode می‌شود.

```bash
# از ریشهٔ پروژه
API_BASE=https://api.example.com/api/v1/ \
VERSION_NAME=1.0.0 \
VERSION_CODE=1 \
./scripts/build-apk.sh both
```

یا با Android Studio:
- `android/local.properties` → مسیر SDK
- در `gradle.properties` یا پارامتر بیلد: `ifix.apiBase=https://api.example.com/api/v1/`
- `applicationId`: `com.ifixvpn.android`

خروجی APK را در پنل، بخش **نسخه‌ها** ثبت کنید تا آپدیت اجباری/اختیاری کار کند.

**امضا:** برای آپدیت روی نصب‌های قبلی باید همان keystore قبلی باشد.

---

## مرحله ۶ — فروشگاه (Store)

- روی همان دامنه بک‌اند: معمولاً مسیر استاتیک `backend/public/store`
- یا فولدر `store/` روی **Vercel** با دامنهٔ جدا (مثل `shop.example.com`)

در Vercel:
1. پروژه را از فولدر `store` ایمپورت کن
2. دامنه را وصل کن
3. CORS سمت API باید origin فروشگاه را مجاز کند

در پنل: شماره کارت، پشتیبانی، پلن‌ها را پر کنید.

---

## مرحله ۷ — تست دود (Smoke)

```bash
BASE=https://api.example.com \
ADMIN_USER=admin \
ADMIN_PASS='...' \
./scripts/smoke.sh
```

دستی:
1. ساخت لایسنس در ادمین
2. نصب APK → وارد کردن لایسنس
3. انتخاب سرور → اتصال VPN
4. باز کردن چند سایت و چک پینگ

---

## مرحله ۸ — بکاپ

حداقل روزانه:

```bash
# دیتابیس
pg_dump "$DATABASE_URL" -Fc -f backup_$(date +%F).dump

# env و nginx
tar -czf config_$(date +%F).tar.gz /opt/ifixvpn/backend/.env /etc/nginx
```

کد را همیشه با **Git** نگه دارید؛ دیتابیس و `.env` را جدا بکاپ بگیرید (داخل گیت نگذارید).

---

## عیب‌یابی سریع

| مشکل | بررسی |
|------|--------|
| اپ به API وصل نمی‌شود | `API_BASE`، SSL، فایروال، CORS |
| «لایسنس نامعتبر» | وضعیت لایسنس در پنل، سقف دستگاه، انقضا |
| سرور در لیست نیست | `active=true`، ساب همگام شده؟ |
| VPN وصل نمی‌شود | لینک کانفیگ، پورت سرور نود، لاگ Xray |
| ورود ادمین ۲FA | ساعت گوشی درست باشد؛ secret را دوباره setup کنید |
| ۵۰۲ از Nginx | `systemctl status ifixvpn-backend` |

لاگ بک‌اند:
```bash
journalctl -u ifixvpn-backend -f
```

---

## امنیت (حتماً بخوان)

- `JWT_SECRET` را تصادفی و طولانی بگذار؛ بعد از عوض کردن، همه باید دوباره لایسنس activate کنند
- `.env` و کلید SSH را commit نکن
- ۲FA ادمین را روشن نگه دار
- پورت PostgreSQL را به اینترنت باز نکن
- از رمز ادمین ضعیف استفاده نکن

---

## لینک‌های مفید داخل ریپو

- `docs/API.md` — قرارداد API
- `docs/ARCHITECTURE.md` — معماری
- `backend/.env.example` — نمونه متغیرها
- `deploy/` — نصب و بکاپ

---

## خلاصه مسیر ۲۰ دقیقه‌ای

1. دامنه → IP  
2. `./deploy/install.sh`  
3. ورود `/admin` → لایسنس + چند کانفیگ  
4. بیلد APK با `API_BASE` درست  
5. نصب روی گوشی → فعال‌سازی → اتصال  

موفق باشی.
