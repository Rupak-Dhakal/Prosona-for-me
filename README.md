<p align="center"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/assets/lang-current-en-dark.svg"><img alt="English (this page)" src="docs/assets/lang-current-en-light.svg" height="40"></picture>&nbsp;&nbsp;<a href="README.tr.md"><img alt="🇹🇷 TÜRKÇE OKU → (Read this page in Turkish)" src="docs/assets/lang-read-tr.svg" height="40"></a></p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/banner-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/banner-light.svg">
    <img alt="Dinle: offline EPUB reader and neural audiobook player. Read with your eyes. Listen with natural offline voices. Zero internet." src="docs/assets/banner-light.svg" width="100%">
  </picture>
</p>

<p align="center">
  <a href="https://github.com/order-afk/Dinle/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/order-afk/Dinle?style=flat&labelColor=383029&color=9A3F24&label=release"></a>
  <img alt="Android 8.0 or later" src="https://img.shields.io/badge/Android-8.0%2B-4A6636?style=flat&labelColor=383029">
  <a href="LICENSE"><img alt="License: GPL-3.0-or-later" src="https://img.shields.io/badge/license-GPL--3.0--or--later-6B5B4B?style=flat&labelColor=383029"></a>
  <img alt="INTERNET permission: none" src="https://img.shields.io/badge/INTERNET%20permission-none-4A6636?style=flat&labelColor=383029">
  <img alt="100% offline" src="https://img.shields.io/badge/100%25-offline-4A6636?style=flat&labelColor=383029">
</p>

<p align="center">
  <a href="https://github.com/order-afk/dinle/releases"><b>Download</b></a>
  &nbsp;·&nbsp; <a href="#getting-started-in-three-steps">Getting started</a>
  &nbsp;·&nbsp; <a href="#privacy-and-permissions">Privacy</a>
  &nbsp;·&nbsp; <a href="#under-the-hood">Under the hood</a>
</p>

---

## In one minute

**Dinle** (Turkish for *listen*) is a free Android app for reading EPUB books, and for listening to them. Open a
book and read it like any e-reader, or press play: a natural-sounding voice reads it aloud while the sentence you hear
is highlighted on the page. The voices run on your phone itself, so it all works in airplane mode, in English and in
Turkish.

> [!IMPORTANT]
> **Does it come with books? Does it read my screen?** No, and no.
> Dinle bundles no books and sells none. You bring your own DRM-free EPUB files, for example free classics from
> Project Gutenberg. And it is not a screen reader like TalkBack: it reads aloud only the book you open in it.

<table>
  <tr>
    <th width="50%">Dinle is</th>
    <th width="50%">Dinle is not</th>
  </tr>
  <tr>
    <td valign="top">
      ✅ an EPUB reader with pages or scrolling, fonts and themes<br>
      ✅ an audiobook player whose voices run on the phone<br>
      ✅ synced: the sentence you hear is highlighted<br>
      ✅ free and open source (GPL v3), with no ads and no account<br>
      ✅ offline by design: the app has no internet permission
    </td>
    <td valign="top">
      ❌ a bookstore or a book subscription: no books are included<br>
      ❌ a screen reader: it does not read other apps or your screen<br>
      ❌ a cloud service: nothing is uploaded, nothing is synced<br>
      ❌ a DRM unlocker: protected store books will not open<br>
      ❌ a recorded audiobook: the voice is generated as you listen
    </td>
  </tr>
</table>

Think of it as fishing, in the spirit of Hemingway's *The Old Man and the Sea*: **Dinle is the fishing rod, you bring
the bait, and the catch is yours.**

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/metaphor-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/metaphor-light.svg">
    <img alt="Three cards. The fishing rod: Dinle, an EPUB reader with an offline neural voice engine. Plus the bait: your DRM-free EPUBs and voice packs imported once. Gives the catch: meaning, through synced reading and multi-voice listening. Dinle bundles and sells no books and is not a screen reader." src="docs/assets/metaphor-light.svg" width="100%">
  </picture>
</p>

## Screenshots

