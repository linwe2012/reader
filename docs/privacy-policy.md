# Privacy Policy — Reader

_Last updated: 2026-12-22_

Reader is an offline-first Android EPUB and PDF reader.

## Data stored on your device

- **Library metadata, collections, bookmarks, and reading positions:** Stored locally in an on-device SQLite (Room) database. Reader never alters your original EPUB or PDF files.
- **Display and typography preferences:** Stored locally via Android DataStore. Imported custom fonts and cached book covers are stored in private app storage.
- **Remote source profiles (optional):** If you configure an SMB2/3 NAS share, OPDS catalog, or Calibre Content Server, connection settings are stored locally and passwords are encrypted with Android Keystore (AES-GCM). Credentials are transmitted only to the server you configure.

## Network activity

Reader contains no analytics, advertising, or crash-reporting SDKs. Network connections are initiated only when you explicitly:

1. Browse, search, or download books from a user-configured SMB, OPDS, or Calibre source.
2. Download an optional offline TTS voice pack (Piper or Kokoro-82M) from its public model host into private device storage.

## Data sharing and deletion

Reader does not collect, sell, or share personal data with third parties. Removing a book from the library removes its database entry while leaving your original file intact. Uninstalling the app deletes all local databases, cached covers, preferences, encrypted credentials, and downloaded voice packs.
