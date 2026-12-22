# بک‌لاگ اجرایی (اسپرینت A–E)

نگاه کنید به: RUNBOOK.md، ADR-001-traffic-quota.md، ORDER_STATE_MACHINE.md

## اسپرینت A
- [x] P1-1..P1-4 تست integration
- [x] P1-5 CI backend.yml
- [x] P1-14 RUNBOOK

## اسپرینت B
- [x] P1-6 متریک process
- [x] P1-7 GET /admin/api/ops/health
- [x] P1-8 هشدار صفر سرور
- [x] P1-9 کارت وضعیت سیستم
- [x] P1-10/11 audit

## اسپرینت C
- [x] P2-1 ADR گزینه A
- [x] P2-2a بدون وعده GB رسمی
- [x] P2-4 فیلتر healthy + fallback
- [x] P2-6 last-good (موجود)
- [x] P2-3 روز مانده در اپ (موجود)

## اسپرینت D
- [x] P2-7 ORDER_STATE_MACHINE.md
- [x] P2-8 idempotent approve
- [x] P2-12 فیلتر لایسنس
- [x] P2-13 جزئیات لایسنس
- [x] P1-15 یادداشت restore در RUNBOOK

## اسپرینت E — پایداری و امنیت اپ (v1.5.7)
- [x] E-0 رفع خطای کامپایل SettingsScreen (پارامترهای onTrafficStyle/onAnimSpeed وجود نداشتند)
- [x] E-1 محافظت از نشت IPv6: تونل دو-پشته (IPv4 + IPv6)؛ دیگر ترافیک v6 از بیرون VPN رد نمی‌شود
- [x] E-2 اتصال مجدد خودکار: پس از قطع ناگهانی، ۲ بار تلاش مجدد (۳s/۸s) روی همان سرور
- [x] E-3 جابه‌جایی خودکار (Failover): اگر سرور پاسخ نداد، انتخاب سریع‌ترین سرور دیگر از بک‌اند
- [x] E-4 اتصال هنگام روشن شدن گوشی (BootReceiver) — opt-in از تنظیمات، همراه انتظار برای شبکه و رعایت آپدیت اجباری
- [x] E-5 نوتیفیکیشن زنده: مدت اتصال + حجم مصرفی + دکمه «قطع اتصال»
- [x] E-6 جلوگیری از دو core همزمان (generation + lock) هنگام اتصال مجدد و اتصال دستی