<table align="center">
  <tr>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/01-now.png" width="260" alt="The Now tab: a Continue listening card for Hamlet with the time left, the Today goal ring at 20 of 20 minutes, and On your desk"><br><sub><b>Now</b><br>Continue listening, daily goal, On your desk</sub></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/02-library.png" width="260" alt="The Library tab: book covers with status filters, an Add book button and the mini-player"><br><sub><b>Library</b><br>Covers, status and shelf filters, mini-player</sub></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/03-journal.png" width="260" alt="The Journal tab: current and longest streak, listening and reading time, the daily goal, Bookmarks and Quotes, and the December activity calendar"><br><sub><b>Journal</b><br>Streaks, listening and reading time, calendar</sub></td>
  </tr>
  <tr>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/04-reader-paper.png" width="260" alt="The reader in the Paper theme: a Frankenstein passage in Literata with the spoken sentence highlighted, the page row and the listening bar"><br><sub><b>Reader · Paper</b><br>Literata, highlighted sentence, page scrubber</sub></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/05-reader-black.png" width="260" alt="The reader in the Black theme: a Dorian Gray passage with the spoken sentence highlighted, the brightness strip with its sun toggle on Auto, and the page row"><br><sub><b>Reader · Black</b><br>AMOLED black, brightness strip, sun on Auto</sub></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/06-contents.png" width="260" alt="The Contents sheet for Hamlet: Chapters, Bookmarks and Quotes tabs over the play's expandable table of contents"><br><sub><b>Contents</b><br>Chapters, Bookmarks, Quotes; expandable tree</sub></td>
  </tr>
  <tr>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/07-voice-cast.png" width="260" alt="The voice cast for Hamlet: Multi-voice, Single voice and Use default, Skip spoken character names, and characters with gender, age and line badges, each with their own voice"><br><sub><b>Voice cast</b><br>Multi-voice: a voice for every character</sub></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/08-listening.png" width="260" alt="The Listening sheet: Quality or Eco, a voice picker, Multi-voice or Single voice, a voice cast of 33 characters, speed and sleep timer"><br><sub><b>Listening</b><br>Quality or Eco, voices, speed, sleep timer</sub></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/09-quotes.png" width="260" alt="Bookmarks and Quotes: saved quotes from Frankenstein, Moby-Dick and Hamlet, each with a note and the date it was saved"><br><sub><b>Bookmarks &amp; Quotes</b><br>Saved quotes with your own notes</sub></td>
  </tr>
</table>

## What makes Dinle feel different

### Comfortable reading

- **Pages or scroll, one page row.** Turn pages, or scroll one long column. Both share the same slim row at the
  bottom, `‹ 12 ───●─── 42 / 158`: drag to jump, tap the counter to go to a page, tap `‹ 12` to go back to where
  you were.
- **Fourteen reading fonts**, including Literata, Merriweather, Atkinson Hyperlegible Next and OpenDyslexic, plus
  your own `.ttf` or `.otf` files (up to 15 MB each). Text size and line spacing are yours to set.
- **Five themes:** Auto, Paper, Sepia, Night and Black, a true black for OLED screens.
- **A brightness sun.** One tap on the sun switches the reader between automatic and manual brightness; the slider
  goes down to 1 % for reading in the dark, and light and dark themes remember their own level. Dinle never
  asks to change your system settings.
- **Contents that follow the book**: nested chapters you can fold open, next to your Bookmarks and Quotes.
- **Search in book**, and *Go to page* for any page number.

### Listening and a multi-voice cast

> *"To be, or not to be, that is the question."*\
> — William Shakespeare, *Hamlet* (Act III, Scene I)

Open *Hamlet* and Dinle can stage it: every character gets a voice of their own while the narrator reads everything
else. Dinle finds the speakers by itself, from the name cues in a play or the "she said" around dialogue in a
novel, and matches each character to one of ten voices by gender and age. You stay the director: change any voice,
keep your pick, merge two names that are one person, and in plays let the voice skip the spoken character names.

- **Quality or Eco.** Quality (Supertonic 3) is the most natural voice: ten voices that speak English and Turkish.
  Eco (Piper) is lighter, uses less battery and keeps the phone cool. A multi-voice cast needs Quality; Eco reads
  in one voice.
- **No reloading between voices.** A new speaker is only a different voice of the same loaded model, so the cast
  changes from line to line without reloading anything.
- **Sleep timer** from 5 to 60 minutes, with a gentle fade, or at the end of the chapter.
- **Bluetooth and lock screen.** Play, pause and skip from your headphones, the notification or the lock screen;
  next and previous move by sentence.
- **Pronunciation dictionary.** Teach the voice a name once, for every book or for one; starter packs read common
  English and Turkish abbreviations in full.

### Read along, learn by ear

> *"I found that these people possessed a method of communicating their experience and feelings to one another
> by articulate sounds."*\
> — Mary Shelley, *Frankenstein* (Chapter 12)

Shelley's creature learns language by listening, hidden behind a cottage wall. Hearing a text while you follow it
on the page is one of the oldest ways to learn, and Dinle is built for it.

- **The highlight follows your ears.** The highlighted sentence moves when you actually hear it, Bluetooth delay
  included, so eyes and ears stay together.
