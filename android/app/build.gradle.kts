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

/** White-label overrides: -Pifix.appName / -Pifix.appIdSuffix — see docs/WHITE_LABEL.md. */
val appNameProp = prop("ifix.appName")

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
        if (appNameProp.isNotBlank()) resValue("string", "app_name", appNameProp)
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
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
}
