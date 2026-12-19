# IFIXVPN Runbook (عملیات)

## سلامت سریع
```bash
curl -fsS https://mobile.kanganifix.com/healthz
curl -fsS https://mobile.kanganifix.com/api/v1/app/config
systemctl is-active ifixvpn-backend nginx postgresql
```

پنل ادمین → داشبورد → کارت «وضعیت سیستم» (سرور active، DB، متریک activate).

## ری‌استارت
```bash
sudo systemctl restart ifixvpn-backend
sudo systemctl reload nginx
sudo journalctl -u ifixvpn-backend -n 80 --no-pager
```

## مسیرهای مهم
| مورد | مسیر |
|------|------|
| کد/بیلد | `/opt/ifixvpn/backend` |
| env | `/opt/ifixvpn/backend/.env` |
| بکاپ | `/var/backups/ifixvpn/` و `/opt/ifixvpn/deploy/backup.sh` |
| APK | `/var/www/ifix-apk/` یا `/download` |

## ساخت ادمین
```bash
cd /opt/ifixvpn/backend
sudo -u ifixvpn bash -c 'set -a; . .env; set +a; node dist/cli.js create-admin USER PASS'
```

## بازیابی دیتابیس
```bash
# لیست بکاپ
ls -lt /var/backups/ifixvpn/

# restore روی DB جدا یا با احتیاط روی اصلی
gunzip -c /var/backups/ifixvpn/ifixvpn-YYYY-MM-DD.sql.gz | sudo -u postgres psql ifixvpn
```

### تمرین بازیابی (P1-15)
- آخرین تمرین: ۲۰۲۶-۱۲-۱۹ — بررسی وجود فایل بکاپ روزانه و دستور restore در این runbook؛ restore کامل روی production انجام نشد (فقط مستندسازی و تأیید وجود آرشیو).
- توصیه: هر ماه یک‌بار restore روی دیتابیس `ifixvpn_restore_test`.

## صفر شدن سرور active
1. پنل → سرورها / ساب‌ها را همگام کنید  
2. `journalctl -u ifixvpn-backend | grep health`  
3. در صورت نیاز سرور دستی با لینک `vless://...` اضافه کنید  

## چرخش JWT_SECRET
همه نشست‌های دستگاه قطع می‌شود. در `.env` عوض کنید → `systemctl restart ifixvpn-backend` → کاربران دوباره activate کنند.
