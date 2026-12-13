# Privacy Policy — Prosona

**Last updated:** December 13, 2026

Prosona (`app.prosona`) is a calm, 100% offline Android EPUB reader with optional on-device neural text-to-speech.
Prosona was called Dinle (`app.dinle`) up to version 1.5.3; this policy covers both.

## Zero Network Access
* Prosona does **not** request `INTERNET` or `ACCESS_NETWORK_STATE` permissions.
* The app cannot connect to the internet, transmit data, download files, or contact any server.
* There is no analytics, telemetry, crash reporting, advertising, or account system.

## Local-Only Data & Storage
* All books, reading positions, bookmarks, quotes, pronunciation rules, voice cast assignments, and reading statistics are stored strictly on your device in a local database.
* Prosona does **not** request broad storage permissions (`READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, `MANAGE_EXTERNAL_STORAGE`).
* EPUB files, custom fonts (`.ttf`/`.otf`), offline TTS voice models, and local backups (`.prosona.json` / `.prosona.zip`, and Dinle-era `.dinle.json` / `.dinle.zip` when you restore one) are accessed only when you explicitly pick them through Android's Storage Access Framework (SAF).

## Permissions Used
Prosona declares only four runtime/system permissions, each strictly required for offline audio playback:
1. `FOREGROUND_SERVICE` — keeps offline TTS playback running reliably in the background.
2. `FOREGROUND_SERVICE_MEDIA_PLAYBACK` — identifies the background service as media playback on Android 14+.
3. `WAKE_LOCK` — prevents the CPU from sleeping mid-sentence while synthesizing and playing audio; released immediately when paused.
4. `POST_NOTIFICATIONS` — displays the media playback notification and lock-screen controls on Android 13+.

Release builds also declare `app.prosona.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`. AndroidX adds this signature-level permission automatically to keep the app's own internal broadcasts private; it grants no access to anything outside the app.

## Contact
Prosona is free and open-source software licensed under GNU GPL v3.0 or later (GPL-3.0-or-later). You can audit the source code or open an issue on GitHub: https://github.com/order-afk/Prosona
