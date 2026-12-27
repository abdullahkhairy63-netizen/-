import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val telegramApiId = providers.gradleProperty("TELEGRAM_API_ID")
    .orElse(providers.environmentVariable("TELEGRAM_API_ID")).getOrElse("")
val telegramApiHash = providers.gradleProperty("TELEGRAM_API_HASH")
    .orElse(providers.environmentVariable("TELEGRAM_API_HASH")).getOrElse("")

val supabaseUrl = providers.gradleProperty("SUPABASE_URL")
    .orElse(providers.environmentVariable("SUPABASE_URL"))
    .orElse("https://bowimjcgqkdaxnsbnuca.supabase.co")
    .get()
val appVersionCode = providers.gradleProperty("APP_VERSION_CODE")
    .orElse(providers.environmentVariable("APP_VERSION_CODE"))
    .getOrElse("3").toInt()

val supabasePublishableKey = providers.gradleProperty("SUPABASE_PUBLISHABLE_KEY")
    .orElse(providers.environmentVariable("SUPABASE_PUBLISHABLE_KEY"))
    .orElse("sb_publishable_JOsDvoTixDLOiUqsMklZ2Q_naNtShjE")
    .get()

val approvedLauncherIcon = layout.projectDirectory.file("icon/app_icon.png.b64")
val generatedLauncherRes = layout.buildDirectory.dir("generated/res/approvedLauncherIcon")
val generateApprovedLauncherIcon = tasks.register("generateApprovedLauncherIcon") {
    inputs.file(approvedLauncherIcon)
    outputs.file(generatedLauncherRes.map { it.file("mipmap-nodpi/ic_launcher.png") })
    doLast {
        val output = generatedLauncherRes.get().file("mipmap-nodpi/ic_launcher.png").asFile
        output.parentFile.mkdirs()
        output.writeBytes(Base64.getDecoder().decode(approvedLauncherIcon.asFile.readText().trim()))
    }
}

android {
    namespace = "com.dictatoreg.teleconnect"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    sourceSets.getByName("main").res.srcDir(generatedLauncherRes.get().asFile)

    defaultConfig {
        applicationId = "com.dictatoreg.teleconnect"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = "0.3.$appVersionCode"
        buildConfigField("String", "TELEGRAM_API_ID", "\"$telegramApiId\"")
        buildConfigField("String", "TELEGRAM_API_HASH", "\"$telegramApiHash\"")
        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"$supabasePublishableKey\"")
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

    signingConfigs {
        create("release") {
            val signingStoreFile = System.getenv("ANDROID_KEYSTORE_PATH")
            if (!signingStoreFile.isNullOrBlank()) {
                storeFile = file(signingStoreFile)
            }
            storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("ANDROID_KEY_ALIAS")
            keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
        }
    }

    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
        }
    }

    // Produce a single installable APK so users do not have to choose ABI split files.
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
    implementation("androidx.core:core:1.17.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.media3:media3-datasource:1.11.1")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    if (providers.gradleProperty("withFfmpegDecoder").isPresent) {
        implementation("androidx.media3:media3-decoder-ffmpeg:1.11.1")
    }
    implementation("org.videolan.android:libvlc-all:3.7.8")
    implementation("com.github.tdlibx:td:1.8.56")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

tasks.named("preBuild").configure { dependsOn(generateApprovedLauncherIcon) }
