# راهنمای کامل راه‌اندازی IFIXVPN

این سند برای کسی است که **سورس پروژه** را گرفته و می‌خواهد سیستم را از صفر روی سرور خودش بالا بیاورد.

مسیر کوتاه: دامنه را به IP سرور وصل کنید ← `deploy/install.sh` ← ورود به پنل و فعال کردن ورود دومرحله‌ای ← ساخت لایسنس و افزودن کانفیگ ← بیلد APK.

---

## پیش‌نیازها

| مورد | حداقل |
|------|--------|
| سرور | Ubuntu 22.04 یا 24.04، با یک دامنه که DNS آن به IP سرور اشاره می‌کند |
| RAM | ۲ گیگ (۴ گیگ بهتر) |
| Node.js | **۲۲.۶ یا بالاتر** (اسکریپت نصب خودش Node 22 را نصب می‌کند) |
| PostgreSQL | ۱۴ یا بالاتر |
| گوشی ادمین | یک اپ Authenticator (Google Authenticator، Aegis و مانند آن) برای ورود دومرحله‌ای اجباری پنل |
| بیلد اپ | JDK 17 و Android SDK، یا GitHub Actions |

---

## ساختار پروژه

```
ifixvpn/
├── android/          # اپ اندروید (Kotlin + Compose + Xray)
├── backend/          # API + پنل ادمین + فروشگاه
│   └── .env.example  # نمونه‌ی متغیرهای محیطی
├── store/            # نسخه‌ی جدای فروشگاه برای Vercel
├── deploy/           # install.sh، nginx، systemd، docker، بکاپ
│   └── .env.docker.example
├── scripts/          # build-apk.sh، smoke.sh
├── docs/             # API، معماری، برند، انتشار
└── .github/workflows # CI بک‌اند و بیلد اندروید
```

---

## مرحله ۱: گرفتن سورس

```bash
git clone https://github.com/taherifixmollaei-droid/ifixvpn.git
cd ifixvpn
```

یا از فایل آرشیو:

```bash
tar -xzf ifixvpn-full-source.tar.gz
cd ifixvpn
```

---

## مرحله ۲: نصب خودکار (پیشنهادی)

```bash
sudo DOMAIN=api.example.com EMAIL=you@example.com ./deploy/install.sh
```

اختیاری: نام و رمز ادمین را خودتان بدهید (رمز حداقل ۱۰ کاراکتر):

```bash
sudo ADMIN_USER=admin ADMIN_PASS='MyStrongPass1' DOMAIN=api.example.com EMAIL=you@example.com ./deploy/install.sh
```

اسکریپت این کارها را انجام می‌دهد:

- نصب Node 22، PostgreSQL، Nginx و Certbot
- ساخت کاربر سیستمی `ifixvpn`، دیتابیس و رمزهای تصادفی
- نوشتن `/opt/ifixvpn/backend/.env` (اگر از قبل باشد دست نمی‌خورد)
- بیلد بک‌اند، ساخت ادمین اول و راه‌اندازی سرویس `ifixvpn-backend`
- گرفتن گواهی SSL از Let's Encrypt
- باز کردن پورت‌های SSH و HTTP/HTTPS در فایروال
- بکاپ روزانه‌ی ساعت ۰۳:۱۵ در `/var/backups/ifixvpn`

بعد از نصب:

- پنل: `https://دامنه/admin/`
- API: `https://دامنه/api/v1/`
- فروشگاه: `https://دامنه/`
- رمز ادمین اول (اگر خودتان نداده باشید): `/root/ifixvpn-admin-password.txt`

بعد از اولین ورود رمز را عوض کنید و این فایل را پاک کنید.

---

## مرحله ۳: نصب دستی (بدون install.sh)

### بسته‌ها

```bash
sudo apt update
sudo apt install -y postgresql postgresql-contrib nginx curl openssl
curl -fsSL https://deb.nodesource.com/setup_22.x | sudo -E bash -
sudo apt install -y nodejs
node -v   # باید v22.6 یا بالاتر باشد
```

### دیتابیس

