# Reference parity — The Little Detective

Reference repository (read-only): https://github.com/wacs25732-hub/little--detective--mothari

The reference is a feature and data-contract source. The Android app is a native Flutter implementation, not a WebView and not a rewrite of the reference website.

## Reviewed reference areas
- `src/types.ts`: Episode, MediaLink, Show, NewsItem, PlatformConfig, TriviaQuestion, ConanCharacter, ratings, staff roles, and community statistics.
- `src/lib/firestoreCatalog.ts`: catalog metadata, shows, nested episodes, tombstones, staff records, validated media links, and catalog operations.
- `src/components/AdminPanel.tsx`: catalog CRUD, news, image library, trivia, staff management, configuration, moderation/security controls, and content operations.
- `src/components/GoogleDrivePlayer.tsx`: player actions, quality/source handling, watch progress, ratings, notes, bookmarks, sharing, and navigation.
- `src/store.ts`: platform configuration, local state, pending catalog operations, visitor and rating state.
- `src/lib/auth.ts`: Google identity flow and least-privilege OAuth scope separation.
- `src/lib/initialData.ts`: initial catalog and character/image seeds.
- `security_spec.md`: default-deny rules, verified identity, owner isolation, staff RBAC, strict payload validation, immutable fields, bounded values, and negative security tests.

## User-facing parity checklist
- [ ] Home and configurable hero/announcement.
- [ ] Episodes, seasons, episode metadata, arcs, episode types, and ordering.
- [ ] Movies, OVA, Specials.
- [ ] Characters and notable appearances.
- [ ] News and announcements.
- [ ] Manga.
- [ ] Trivia/quizzes with difficulty and explanations.
- [ ] Search across catalog.
- [ ] Favorites, watch history, progress, bookmarks, personal notes.
- [ ] Episode ratings and aggregate summaries.
- [ ] Notifications and notification history.
- [ ] Settings, language, theme/accent, content visibility preferences.
- [ ] User profile and isolated user-owned data.
- [ ] Staff/admin panel with role-based access.
- [ ] Catalog/image library management.
- [ ] News management and moderation.
- [ ] Trivia management.
- [ ] Platform configuration and maintenance mode.
- [ ] Staff/member access management and audit-friendly operations.
- [ ] Dynamic content updates without APK release.

## Playback and routing contract
- Episodes <= remotely configured legacy cutoff (bootstrap default 1122 only): show admin-managed Telegram deep-link choices. Each quality has its own exact URL. Tokens are opaque and must never be generated or guessed.
- Episodes > configured cutoff: use admin-managed external/direct sources and qualities. Use the in-app player only when the source actually supports compatible streaming and HTTP Range/HLS behavior. Otherwise clearly offer the source's supported external route; never pretend an unsupported Drive preview is direct streaming.
- Cutoff and fallback destination are remote/admin-managed settings, not app constants.
- Missing/disabled links must produce an honest unavailable state; no fabricated links.

## Administration and security
- Never request Telegram account passwords, Telegram login codes, or 2FA passwords.
- Use a supported identity provider and server-side staff allowlist/RBAC. The reference's Google identity flow and verified-email rules are the starting reference, not permission to hardcode the reference site's owner email as this app's owner.
- Default deny for unknown Firestore paths.
- Never expose staff notes, private user data, internal security fields, or moderation records in public catalog responses.
- Validate IDs, URL schemes/hosts, lengths, enum values, timestamps, ownership, and role changes on trusted boundaries.
- Admin controls must manage legacy links, cutoff, sources, qualities, catalog sections, news, images, comments, and visibility/order.

## Explicitly excluded
- No mandatory paid storage, Cloudflare R2, VPS, or paid service.
- No re-upload of the old Telegram episode archive merely to make the app work.
- Do not modify or deploy the reference website from this repository.
