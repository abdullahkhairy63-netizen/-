import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val teleconnectApiBaseUrl = providers.gradleProperty("TELECONNECT_API_BASE_URL")
    .orElse(providers.environmentVariable("TELECONNECT_API_BASE_URL"))
    .orElse("https://teleconnect-api.bndf1562.workers.dev")
    .get()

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
        versionCode = 3
        versionName = "0.3.0"
        buildConfigField("String", "TELECONNECT_API_BASE_URL", "\"$teleconnectApiBaseUrl\"")
        buildConfigField("String", "TELEGRAM_API_ID", "\"$telegramApiId\"")
        buildConfigField("String", "TELEGRAM_API_HASH", "\"$telegramApiHash\"")
    }

    signingConfigs {
        create("release") {
            storeFile = file(providers.environmentVariable("ANDROID_KEYSTORE_PATH").orElse("release-upload.jks").get())
            storePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").orElse("").get()
            keyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").orElse("teleconnect-release").get()
            keyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").orElse("").get()
        }
    }

    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
            isShrinkResources = false
        }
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

    // Produce one installable APK for both supported ARM ABIs.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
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
    implementation("androidx.media3:media3-datasource:1.11.1")
    implementation("org.videolan.android:libvlc-all:3.7.8")
    implementation("com.github.tdlibx:td:1.8.56")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}


val appIconBase64 = layout.projectDirectory.file("icon/app_icon.png.b64").asFile
val generatedAppIcon = layout.projectDirectory.file("src/main/res/drawable-nodpi/app_icon.png").asFile

tasks.register("generateAppIcon") {
    inputs.file(appIconBase64)
    outputs.file(generatedAppIcon)
    doLast {
        require(appIconBase64.isFile) { "The Little Detective app icon source is missing." }
        generatedAppIcon.parentFile.mkdirs()
        generatedAppIcon.writeBytes(
            Base64.getDecoder().decode(appIconBase64.readText().trim())
        )
    }
}

tasks.named("preBuild") {
    dependsOn("generateAppIcon")
}

// Release APK signing is configured by the feature-branch CI workflow.
