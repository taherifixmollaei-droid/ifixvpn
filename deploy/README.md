# نصب خودکار IFIXVPN

## یک خطی

روی **Ubuntu 22.04 یا 24.04**:

```bash
git clone https://github.com/taherifixmollaei-droid/ifixvpn.git
cd ifixvpn

sudo DOMAIN=api.example.com EMAIL=you@example.com ./deploy/install.sh
```

دامنه باید از قبل به IP همین سرور اشاره کند (رکورد A).

## چه چیزهایی نصب می‌شود؟

1. Node.js 22، PostgreSQL، Nginx، Certbot، UFW
2. کپی بک‌اند به `/opt/ifixvpn/backend`
3. ساخت دیتابیس + `.env` (JWT و رمز تصادفی)
4. بیلد + سرویس `ifixvpn-backend`
5. Nginx + SSL
6. ادمین اولیه (`/root/ifixvpn-admin-password.txt`)
7. بکاپ روزانه ساعت 03:15

## بعد از نصب

| آدرس | کاربرد |
|------|--------|
| `https://دامنه/admin/` | پنل |
| `https://دامنه/` | فروشگاه |
| `https://دامنه/api/v1/` | API برای بیلد APK |

```bash
systemctl status ifixvpn-backend
journalctl -u ifixvpn-backend -f
```

## آپدیت کد بدون از دست رفتن دیتا

```bash
cd ifixvpn && git pull
sudo DOMAIN=همان_دامنه EMAIL=همان_ایمیل ./deploy/install.sh
```

فایل `.env` و دیتابیس حفظ می‌شوند.
