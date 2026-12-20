# Current Repository Migration Matrix

This matrix records what exists in `main` and how the TeleConnect rebuild should treat it. It is not permission to delete anything from `main`.

| Existing area | Current state observed | TeleConnect treatment |
|---|---|---|
| Flutter UI and Dart screens | Existing Little Detective app shell, content sections, admin pages, notifications | Retire old product UI on the feature branch; preserve history. Rebuild native Android UI after confirming the Kotlin/Compose route. |
| Episode routing and Telegram legacy links | Old configurable episode/manga route logic | Retire from the new product experience; do not carry the old episode cutoff or legacy routing rules into TeleConnect. |
| Cloudflare Worker + D1 | Existing staff authentication, role, request, and session foundations | Keep as candidate backend foundation; audit every endpoint and migrate/extend schema for catalog, upload jobs, qualities, publish state, bot webhook, and audit log. |
| Cloudflare deployment configuration | Existing Wrangler and CI files; live deployment not verified | Preserve config as reference; do not deploy or change account resources until reviewed. |
| Firebase client config and Firestore rules | Legacy Firebase setup and draft rules | Do not copy into the new product or deploy rules. Keep in repository history until backend migration is verified; remove from the new app build only after dependency audit. |
| Android CI | Currently Flutter-generated Android build | Replace on the feature branch only after Kotlin/Gradle project scaffold is ready. Keep tests and APK artifact upload. |
| Existing local catalog models/cache | Existing Flutter/Dart models and local library | Reimplement in Kotlin/Room where needed; do not assume data is migrated. |
| TeleDrive upstream | Kotlin/Compose Android app with shared storage engine and UI; TDLib + Media3 + Room + WorkManager | Port only required modules/files after source and license inventory. Keep upstream attribution and Apache-2.0 notices. |

## Architecture choice
The Flutter project and TeleDrive are different UI/runtime stacks. A Flutter wrapper around a full Compose app would create two competing application shells and complicated navigation. The recommended route is to move the Android product shell to Kotlin/Compose and reuse TeleDrive's native modules. The Cloudflare Worker remains an independent backend.

## Migration safety
- All work stays on `feature/teleconnect-rebuild`.
- Do not delete the old Flutter app from `main`.
- Do not touch Firebase production data/rules or Cloudflare account resources during source migration.
- Migrate in small commits; run tests and produce a debug APK before considering the Flutter shell retired on the feature branch.
- Maintain a feature parity checklist for every backend capability carried forward.
