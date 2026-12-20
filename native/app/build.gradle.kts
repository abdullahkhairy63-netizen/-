plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val teleconnectApiBaseUrl = providers.gradleProperty("TELECONNECT_API_BASE_URL")
    .orElse(providers.environmentVariable("TELECONNECT_API_BASE_URL")).getOrElse("")

val telegramApiId = providers.gradleProperty("TELEGRAM_API_ID")
    .orElse(providers.environmentVariable("TELEGRAM_API_ID")).getOrElse("")
val telegramApiHash = providers.gradleProperty("TELEGRAM_API_HASH")
    .orElse(providers.environmentVariable("TELEGRAM_API_HASH")).getOrElse("")

android {
    namespace = "com.dictatoreg.teleconnect"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.dictatoreg.teleconnect"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "TELECONNECT_API_BASE_URL", "\"$teleconnectApiBaseUrl\"")
        buildConfigField("String", "TELEGRAM_API_ID", "\"$telegramApiId\"")
        buildConfigField("String", "TELEGRAM_API_HASH", "\"$telegramApiHash\"")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }

    // Avoid shipping all native VLC binaries in one oversized APK.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("io.coil-kt:coil-compose:2.7.0")

    // TeleDrive-derived progressive byte-source transport for the existing Conan player.
    implementation("androidx.media3:media3-datasource:1.11.1")

    // VideoLAN's official Android VLC engine. Keep this isolated behind our player controller.
    implementation("org.videolan.android:libvlc-all:3.7.8")

    // TeleDrive-derived Telegram storage engine. TDLib session stays on-device.
    implementation("com.github.tdlibx:td:1.8.56")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