- **Tap any sentence** to listen from there. If you scroll away, *Return to audio* brings you back.
- **Set the pace.** Slow the voice to 0.8× for a language you are learning, or speed it up to 1.5×.
- **English and Turkish**, read with care for numbers, Roman numerals and abbreviations, and with your own
  pronunciation rules on top.
- **Keep what you learn.** Long-press a sentence to save it as a quote and add a note: a word list that grows as
  you read.

### Your library, fully yours

> *"Once you learn to read, you will be forever free."*\
> — attributed to Frederick Douglass

A book you own should stay yours, and so should everything you write in its margins.

- **No internet, no account, no ads, no tracking.** The app cannot go online: it does not have the permission.
- **Free software (GPL v3).** You can read the code, change it and share it.
- **A real library.** Covers or spines, filters for *Reading*, *Up Next* and *Finished*, and shelves of your own.
- **A Journal** of reading and listening minutes, with a daily goal and a forgiving streak.
- **Bookmarks and Quotes** with notes, exported as plain text or Markdown whenever you like.
- **Backups you hold.** One `.dinle.json` file, or a `.dinle.zip` that also carries your EPUBs, saved wherever you
  choose. Restoring merges with what is on the phone and never deletes. Android's own cloud backup is switched off.

## Getting started in three steps

