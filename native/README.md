# Detective Conan — Native Android app

This is the active Android app: Kotlin + Jetpack Compose, branded **المتحري الصغير | Detective Conan**. The legacy Flutter folder is historical and is not the Android release target.

## Current architecture

- Supabase is the only platform backend. The app uses its public publishable key and server-side Edge Functions; service-role keys and bot tokens never enter the APK.
- The owner signs into Telegram locally through TDLib. The app creates one private storage channel from the owner's Telegram account and saves its channel ID and invite link in Supabase.
- The owner adds the bot manually as a channel administrator. The app verifies that it can publish messages before enabling storage workflows.
- Viewers sign into Telegram on their own devices and join the same private channel using the invite link returned by Supabase.
- Telegram media bytes are resolved and streamed directly on the viewer's device through TDLib and the in-app LibVLC player. Supabase stores catalog metadata and message references, not video bytes.
- Staff use Supabase Auth. Their session tokens are encrypted with Android Keystore on the device.
- Content requests are sent by the bot to the single storage channel. Staff upload files directly in that channel (no reply-thread requirement), then send `/done`. The app lists the actual received media and qualities for review, verification and publication.

## Build

Use JDK 21, Android SDK platform 37.2 and Gradle 9.7.0:

```sh
gradle -p native :app:assembleDebug
```

The dedicated GitHub Actions workflow builds the Android debug APK. Treat the APK as usable only after the latest workflow succeeds and real-device playback and account tests pass.

## Player and licensing

The app uses VideoLAN's Android LibVLC artifact:

```kotlin
implementation("org.videolan.android:libvlc-all:3.7.8")
```

LibVLC is LGPL 2.1. Preserve required notices and satisfy source/relinking obligations before distributing a release.

## Not yet verified

- End-to-end owner bootstrap and manual bot verification against the deployed Supabase functions.
- End-to-end request → direct channel uploads → `/done` → review → verify → publish.
- Real-device playback, seek, interruption recovery and memory behavior.
- Full profile, comments, ratings, notifications and event catalog parity.
- Final install/update verification on the target Android device.

No Supabase migration or Edge Function source change is live until deployed explicitly. No APK release, production webhook registration or main-branch merge is performed by source edits.