```bash
DB_PASS="$(openssl rand -hex 24)"; echo "$DB_PASS"   # این رمز را نگه دارید
sudo -u postgres psql -c "CREATE ROLE ifixvpn LOGIN PASSWORD '$DB_PASS';"
sudo -u postgres createdb -O ifixvpn ifixvpn
```

### فایل .env

```bash
sudo useradd --system --home /opt/ifixvpn --shell /usr/sbin/nologin ifixvpn
sudo mkdir -p /opt/ifixvpn && sudo cp -r . /opt/ifixvpn/
cd /opt/ifixvpn/backend
sudo cp .env.example .env
sudo nano .env
```

حداقل این سه مقدار را عوض کنید:

| متغیر | مقدار |
|---|---|
| `DATABASE_URL` | `postgres://ifixvpn:رمز_دیتابیس@127.0.0.1:5432/ifixvpn` |
| `JWT_SECRET` | خروجی `openssl rand -hex 48` (حداقل ۳۲ کاراکتر) |
| `PUBLIC_URL` | `https://api.example.com` (بدون `/` آخر) |

توضیح بقیه‌ی متغیرها داخل خود `backend/.env.example` آمده است. اگر `JWT_SECRET` خالی یا کوتاه‌تر از ۳۲ کاراکتر باشد، سرور اصلاً بالا نمی‌آید.

### بیلد و ساخت ادمین

```bash
sudo npm ci
sudo npm run build
sudo chown -R ifixvpn:ifixvpn /opt/ifixvpn
sudo chmod 600 .env

# مایگریشن‌ها اینجا و هر بار که سرور بالا می‌آید خودکار اجرا می‌شوند
sudo -u ifixvpn node --env-file=.env dist/cli.js create-admin admin 'رمز_حداقل_۱۰_کاراکتر'
```

### سرویس systemd

فایل آماده‌ی ریپو را استفاده کنید (مسیر پیش‌فرض `/opt/ifixvpn` است):

```bash
sudo cp /opt/ifixvpn/deploy/ifixvpn-backend.service /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now ifixvpn-backend
curl -s http://127.0.0.1:8080/healthz    # باید {"ok":true} برگرداند
```

### Nginx و SSL

```bash
sudo sed "s/__DOMAIN__/api.example.com/g" /opt/ifixvpn/deploy/nginx.conf | sudo tee /etc/nginx/sites-available/ifixvpn
sudo ln -sf /etc/nginx/sites-available/ifixvpn /etc/nginx/sites-enabled/ifixvpn
sudo nginx -t && sudo systemctl reload nginx
sudo apt install -y certbot python3-certbot-nginx
sudo certbot --nginx -d api.example.com -m you@example.com --agree-tos -n
```

### بکاپ

```bash
(sudo crontab -l 2>/dev/null; echo "15 3 * * * /opt/ifixvpn/deploy/backup.sh >> /var/log/ifixvpn-backup.log 2>&1") | sudo crontab -
```

---

## مرحله ۳ (جایگزین): Docker

```bash
cd deploy
cp .env.docker.example .env
nano .env          # DB_PASSWORD، JWT_SECRET و PUBLIC_URL را پر کنید
docker compose up -d --build
docker compose exec backend node dist/cli.js create-admin admin 'رمز_حداقل_۱۰_کاراکتر'
```

بک‌اند فقط روی `127.0.0.1:8080` باز است؛ جلوی آن Nginx (فایل `deploy/nginx.conf`) یا Caddy با TLS بگذارید.

---

## مرحله ۴: اولین ورود به پنل و ورود دومرحله‌ای

ورود دومرحله‌ای (TOTP) برای همه‌ی ادمین‌ها **اجباری** است.

1. به `https://دامنه/admin/` بروید و با نام کاربری و رمز وارد شوید.
2. پنل صفحه‌ی فعال‌سازی ورود دومرحله‌ای را نشان می‌دهد. QR را با اپ Authenticator اسکن کنید.
3. کد ۶ رقمی اپ را وارد کنید تا فعال شود.
4. از این به بعد هر ورود به رمز و کد ۶ رقمی نیاز دارد.