1. **Install Dinle.** From the [releases page](https://github.com/order-afk/dinle/releases), download the `.apk` and
   its `.sha256` file. Check the download with `sha256sum -c *.apk.sha256` (it should print `OK`), then open the APK
   on your phone. Dinle needs Android 8.0 or later on a 64-bit ARM phone (arm64-v8a); the APK is about 38 MB.
2. **Add a voice, once.** In Dinle, open **Settings → Manage voice packages → Open download page**. Your browser opens
   the [sherpa-onnx voice models](https://github.com/k2-fsa/sherpa-onnx/releases/tag/tts-models) page. Download
   - **Quality:** `sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2` (English and Turkish, ten voices), and/or
   - **Eco:** a Piper voice such as `vits-piper-tr_TR-fettah-medium.tar.bz2` (Turkish) or a `vits-piper-en_*` one
     (English).

   Back in Dinle, tap **Add voice** and pick the file. This is the only step that needs the internet, and it is your
   browser that goes online, not Dinle.
3. **Open a book.** Tap **Add book** and choose any DRM-free EPUB. Free, legal places to start:
   [Project Gutenberg](https://www.gutenberg.org), [Standard Ebooks](https://standardebooks.org) and
   [Wikisource](https://wikisource.org), whose texts download as EPUB. Then press play.

## Privacy and permissions

Dinle is offline by construction, not by a setting you could forget. There is no network code to switch off: the app
does not declare the `INTERNET` permission, and Media3's `ACCESS_NETWORK_STATE` is removed on purpose. These four
permissions are all it asks for:

| Permission | Why Dinle needs it |
|---|---|
| `FOREGROUND_SERVICE` | Keeps playback going as a media service while the screen is off. |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | The service type Android 14 and later require for that media service. |
| `WAKE_LOCK` | A partial wake lock, held only while playing, buffering or preparing, so a sentence is not cut off. |
| `POST_NOTIFICATIONS` | The playback notification with its controls (Android 13 and later ask you first). |

Not asked for: `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`,
`MANAGE_EXTERNAL_STORAGE` or `WRITE_SETTINGS`. Books, voices, fonts and backups pass through the system file picker
(the Storage Access Framework), so Dinle only ever sees the one file you choose. Android's cloud backup is off
(`allowBackup="false"`): a backup exists only when you make one.

The release build also lists `app.dinle.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, which AndroidX defines for the app
itself; it guards internal broadcasts and grants nothing.

The full privacy policy is in [`PRIVACY.md`](PRIVACY.md).

## Under the hood

*For developers and the curious.*

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/architecture-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/architecture-light.svg">
    <img alt="Dinle's architecture. Your EPUBs, voice packs, fonts and backups come in through Android's file picker. Inside the app sandbox, the :core text pipeline feeds offline neural TTS (EngineManager with Supertonic 3 Quality and Piper Eco, paced by ResourceGovernor), which feeds playback (PlaybackEngine to AudioTrack, synced highlight, media session, sleep timer). Data lives in filesDir, DataStore and Room v5. The internet is outside: the app has no INTERNET permission." src="docs/assets/architecture-light.svg" width="100%">
  </picture>
</p>

The code is split into two modules:

- **`:core`** is plain Kotlin on the JVM, with no `android.*` code. It extracts text from the EPUB's XHTML
  (`XhtmlBlockExtractor`), cleans and segments it (`TextCleaner`, `Segmenter`), prepares it for speech
  (`SpeechNormalizer`: abbreviations, Turkish numbers, Roman numerals, the dotted and dotless I), applies your rules
  (`PronunciationReplacer`) and finds who speaks (`BookCastAnalyzer`, `VoiceCastAssigner`). Normalisation writes only
  a separate `speakText`, so the text on the page and every saved position stay put. The backup format
  (`BackupJson`, merge rules, archive checks) lives here too.
- **`:app`** is everything Android: Jetpack Compose and Material 3, Room and DataStore, sherpa-onnx behind a single
  `EngineManager`, and an `AudioTrack` fed by Dinle's own pipeline and exposed through a Media3 session. One actor,
  `PlaybackEngine`, owns playback; skip, speed and voice changes all go through the same restart path.

| Checked for v1.5.1 | |
|---|---|
| Version | 1.5.1 (version code 8) |
| Android | minSdk 26 (Android 8.0) · targetSdk 36 · compileSdk 37.1 |
| ABI · APK size | arm64-v8a · about 38 MB (release, R8 on) |
| Database | Room, schema version 5 (adds voice casts) |
| Text pipeline | `TEXT_PIPELINE_VERSION` 1 |
| Unit tests | 1,290 passing: 449 in `:core`, 841 in `:app` |
| Lint | 0 errors |
| Native libraries | 16 KB page-aligned (`zipalign -c -P 16`) |
| Speech runtime | sherpa-onnx 2.0.3 and piper-phonemize 1.6.1, vendored AARs |
| Network permissions | none |

The full design is in [`docs/PLAN.md`](docs/PLAN.md); each release's spec is in [`docs/specs/`](docs/specs/).

<details>
<summary><b>Quality and Eco, side by side</b></summary>

| | **Quality** | **Eco** |
|---|---|---|
| Model | Supertonic 3 (int8, sherpa-onnx package) | Piper (VITS) |
| Sample rate | 44.1 kHz | 22.05 kHz |
| Voices | 10, in one model that speaks English and Turkish | one model per language, for example `tr_TR-fettah-medium` |
| Multi-voice cast | yes | no, one voice |
| Threads | 2, fixed while the engine is loaded | 1, at background priority |
| Speed on the reference phone | RTF 0.37–0.49 (2.0–2.7× faster than real time) | lighter; no device figure published |
| Read-ahead buffer | 20–60 s | 8–20 s |
| Weights licence | BigScience OpenRAIL-M | the voice's own `MODEL_CARD` |

RTF (real-time factor) is synthesis time divided by audio time; under 1 means the voice is ahead of you. Both engines
run through sherpa-onnx and its bundled ONNX Runtime. `EngineManager` keeps one engine in memory at a time and runs
every inference call on one dedicated thread. Switching between Quality and Eco loads the other engine; changing the
speaker or the quality steps never does.

</details>

<details>
<summary><b>Staying cool without sounding worse: the ResourceGovernor</b></summary>

The read-ahead buffer is the thermal budget. The `ResourceGovernor` watches that buffer rather than the clock: when
the phone is warm it paces synthesis (it rests between sentences while at least 30 s is buffered), which you cannot
hear. It lowers the number of flow steps (5 → 4 → 3) only when the buffer is genuinely running dry, and changing steps
never reloads the model. If the system reports a critical thermal state for 30 s and an Eco voice is installed, Dinle
can switch to Eco at the next sentence (*Switch to Eco when hot*); it never switches back on its own. A separate,
opt-in setting also lowers quality in battery saver, below 20 % battery, or when the phone is warm.

</details>

<details>
<summary><b>Backup and restore, in detail</b></summary>

*Settings → General → Backup and restore.*

- **`.dinle.json`** (default): library details, reading places, shelves and statuses, the Journal, bookmarks and
  quotes, pronunciation rules, voice-cast picks (locks and merges) and preferences. Books are identified by the
  SHA-256 of their EPUB file, so a backup moves between phones.
- **`.dinle.zip`** (optional, *Include EPUB files*): the same, plus the EPUB files. Voice packages are never included.
- **Restore merges; it never deletes.** A preview shows what the file holds before anything is written. For each kind
  of record the newer copy wins and duplicates are recognised; the whole merge is one database transaction that rolls
  back completely on any error. EPUBs from a `.dinle.zip` are checked against their hash and moved into place only
  after that transaction commits.
- **EPUB pending.** Restore a `.dinle.json` on a new phone and each book appears with its saved progress and an *EPUB
  pending* badge. Add the same file and Dinle recognises it by its hash: position, shelves, bookmarks and book rules
  come back.

</details>

<details>
<summary><b>Build and test</b></summary>

You need JDK 17 or later (21 is tested), the Android SDK with platform `android-37.1` and build-tools `36.1.0`, and no
NDK: native code comes prebuilt in the vendored AARs in `app/libs/`. Point Gradle at the SDK with `ANDROID_HOME` or a
`local.properties` file containing `sdk.dir=/path/to/android-sdk`. Dependency versions are pinned in
`gradle/libs.versions.toml`, so the same commit builds the same app.

```bash
# Unit tests: 1,290 in total, 449 in :core and 841 in :app
./gradlew :core:test :app:testDebugUnitTest

# Lint
./gradlew :app:lintDebug

# A clean release build (R8 on)
./gradlew :app:clean :app:assembleRelease -Pksp.incremental=false
```

Instrumented tests (Room migrations, DAOs, restore rollback) need an emulator or a phone:
`./gradlew :app:connectedDebugAndroidTest`. Keystores (`*.jks`, `*.keystore`) and `local.properties` are git-ignored;
never commit them.

The README's images are made from code. The SVGs in [`docs/assets/`](docs/assets/) are written by
[`scripts/readme_svgs/build.py`](scripts/readme_svgs/build.py) (`python3 scripts/readme_svgs/build.py`; edit the copy in
its modules, not in the SVGs), and the framed screenshots by [`scripts/frame_screenshots.py`](scripts/frame_screenshots.py)
(see [`docs/screenshots/README.md`](docs/screenshots/README.md)).

</details>

<details>
<summary><b>Verify a release</b></summary>

Each release publishes the APK next to a `.sha256` file. With both in one folder:

```bash
sha256sum -c *.apk.sha256
```

It should print the APK's name followed by `OK`. To check an APK you built yourself the way releases are gated:

```bash
APK=app/build/outputs/apk/release/app-release-unsigned.apk
BT=$ANDROID_HOME/build-tools/36.1.0

# 16 KB page alignment of the native libraries
$BT/zipalign -c -P 16 -v 4 "$APK"

# Expect exactly FOREGROUND_SERVICE, FOREGROUND_SERVICE_MEDIA_PLAYBACK, WAKE_LOCK, POST_NOTIFICATIONS
# (plus app.dinle.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION from AndroidX)
$BT/aapt2 dump permissions "$APK"

# Sign with your own key before installing
$BT/apksigner sign --ks your-release-key.jks --out dinle.apk "$APK"
```

</details>

<details>
<summary><b>Credits and licences</b></summary>

Dinle stands on the work of others:

- [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) by k2-fsa (Apache-2.0), with Microsoft's
  [ONNX Runtime](https://github.com/microsoft/onnxruntime) inside (MIT).
- [piper-phonemize](https://github.com/csukuangfj/piper-phonemize) and [espeak-ng](https://github.com/espeak-ng/espeak-ng)
  (GPL-3.0), the phonemizer behind the Piper voices.
- Reading fonts under the SIL Open Font License 1.1: [Literata](https://github.com/googlefonts/literata), Merriweather,
  Source Serif 4, Lora, Source Sans 3, PT Sans, Noto Sans, Atkinson Hyperlegible Next, OpenDyslexic, Roboto Mono,
  Source Code Pro, Alice and Comfortaa. Roboto is the phone's own system font; Dinle bundles no copy.
- Material Icons by Google (Apache-2.0), a subset redrawn as Android vector drawables.
- AndroidX, Jetpack Compose, Media3, Room, DataStore, Kotlin and kotlinx.coroutines (Apache-2.0); jsoup (MIT); Apache
  Commons Compress (Apache-2.0).

Exact versions, sources and checksums are in [`app/src/main/assets/licenses.md`](app/src/main/assets/licenses.md),
which the app also shows under **Settings → Licenses**.

**Voices are not part of Dinle** and are not covered by its licence. Supertonic 3 (Supertone Inc.) is under the
BigScience OpenRAIL-M licence, which forbids impersonating real people and asks you to disclose machine-generated
speech when you share it. Each Piper voice carries its dataset's licence in its `MODEL_CARD`: `tr_TR-fettah-medium`
is CC0, while `tr_TR-dfki-medium`, for example, is non-commercial only.

</details>

## License

Copyright © the Dinle contributors. Dinle is free software: you can redistribute it and/or modify it under the terms
of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or
(at your option) any later version. It comes with no warranty; see [`LICENSE`](LICENSE) for the full text.
