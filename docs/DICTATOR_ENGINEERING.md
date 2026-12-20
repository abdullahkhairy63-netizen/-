# Dictator Development System

## Required lifecycle
SPEC → PLAN → BUILD → TEST → REVIEW → SHIP.

## Non-negotiable rules
1. Preserve all approved requirements; no silent feature removal.
2. Do not add paid services, subscriptions, R2, or mandatory VPS dependencies without explicit approval.
3. Never claim a feature, build, test, upload, or release succeeded unless the tool/CI result proves it.
4. Keep `PROJECT_STATE.md` current after meaningful milestones.
5. Keep changes small and reviewable; avoid replacing working project structure wholesale.
6. Use stable IDs, typed models, repository/service boundaries, and explicit error states.
7. Pagination: 20 records per page with Load More/infinite loading; avoid unbounded catalog reads.
8. Avoid N+1 reads and `SELECT *`; request only required fields and batch where safe.
9. Cache images and lazy-load media; do not preload the whole archive on low-memory devices.
10. Handle offline, empty, loading, permission-denied, and retry states.
11. Keep app-content updates separate from APK releases.
12. Release APKs must be signed with the already owner-provided signing setup when available; do not generate replacement app signing keys. Verify SHA-256 before installation/update.
13. Keep secrets out of source control, logs, screenshots, and chat. Never ask the user to paste tokens or passwords.
14. Do not alter the reference repository; it is read-only.
15. Build for Android first and test on weak-device constraints, including the Infinix Smart 8 class of hardware.

## Prior failure lessons
- A collaborator's repository write access is distinct from the ChatGPT GitHub integration's installation access. Verify the exact repository and push permission before writing.
- Do not spend time blocked on another owner's repository; use the user's new repository and keep migration possible.
- A successful file commit is not a successful Flutter build. Confirm workflow run, test results, APK artifact, and checksum separately.
- Do not claim a native app is ready when only a scaffold or placeholder screens exist.
- Never invent Telegram deep-link start tokens; only use exact admin-supplied values.
- Do not assume Google Drive preview links are streamable by the native player.
- Never collect Telegram passwords or login codes for admin login.
- Do not put admin cutoff values in app business logic as permanent constants.
- Do not silently replace a complete website feature with a placeholder; record parity gaps and close them before release.

## Required review before release
- Scope/parity review against `docs/REFERENCE_PARITY.md`.
- `flutter analyze`, unit/widget tests, and Android build.
- Test Telegram routing at cutoff-1, cutoff, cutoff+1, missing link, disabled link, and multiple qualities.
- Test video sources with supported/unsupported Range and HLS behavior.
- Test unauthorized users cannot access admin functions or private user data.
- Verify app icon, Arabic RTL, English layout, low-memory behavior, pagination, offline/error states.
- Verify signed APK, version, SHA-256, and update path.