بعد در پنل:

- **لایسنس‌ها:** ساخت کد (مدت به روز، تعداد دستگاه)
- **کانفیگ‌ها:** چسباندن لینک‌های `vless://`، `vmess://`، `trojan://` و `ss://`
- **ساب‌ها:** آدرس subscription برای همگام‌سازی هر ۳۰ دقیقه
- **پلن‌ها** و **تنظیمات فروشگاه:** قیمت، شماره کارت، لینک پشتیبانی
- **نسخه‌ها:** لینک دانلود APK جدید

تا وقتی حداقل یک لایسنس و یک سرور فعال نباشد، اپ قابل استفاده نیست.

---

## مرحله ۵: بیلد اپ اندروید

آدرس API موقع بیلد داخل اپ قرار می‌گیرد.

```bash
API_BASE=https://api.example.com/api/v1/ \
VERSION_NAME=1.0.0 \
VERSION_CODE=1 \
./scripts/build-apk.sh both
```

خروجی در `dist/` است.

با Android Studio:

- در `android/local.properties` مسیر SDK را بگذارید: `sdk.dir=/path/to/Android/Sdk`
- در `android/gradle.properties` اضافه کنید: `ifix.apiBase=https://api.example.com/api/v1/`

با GitHub Actions: راهنمای [docs/CI_DEPLOY.md](docs/CI_DEPLOY.md).

**امضا:** برای اینکه نسخه‌ی جدید روی نسخه‌ی نصب‌شده آپدیت شود، باید همان keystore قبلی را استفاده کنید. از `android/keystore.properties.example` فایل `keystore.properties` بسازید.

لینک APK را در پنل، بخش **نسخه‌ها**، ثبت کنید تا بنر آپدیت (اختیاری یا اجباری) در اپ نمایش داده شود.

---

## مرحله ۶: فروشگاه

**روی همان دامنه (پیش‌فرض):** کاری لازم نیست؛ بک‌اند فروشگاه را از `backend/public/store` روی `https://دامنه/` سرو می‌کند.

**روی Vercel با دامنه‌ی جدا** (مثلاً `shop.example.com`):

1. در `store/index.html`، قبل از خط `<script src="store.js" defer></script>` این خط را اضافه کنید:
   ```html
   <script>window.IFIX_API_BASE = "https://api.example.com/api/v1";</script>
   ```
2. پوشه‌ی `store` را در Vercel ایمپورت کنید و دامنه را وصل کنید.
3. آدرس فروشگاه را به `CORS_ORIGINS` در `.env` بک‌اند اضافه کنید و سرویس را ری‌استارت کنید:
   ```env
   CORS_ORIGINS=https://shop.example.com
   ```
   ```bash
   sudo systemctl restart ifixvpn-backend
   ```

برای پرداخت آنلاین، `ZARINPAL_MERCHANT_ID` را در `.env` بگذارید. بدون آن فقط کارت‌به‌کارت فعال است.

---

## مرحله ۷: تست دود (Smoke)

این اسکریپت روی سرور در حال اجرا یک لایسنس آزمایشی می‌سازد، کل مسیر فعال‌سازی و ابطال را تست می‌کند و در آخر لایسنس را پاک می‌کند. کد ۶ رقمی فعلی اپ Authenticator را در `ADMIN_OTP` بدهید:

```bash
BASE=https://api.example.com \
ADMIN_USER=admin \
ADMIN_PASS='...' \
ADMIN_OTP=123456 \
./scripts/smoke.sh
```

خروجی موفق با `passed=17 failed=0` تمام می‌شود. هر کد ۶ رقمی فقط یک بار قبول می‌شود؛ برای اجرای دوباره منتظر کد بعدی بمانید.

تست دستی:

1. ساخت لایسنس در پنل
2. نصب APK و وارد کردن لایسنس
3. انتخاب سرور و اتصال
4. باز کردن چند سایت

---

## تست‌ها برای توسعه‌دهنده

