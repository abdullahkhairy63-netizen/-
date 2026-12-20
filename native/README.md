# TeleConnect Native Android

This is the new native Android application. It is intentionally isolated from the legacy Flutter project while the rebuild is validated.

## Current implementation
- Kotlin + Jetpack Compose application shell with a dark TeleConnect identity.
- Android min SDK 26 and Java 21 toolchain.
- Embedded VideoLAN LibVLC Android engine through `LibVlcPlaybackController`.
- Initial internal player screen with video surface, play/pause and ±10 second seek.
- Development-only URL/URI entry on the home screen to test direct media sources.
- No Telegram credentials, bot token, storage session or production backend configuration is included.

## Build
Use JDK 21, Android SDK platform 37.2 and Gradle 9.7.0:

```sh
gradle -p native :app:assembleDebug
```

The dedicated GitHub Actions workflow installs the Android SDK packages and builds separate debug APKs for `arm64-v8a` and `armeabi-v7a` to avoid bundling every LibVLC ABI into one oversized APK. Choose the APK matching the device architecture. Check the workflow result before treating an APK as usable.

## Player engine and licensing
The app currently uses VideoLAN's official Android artifact:

```kotlin
implementation("org.videolan.android:libvlc-all:3.7.8")
```

LibVLC is the broad-compatibility engine target. The AAR is large, so release packaging must measure ABI-specific APK size and memory use. The artifact is LGPL 2.1; preserve required notices and satisfy source/relinking obligations before distributing a release. Do not copy the official VLC Android app's GPL application code.

## Not implemented yet
- Full catalog, discovery, details and content management UI.
- Subtitle/audio track menus, playback speed, PiP, gestures, player lock and resume persistence.
- Media3 fallback or adaptive-stream optimization.
- Telegram TDLib storage integration, bot webhook and Cloudflare catalog APIs.
- Offline download manager and range/resume transfer logic.

Codec support is not declared complete until sample-file tests pass on a low-end phone and a newer Android device.
