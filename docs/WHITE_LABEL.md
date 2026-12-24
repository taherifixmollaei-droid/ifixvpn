# بیلد اختصاصی مشتری (White-label)

همان سورس، اپ متفاوت برای هر مشتری — **بدون تغییر کد**، فقط با یک فایل پیکربندی و یک دستور.

```bash
./scripts/build-customer.sh acme apk
```

نتیجه: `dist/ACME VPN-1.0.0-*.apk` با package id یکتای `com.ifixvpn.android.acme`، نام، آیکون، اسپلش و پالت اختصاصی همان مشتری.

## معماری برند

همه‌ی اجزای برند از **یک منبع** تغذیه می‌شوند و در زمان بیلد تزریق می‌شوند:

```
customers/<id>.json
   │  scripts/build-customer.sh (تفکیک JSON → brand.properties)
   ▼
ifix.brandFile ──► app/build.gradle.kts
   │                    │
   │                    ├─ resValue  → رنگ پنجره/اسپلش/پس‌زمینه‌ی آیکون (themes.xml)
   │                    ├─ BuildConfig.BRAND_* → پالت Compose (ui/Theme.kt)
   │                    ├─ generateBrandRes   → آیکون لانچر و اسپلش از قالب‌های
   │                    │   android/brand-templates/drawable/*.xml
   │                    └─ generateBrandIcons  → PNG های legacy (اندروید ۷) از
   │                        android/brand-templates/BrandIcons.java (Java2D)
   ▼
   خروجی: اپ کاملاً اختصاصی، بدون هیچ فایل tracked تغییر‌یافته
```

اولویت مقادیر (اولین مقدار غیرخالی برنده است):

1. `-Pifix.brand.<کلید>` (override لحظه‌ای در CI)
2. `ifix.brandFile` (فایل properties که build-customer.sh می‌سازد)
3. پیش‌فرض = برند رسمی IFIXVPN (پالت الف در docs/BRAND.md)

## پارامترها

| پارامتر | پیش‌فرض | کاربرد |
|---|---|---|
| `API_BASE` | — (اجباری) | آدرس بک‌اند، مثل `https://mobile.kanganifix.com/api/v1/` |
| `CERT_PIN` | خالی | پین گواهی سرور (اختیاری، برای امنیت بیشتر) |
| `APP_NAME` | `IFIXVPN` | نام نمایشی اپ در لانچر، نوتیفیکیشن و نام سشن VPN |
| `APP_ID_SUFFIX` | خالی | پسوند package id مثل `.acme` برای نصب موازی |
| `VERSION_NAME` / `VERSION_CODE` | از `android/gradle.properties` | نسخه |

## پالت برند (۱۹ کلید)

در `customers/<id>.json` زیر `brand`:

| کلید | توضیح |
|---|---|
| `iconBg` | پس‌زمینه‌ی آیکون لانچر |
| `gradientTop` / `gradientBottom` | گرادیان مارک (سپر) در آیکون لانچر، اسپلش و آیکون نوتیفیکیشن‌دار |
| `dark.bg, dark.surface, dark.surface2, dark.line, dark.text, dark.muted, dark.primary, dark.onPrimary` | ۸ رنگ تم تیره |
| `light.*` (همان کلیدها) | ۸ رنگ تم روشن |

قواعد (مطابق docs/BRAND.md):

- همه‌ی رنگ‌ها `#RRGGBB`؛ مقدار نامعتبر = خطای بیلد با پیام روشن.
- سبز / قرمز / کهربایی white-label نمی‌شوند: معنای «متصل / خطا / هشدار» در همه‌ی برندها ثابت است.
- رنگ اصلی هرگز سبز یا قرمز نباشد.
- حذف هر کلید = استفاده از مقدار پیش‌فرض IFIXVPN.

پالت‌های آماده‌ی جایگزین (بنفش، کهربایی) در docs/BRAND.md آمده‌اند.

## آیکون‌ها و اسپلش