```bash
cd backend
npm ci
npm test                      # بیلد + تست‌های واحد (JWT، رمز، لایسنس، پارس لینک، SSRF)
npm run test:db               # ۳۷ حالت لایسنس و فروشگاه روی PostgreSQL (جدول‌ها را خالی می‌کند؛ فقط روی دیتابیس تست)
npm run test:integration      # روی سرور در حال اجرا: ورود ادمین، فعال‌سازی، refresh، لیست سرور
```

برای `test:db` متغیر `DATABASE_URL` لازم است. برای `test:integration` متغیرهای `ADMIN_USER`، `ADMIN_PASS` و `ADMIN_TOTP_SECRET` لازم است. CI همه‌ی این‌ها را با یک PostgreSQL موقت اجرا می‌کند (`.github/workflows/backend.yml`).

---

## بکاپ و بازگردانی

`deploy/backup.sh` هر شب دیتابیس و `.env` را در `/var/backups/ifixvpn` ذخیره می‌کند و نسخه‌های قدیمی‌تر از ۱۴ روز را پاک می‌کند. این پوشه را مرتب به جای دیگری (خارج از سرور) کپی کنید.

بازگردانی:

```bash
sudo systemctl stop ifixvpn-backend
sudo -u postgres dropdb ifixvpn
sudo -u postgres createdb -O ifixvpn ifixvpn
gunzip -c /var/backups/ifixvpn/ifixvpn-2026-01-01.sql.gz | sudo -u postgres psql -q -v ON_ERROR_STOP=1 -d ifixvpn > /dev/null
sudo systemctl start ifixvpn-backend
```

کد را با Git نگه دارید. دیتابیس، `.env` و keystore را جدا بکاپ بگیرید و هرگز داخل Git نگذارید.

---

## عیب‌یابی سریع

| مشکل | بررسی |
|------|--------|
| سرویس بالا نمی‌آید | `journalctl -u ifixvpn-backend -n 50`؛ معمولاً `Missing env` یا `JWT_SECRET must be at least 32 characters` |
| ۵۰۲ از Nginx | `systemctl status ifixvpn-backend` و `curl http://127.0.0.1:8080/healthz` |
| اپ به API وصل نمی‌شود | `API_BASE` موقع بیلد، SSL، فایروال |
| فروشگاه Vercel خطای شبکه می‌دهد | `window.IFIX_API_BASE` و `CORS_ORIGINS` |
| «لایسنس نامعتبر» | وضعیت لایسنس در پنل، سقف دستگاه، تاریخ انقضا |
| سرور در لیست اپ نیست | فعال بودن سرور در پنل، همگام شدن ساب |
| VPN وصل نمی‌شود | لینک کانفیگ، در دسترس بودن پورت سرور |
| کد ۶ رقمی پنل قبول نمی‌شود | ساعت گوشی و سرور دقیق باشد؛ هر کد فقط یک بار قبول می‌شود |
| smoke.sh در «admin login» خطا می‌دهد | `ADMIN_OTP` را با کد تازه بدهید |

لاگ زنده‌ی بک‌اند:

```bash
journalctl -u ifixvpn-backend -f
```

---

## امنیت

- `JWT_SECRET` را تصادفی و طولانی بگذارید. عوض کردن آن همه‌ی ادمین‌ها را خارج می‌کند و همه‌ی دستگاه‌ها باید دوباره فعال شوند.
- `.env`، keystore و کلید SSH را commit نکنید (`.gitignore` جلوی آن‌ها را می‌گیرد).
- پورت PostgreSQL را روی اینترنت باز نکنید.
- `HOST` را پشت Nginx روی `127.0.0.1` نگه دارید.
- رمز ادمین قوی بگذارید و کلید Authenticator را جای امنی بکاپ بگیرید.

---

## اسناد دیگر

- [backend/.env.example](backend/.env.example): همه‌ی متغیرهای محیطی با توضیح
- [docs/API.md](docs/API.md): قرارداد API
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md): معماری
- [docs/CI_DEPLOY.md](docs/CI_DEPLOY.md): بیلد و دیپلوی با GitHub Actions
- [deploy/README.md](deploy/README.md): جزئیات اسکریپت‌های نصب
