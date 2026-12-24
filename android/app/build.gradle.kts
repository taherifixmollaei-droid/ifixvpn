import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val ksProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

fun prop(name: String): String = (project.findProperty(name) as String?) ?: ""

/**
 * White-label brand overrides — docs/WHITE_LABEL.md.
 *
 * Resolution per key (first non-blank wins):
 *   1. -Pifix.brand.<key> Gradle property (CI-friendly one-off overrides)
 *   2. ifix.brandFile properties file (written by scripts/build-customer.sh from customers/<id>.json)
 *   3. built-in default = IFIXVPN palette A (docs/BRAND.md)
 */
val brandFileProps = Properties().apply {
    val f = prop("ifix.brandFile")
    if (f.isNotBlank()) {
        val file = if (File(f).isAbsolute) File(f) else rootProject.file(f)
        if (file.exists()) file.inputStream().use { load(it) } else throw IllegalArgumentException("ifix.brandFile not found: $f")
    }
}

fun brand(key: String, def: String): String =
    (prop("ifix.brand.$key").ifBlank { brandFileProps.getProperty(key) ?: "" }).ifBlank { def }

val appNameProp = prop("ifix.appName")

/** Single source of truth for the injected palette: BuildConfig, resValue colors and generated icons. */
val brandMap = mapOf(
    "DARK_BG" to brand("dark.bg", "#0A0D14"),
    "DARK_SURFACE" to brand("dark.surface", "#121722"),
    "DARK_SURFACE2" to brand("dark.surface2", "#181F2D"),
    "DARK_LINE" to brand("dark.line", "#232B3B"),
    "DARK_TEXT" to brand("dark.text", "#E8ECF4"),
    "DARK_MUTED" to brand("dark.muted", "#9099AD"),
    "DARK_PRIMARY" to brand("dark.primary", "#4F8CFF"),
    "DARK_ON_PRIMARY" to brand("dark.onPrimary", "#050A14"),
    "LIGHT_BG" to brand("light.bg", "#F5F7FC"),
    "LIGHT_SURFACE" to brand("light.surface", "#FFFFFF"),
    "LIGHT_SURFACE2" to brand("light.surface2", "#EEF2FA"),
    "LIGHT_LINE" to brand("light.line", "#DBE2EF"),
    "LIGHT_TEXT" to brand("light.text", "#0E1524"),
    "LIGHT_MUTED" to brand("light.muted", "#566079"),
    "LIGHT_PRIMARY" to brand("light.primary", "#2F6FE4"),
    "LIGHT_ON_PRIMARY" to brand("light.onPrimary", "#FFFFFF"),
    "GRADIENT_TOP" to brand("gradient.top", "#6FA3FF"),
    "GRADIENT_BOTTOM" to brand("gradient.bottom", "#3F7BF0"),
    "ICON_BG" to brand("icon.bg", "#0A0D14")
)
brandMap.forEach { (k, v) ->
    require(v.matches(Regex("^#[0-9A-Fa-f]{6}$"))) { "brand color $k=$v must be #RRGGBB (see docs/WHITE_LABEL.md)" }
}

// Branded assets (templates here, output into build/generated/brandRes — see tasks below).
val brandResDirString: String = layout.buildDirectory.dir("generated/brandRes").get().asFile.absolutePath
val brandTemplatesDir = File(rootProject.projectDir, "brand-templates")

