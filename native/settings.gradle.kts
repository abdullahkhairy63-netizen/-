pluginManagement {
    repositories {
        mavenLocal { content { includeModule("androidx.media3", "media3-decoder-ffmpeg") } }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io") { content { includeGroup("com.github.tdlibx") } }
    }
}

rootProject.name = "TeleConnect"
include(":app")
