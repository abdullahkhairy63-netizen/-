# TeleConnect Native Android

This is the new native Android application shell. It is intentionally isolated from the legacy Flutter project while the rebuild is validated.

## Current status
- Kotlin + Jetpack Compose application shell.
- Android min SDK 26.
- Java 21 toolchain.
- No Telegram credentials, bot token, storage session, or production backend configuration is included.
- No player engine or TeleDrive module has been integrated yet.

## Build
Use JDK 21, Android SDK platform 36, and Gradle 9.7.0:

```sh
gradle -p native :app:assembleDebug
```

The CI workflow installs Gradle and the Android SDK. Once a reproducible build is green, the next milestone is the LibVLC vs Media3 compatibility spike.
