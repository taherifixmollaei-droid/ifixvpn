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
- `Backend deploy` با push به `backend/**` روی `main` یا اجرای دستی (Run workflow)
- روی Pull Request فقط بیلد و تست انجام می‌شود؛ چیزی دیپلوی نمی‌شود
- **بیلد TypeScript و تست‌ها داخل GitHub Actions** انجام می‌شوند (Node 22). روی سرور TypeScript و devDependencies لازم نیست.
- خروجی یک بسته‌ی `backend-release.tgz` است (`dist`، `migrations`، `public`، `package.json`، `package-lock.json`) که مستقیم از runner به سرور می‌رود (به سهمیه‌ی Artifacts گیت‌هاب وابسته نیست).
- بسته با `scp` به `~/ifixvpn-deploy/<commit>/` کاربر `ubuntu` می‌رود (پوشه‌ی خاصی روی سرور لازم نیست) و `deploy/remote-deploy.sh` روی سرور:
  1. `npm ci --omit=dev` را در یک پوشه‌ی موقت اجرا می‌کند
  2. نسخه‌ی فعلی را در `/opt/ifixvpn/backend.prev` نگه می‌دارد
  3. `dist` و `node_modules` را دقیقاً جایگزین می‌کند؛ `migrations` و `public` را به‌روز می‌کند بدون حذف فایل‌های مخصوص سرور؛ **`.env` دست نمی‌خورد**
  4. سرویس را ری‌استارت می‌کند و تا ۲۰ ثانیه `/healthz` را چک می‌کند
  5. اگر سالم نبود، **خودکار نسخه‌ی قبلی را برمی‌گرداند** و workflow قرمز می‌شود
- فقط سه بسته‌ی آخر در `~/ifixvpn-deploy` نگه داشته می‌شوند.
- دو دیپلوی هم‌زمان اجرا نمی‌شوند (`concurrency`).

پیش‌نیاز سرور: `node` (۲۰ یا بالاتر)، `npm`، `rsync`، `curl` و `sudo` بدون رمز برای کاربر `ubuntu` (همان چیزی که قبلاً هم لازم بود).

دیپلوی دستی همان بسته روی سرور:
```bash
bash remote-deploy.sh backend-release.tgz
```

## روی VPS چه بماند؟
- nginx، postgres، ifixvpn-backend، فایل APK استاتیک
- **نیازی به Android SDK / Gradle نیست** (می‌توان پاک کرد)
