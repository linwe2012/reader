# Google Play Data Safety Audit

Audited against actual dependencies and runtime behavior in `app/build.gradle.kts` and `core/*` + `feature/*`.

## Third-party SDK audit

| Dependency | Purpose | Telemetry / Data Collection |
| --- | --- | --- |
| Readium Kotlin Toolkit (`3.1.2`) | Local EPUB/PDF parsing, rendering, TTS | None (on-device) |
| AndroidX Room, DataStore, WorkManager, Media3 | Local DB, settings, downloads, media session | None (on-device) |
| OkHttp (`5.3.2`) | User-configured OPDS/Calibre HTTP requests | Connects only to user-entered URLs |
| SMBJ (`0.13.0`) | User-configured SMB2/3 LAN/NAS browsing | Connects only to user-entered hosts |
| Hilt (`2.59.2`) | Compile-time dependency injection | None |

## Play Console Data Safety questionnaire summary

- **Does your app collect or share any of the required user data types?** No (no developer-operated backend, analytics, or ad SDKs).
- **Is all user data encrypted in transit?** Depends on user-configured remote server (HTTPS OPDS supported; LAN SMB/HTTP permitted only when explicitly entered by the user).
- **Credentials handling:** Passwords entered for user-configured SMB/OPDS servers are encrypted at rest with Android Keystore AES-GCM and are never sent to the developer.
- **Play Console readiness checklist (manual):**
  - Confirm Play Console account verification status and closed-testing tester requirements before publishing to production.
  - Enable GitHub Pages on `/docs` to host `docs/index.html` and `docs/privacy-policy.md`.
  - Configure `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD` secrets before tagging `v*`.