- **اندروید ۸+ (adaptive icon):** از قالب `android/brand-templates/drawable/ic_launcher_foreground.xml` با گرادیان مشتری رندر می‌شود؛ monochrome و آیکون نوتیفیکیشن (`ic_launcher_monochrome.xml`، `ic_stat_vpn.xml`) بدون رنگ برند ثابت‌اند.
- **اندروید ۷ (legacy PNG):** `BrandIcons.java` همان مارک را با Java2D در پنج چگالی (۴۸ تا ۱۹۲px) رندر می‌کند — خروجی در `build/generated/brandRes/` قرار می‌گیرد و در مخزن track نمی‌شود.
- **اسپلش:** قالب `ic_splash_logo.xml` + پس‌زمینه = `dark.bg` (تم `Theme.Ifix.Splash`).
- **مارک کاملاً سفارشی (لوگوی طراح‌شده):** فقط دو قالب XML را با همان نام فایل عوض کنید؛ هندسه‌ی وکتور را رعایت کنید (foreground در نمای ۱۰۸×۱۰۸، محتوای مارک داخل دایره‌ی امن ۶۶dp). برای PNG های legacy هم `BrandIcons.java` را هم‌زمان مطابق مارک جدید تغییر دهید یا آن‌ها را دستی در `res/mipmap-*/` بگذارید.

> **نکته‌ی IDE:** آیکون‌ها و اسپلش در بیلد تولید می‌شوند؛ قبل از اولین بیلد، Android Studio ارجاع‌های آن‌ها را «ناموجود» نشان می‌دهد — بعد از یک بار `./gradlew assembleDebug` (یا `generateBrandRes`) همه‌چیز حل می‌شود.

## بیلد مستقیم بدون فایل مشتری

برای override ساده بدون JSON (همان سازوکار قبلی):

```bash
API_BASE=https://mobile.kanganifix.com/api/v1/ \
APP_NAME="ACME VPN" APP_ID_SUFFIX=".acme" \
VERSION_NAME=1.0.0 VERSION_CODE=1 \
./scripts/build-apk.sh both
```

و برای فقط تغییر پالت از طریق Gradle:

```bash
./gradlew assembleRelease \
  -Pifix.apiBase=https://acme.example.com/api/v1/ \
  -Pifix.appName="ACME VPN" -Pifix.appIdSuffix=.acme \
  -Pifix.brand.dark.primary=#9A8DFF -Pifix.brand.gradient.top=#9A8DFF -Pifix.brand.gradient.bottom=#6A58F0
```

CI (workflow «Android build») بدون هیچ تغییری مثل قبل کار می‌کند — برند پیش‌فرض همان IFIXVPN است. برای بیلد مشتری در CI، فایل `customers/<id>.json` را در ورک‌فلو dispatch کنید و `scripts/build-customer.sh <id>` را صدا بزنید.

## چک‌لیست انتشار برای مشتری جدید

1. `customers/<id>.json` را بسازید (از `customers/example.json` کپی کنید) — اسکما در `customers/README.md`.
2. `API_BASE` (و در صورت امکان `CERT_PIN`) سرور همان مشتری را بدهید.
3. keystore مخصوص همان مشتری بسازید و پشتیبان بگیرید — همه‌ی آپدیت‌های بعدی باید با همان کلید امضا شوند وگرنه کاربر نمی‌تواند آپدیت کند.
4. `./scripts/build-customer.sh <id> apk` را اجرا کنید و خروجی را نصب و بررسی کنید (آیکون، اسپلش، رنگ‌ها، نام اپ).
5. نسخه‌ی جدید را در پنل مدیریت (تب «نسخه‌ها») ثبت کنید تا اپ بنر آپدیت را نشان دهد.
6. `VERSION_CODE` را فقط بالا ببرید، نه پایین.

> برای بیلد رسمی IFIXVPN هیچ‌کدام از این پارامترها لازم نیست؛ همان `API_BASE` و نسخه کافی است (برند پیش‌فرض از `customers/ifix.json` پیروی می‌کند).
