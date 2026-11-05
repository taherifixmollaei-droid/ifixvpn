# CI / Deploy (VPS فقط سرور است)

## بیلد اندروید
- روی **GitHub Actions** (`Android build`)
- تریگر: تگ `v1.4.7` یا Run workflow
- خروجی: Artifact + (اختیاری) کپی APK به VPS

## دیپلوی APK به پروداکشن
Secrets لازم:
- `VPS_SSH_KEY` — کلید خصوصی SSH کاربر ubuntu
- `VPS_HOST` — مثلاً `81.28.8.195` (اختیاری؛ پیش‌فرض همین)

Job `deploy` فقط `scp` + یک INSERT در Postgres است — **Gradle روی VPS اجرا نمی‌شود**.

## بک‌اند
- `Backend deploy` با push به `backend/**` یا manual
- rsync سورس → `npm ci` + `build` + restart systemd روی VPS

## روی VPS چه بماند؟
- nginx، postgres، ifixvpn-backend، فایل APK استاتیک
- **نیازی به Android SDK / Gradle نیست** (می‌توان پاک کرد)