android {
    namespace = "com.ifixvpn.android"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.ifixvpn.android" + prop("ifix.appIdSuffix")
        minSdk = 24
        targetSdk = 34
        versionCode = prop("ifix.versionCode").ifBlank { "1" }.toInt()
        versionName = prop("ifix.versionName").ifBlank { "1.0.0" }
        buildConfigField("String", "API_BASE", "\"${prop("ifix.apiBase")}\"")
        buildConfigField("String", "CERT_PIN", "\"${prop("ifix.certPin")}\"")
        buildConfigField("String", "APP_NAME", "\"${appNameProp.ifBlank { "IFIXVPN" }}\"")
        brandMap.forEach { (k, v) -> buildConfigField("String", "BRAND_$k", "\"$v\"") }
        // Brand colors for the window/splash themes and the adaptive-icon background.
        // These names are NOT defined statically in res/ — they only exist here (no duplicates).
        resValue("color", "ifix_bg", brandMap.getValue("DARK_BG"))
        resValue("color", "ifix_primary", brandMap.getValue("DARK_PRIMARY"))
        resValue("color", "ic_launcher_background", brandMap.getValue("ICON_BG"))
        resValue("string", "app_name", appNameProp.ifBlank { "IFIXVPN" })
    }

    signingConfigs {
        if (ksProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = rootProject.file(ksProps.getProperty("storeFile"))
                storePassword = ksProps.getProperty("storePassword")
                keyAlias = ksProps.getProperty("keyAlias")
                keyPassword = ksProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    packaging { jniLibs { useLegacyPackaging = true } }

    // Branded resources (icons/splash/drawables) generated at build time — docs/WHITE_LABEL.md.
    sourceSets {
        getByName("main") {
            res.srcDir(brandResDirString)
        }
    }
}

dependencies {
    // Xray core (libv2ray.aar from 2dust/AndroidLibXrayLite) — placed in app/libs by build-apk.sh / CI
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar", "*.jar"))))

    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.4")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}

// ---- white-label generated resources (docs/WHITE_LABEL.md) ----
// All launcher/splash brand assets are rendered from android/brand-templates/ into
// build/generated/brandRes so every build path (gradlew, build-apk.sh, CI) gets them
// without any manually tracked icon files.

val generateBrandRes = tasks.register("generateBrandRes") {
    group = "branding"
    description = "Renders brand drawables (launcher foreground, splash logo) from templates."
    outputs.dir(brandResDirString)
    inputs.dir(brandTemplatesDir)
    inputs.property("gradient.top", brandMap.getValue("GRADIENT_TOP"))
    inputs.property("gradient.bottom", brandMap.getValue("GRADIENT_BOTTOM"))
    doLast {
        val outDir = File(brandResDirString, "drawable")
        outDir.mkdirs()
        val gradientTop = brandMap.getValue("GRADIENT_TOP").removePrefix("#")
        val gradientBottom = brandMap.getValue("GRADIENT_BOTTOM").removePrefix("#")
        listOf("ic_launcher_foreground.xml", "ic_splash_logo.xml").forEach { name ->
            val text = File(brandTemplatesDir, "drawable/$name").readText()
                .replace("__GRADIENT_TOP__", gradientTop)
                .replace("__GRADIENT_BOTTOM__", gradientBottom)
            File(outDir, name).writeText(text)
        }
    }
}

val generateBrandIcons = tasks.register<Exec>("generateBrandIcons") {
    group = "branding"
    description = "Renders legacy launcher PNGs (API 24-25) from the brand palette."
    outputs.dir(brandResDirString)
    inputs.file(File(brandTemplatesDir, "BrandIcons.java"))
    inputs.property("icon.bg", brandMap.getValue("ICON_BG"))
    inputs.property("gradient.top", brandMap.getValue("GRADIENT_TOP"))
    inputs.property("gradient.bottom", brandMap.getValue("GRADIENT_BOTTOM"))
    val javaBin = System.getProperty("java.home")?.let { home ->
        File(home, "bin/java").takeIf { it.exists() }?.absolutePath
    } ?: "java"
    commandLine(
        javaBin,
        File(brandTemplatesDir, "BrandIcons.java").absolutePath,
        brandResDirString,
        brandMap.getValue("ICON_BG"),
        brandMap.getValue("GRADIENT_TOP"),
        brandMap.getValue("GRADIENT_BOTTOM"),
        "#FFFFFF" // power symbol stays white per docs/BRAND.md
    )
}

tasks.named("preBuild") { dependsOn(generateBrandRes, generateBrandIcons) }

// Belt and suspenders: make sure the branded assets exist before resources are merged.
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Resources") }
    .configureEach { dependsOn(generateBrandRes, generateBrandIcons) }
