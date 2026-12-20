# المتحري الصغير | The Little Detective

Android application for the Little Detective / Detective Conan archive.

## Project principles
- Native Flutter application; not a WebView wrapper.
- Arabic RTL and English localization.
- Dark cinematic interface, optimized for low-memory Android devices.
- Dynamic catalog/content updates are separate from APK releases.
- Admin-managed Telegram deep links for legacy episodes; never infer opaque start tokens.
- Admin-managed external video sources for newer episodes with in-app playback when the source supports streaming and HTTP Range.
- No paid storage dependency or R2 requirement.

## Delivery workflow
SPEC → PLAN → BUILD → TEST → REVIEW → SHIP.

See [PROJECT_STATE.md](PROJECT_STATE.md) for the current implementation status and accepted scope.
