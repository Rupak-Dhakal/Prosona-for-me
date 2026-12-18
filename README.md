<p align="center"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/assets/lang-current-en-dark.svg"><img alt="English (this page)" src="docs/assets/lang-current-en-light.svg" height="40"></picture>&nbsp;&nbsp;<a href="README.tr.md"><img alt="🇹🇷 TÜRKÇE OKU → (Read this page in Turkish)" src="docs/assets/lang-read-tr.svg" height="40"></a></p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/banner-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/banner-light.svg">
    <img alt="Prosona: calm EPUB and PDF reader with optional offline neural voices. Read at your own pace. Add natural offline voices whenever you want. Zero internet." src="docs/assets/banner-light.svg" width="100%">
  </picture>
</p>

<p align="center">
  <a href="https://github.com/order-afk/Prosona/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/order-afk/Prosona?style=flat&labelColor=383029&color=9A3F24&label=release"></a>
  <img alt="Android 8.0 or later" src="https://img.shields.io/badge/Android-8.0%2B-4A6636?style=flat&labelColor=383029">
  <a href="LICENSE"><img alt="License: GPL-3.0-or-later" src="https://img.shields.io/badge/license-GPL--3.0--or--later-6B5B4B?style=flat&labelColor=383029"></a>
  <img alt="INTERNET permission: none" src="https://img.shields.io/badge/INTERNET%20permission-none-4A6636?style=flat&labelColor=383029">
  <img alt="100% offline" src="https://img.shields.io/badge/100%25-offline-4A6636?style=flat&labelColor=383029">
</p>

<p align="center">
  <a href="https://github.com/order-afk/Prosona/releases/latest"><b>Download Android APK</b></a>
  &nbsp;·&nbsp; <a href="#install-and-get-started">Install & get started</a>
  &nbsp;·&nbsp; <a href="#privacy-and-security">Privacy & security</a>
  &nbsp;·&nbsp; <a href="#under-the-hood">Under the hood</a>
</p>

---

**Prosona** is a free, open-source **Android EPUB & PDF reader** with a calm, reading-first identity. Its name says what it
does: **prose** on a quiet, distraction-free page; **sona**, optional neural sound made on your device; and **persona**,
an offline cast that can give each character in a play or novel a voice of its own. The page always comes first, and
listening is there whenever it helps: for visual comfort, for reading with low vision or dyslexia, for hands-free
listening on the move, or for following along in English and Turkish. No account, no ads, and no internet connection
required.

<table align="center">
  <tr>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/04-reader-themes.png" width="260" alt="The reader in Paper, Night and AMOLED themes side by side: a Frankenstein passage in Literata with the spoken sentence highlighted, the brightness strip and the listening bar"><br><sub><b>Reader · 3 Themes</b><br>Paper, Night & AMOLED, synced highlight</sub></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/01-now-themes.png" width="260" alt="The Now tab in Paper, Night and AMOLED app themes side by side: Continue listening for Hamlet, Today goal ring and On your desk"><br><sub><b>Now · 3 App Themes</b><br>Continue reading or listening, daily goal</sub></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/07-voice-cast-amoled.png" width="260" alt="The voice cast for Hamlet in the AMOLED theme: Multi-voice, Single voice and Use default, Skip spoken character names, and characters with gender, age and line badges, each with their own voice"><br><sub><b>Voice cast · AMOLED</b><br>Optional offline multi-voice audio</sub></td>
  </tr>
</table>

<details>
<summary><b>More screenshots (6 additional views)</b></summary>

<table align="center">
  <tr>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/02-library-night.png" width="260" alt="The Library tab in the Night theme: book covers with status filters, an Add book button and the Hamlet mini-player"><br><sub><b>Library · Night</b><br>Covers, shelves, status filters, mini-player</sub></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/05-reader-black.png" width="260" alt="The reader in the Black theme: a Dorian Gray passage with the spoken sentence highlighted, the brightness strip with its sun toggle on Auto, and the page row"><br><sub><b>Reader · Black</b><br>True black, 1% brightness strip, Auto sun</sub></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/06-contents.png" width="260" alt="The Contents sheet for Hamlet: Chapters, Bookmarks and Quotes tabs over the play's expandable table of contents"><br><sub><b>Contents</b><br>Expandable chapters, Bookmarks, Quotes</sub></td>
  </tr>
  <tr>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/08-listening.png" width="260" alt="The Listening sheet: Quality or Eco, a voice picker, Multi-voice or Single voice, a voice cast of 33 characters, speed and sleep timer"><br><sub><b>Listening</b><br>Quality or Eco, voices, speed, sleep timer</sub></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/09-quotes.png" width="260" alt="Bookmarks and Quotes: saved quotes from Frankenstein, Moby-Dick and Hamlet, each with a note and the date it was saved"><br><sub><b>Bookmarks & Quotes</b><br>Saved passages with your own notes</sub></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/03-journal.png" width="260" alt="The Journal tab: current and longest streak, listening and reading time, the daily goal, Bookmarks and Quotes, and the December activity calendar"><br><sub><b>Journal</b><br>Reading & listening time, streaks, calendar</sub></td>
  </tr>
</table>

</details>

> [!NOTE]
> **Standalone reader, not a bookstore or screen reader.** Prosona includes no preloaded books and sells none—you
> open your own DRM-free EPUB and text-based PDF files (see [free public-domain libraries below](#install-and-get-started)). Voice
> models are completely optional; you can use Prosona purely as an e-reader without installing any audio package.

---

## Install and get started

1. **Install the Android app.** Open the [latest release](https://github.com/order-afk/Prosona/releases/latest) and
   download `prosona-*-release.apk` (~40 MB; requires Android 8.0 or later on 64-bit ARM). Tap the downloaded APK to
   install.
   *Because Prosona is distributed directly on GitHub rather than Google Play, Android will show its standard "Install
   unknown apps" prompt once during setup. A `.sha256` checksum is published alongside every release for verification.*

   *Coming from Dinle?* Prosona was called Dinle up to v1.5.3. It has a new app id (`app.prosona`), so it
   installs next to Dinle instead of updating it. In Dinle, export a backup (**Settings → General → Backup and
   restore**), then restore that `.dinle.json` or `.dinle.zip` in Prosona; once everything is there, you can uninstall
   Dinle.
2. **Open your first book.** Tap **Add book** and select any DRM-free `.epub` or text-based `.pdf` file on your device—reading works
   immediately with no extra setup.
   *Need a book to try right away?* Free, legal, DRM-free classics in EPUB format are available from:
   - [Standard Ebooks](https://standardebooks.org) — carefully typeset public-domain literature in English
   - [Project Gutenberg](https://www.gutenberg.org) — 70,000+ free public-domain books (choose EPUB3)
   - [Wikisource](https://wikisource.org) — multilingual literary works downloadable as EPUB
3. ***(Optional)* Add an offline voice for listening.** If you want Prosona to read aloud, open **Settings → Manage
   voice packages → Open download page** to visit the
   [sherpa-onnx voice models](https://github.com/k2-fsa/sherpa-onnx/releases/tag/tts-models) page in your browser,
   download a package, then tap **Add voice** back in Prosona:
   - **Main voice:** `sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2` (10 natural voices, English and Turkish)
   - **Lighter voice (optional):** a Piper voice such as `vits-piper-tr_TR-fettah-medium.tar.bz2` (Turkish) or a
     `vits-piper-en_*` voice (English), used automatically while the phone is warm

   *This is the only step that uses the internet, and it happens in your browser—never inside Prosona.*

---

## Reading first, listening when you want it

### Calm, focused reading

- **Pages or scroll, one clean page bar.** Flip pages horizontally or scroll vertically. Both share the same compact
  row at the bottom (`‹ 12 ───●─── 42 / 158`): drag to scrub, tap the counter to jump to any page, or tap `‹ 12` to
  return where you came from.
- **Typography and accessibility.** Fourteen built-in reading fonts—including Literata, Merriweather, **Atkinson
  Hyperlegible Next**, and **OpenDyslexic**—plus your own `.ttf` or `.otf` fonts (up to 15 MB each), adjustable text
  size and line spacing, and proper line breaks for plays, cast lists, and poetry.
- **App and reader themes.** Let the app theme follow your phone or set it yourself (**System, Paper, Night,
  AMOLED**), and pick from five reader themes (**Auto, Paper, Sepia, Night, Black**). AMOLED and Black are true black
  for OLED screens.
- **In-reader brightness control.** One tap on the sun icon switches between automatic and manual brightness; manual
  goes down to 1 % for night reading, and light and dark themes remember their own level—without ever asking for
  system settings permissions.
- **Structured navigation.** Expandable EPUB tables of contents and PDF outlines (or 15-page sections), offline full-text search (with Turkish `İ/i`, `I/ı`
  folding, so `isik` also finds `ışık`), bookmarks, and annotated quotes.

### Listening as an enhancer & accessibility layer

> *"I found that these people possessed a method of communicating their experience and feelings to one another
> by articulate sounds."*\
> — Mary Shelley, *Frankenstein* (Chapter 12)

Audio in Prosona is designed to support reading, not replace it. Switch effortlessly between reading and listening:
take a break from the screen, pair the text with a voice for low-vision or dyslexia support, keep a book going while
walking or commuting, or use synced read-along to deepen focus and language comprehension.

- **Synced sentence highlighting.** The active highlight advances when you actually hear each sentence—Bluetooth
  latency included—keeping text and audio in sync.
- **Long-press any sentence** and choose *Listen from here* to start there. Scroll ahead freely and tap *Return to
  audio* whenever you want to snap back.
- **Flexible pacing (0.8×–1.5×).** Slow down narration when reading in a second language, or speed up familiar prose.
- **Natural rhythm.** Choose **Calm**, **Natural**, or **Brisk**; pauses adapt to headings, paragraphs, questions,
  ellipses, and dialogue.
- **English and Turkish care.** Handles abbreviations, Turkish numbers, and contextual Roman numerals cleanly, plus
  a custom pronunciation dictionary (global or per-book) with built-in starter packs.
- **Hands-free controls.** Full Bluetooth, lock-screen, and notification playback controls (skip by sentence) and a
  sleep timer (5–60 minutes with gentle fade-out, or end of chapter).

### Sona and Persona: one narrator or a full cast

> *"To be, or not to be, that is the question."*\
> — William Shakespeare, *Hamlet* (Act III, Scene I)

**Sona**, the default, lets one narrator read the whole book. Switch a play or novel to **Persona** and Prosona gives
each character a distinct voice while the narrator reads the rest—entirely offline. It detects speakers from play cues
or dialogue attribution and matches them across ten voices by gender and age. You remain in control: lock any voice,
merge aliases, or skip spoken character names in plays.

- **Automatic heat protection.** The main voice (Supertonic 3) delivers ten natural EN/TR voices and powers Persona
  casts. If the phone gets hot, an installed lighter voice (Piper) reads for a while; your main voice and Persona cast
  return on their own once it cools down. There is no switch to manage.
- **Zero reloading between speakers.** Switching characters changes only the speaker ID on the loaded model, so
  dialogue flows from line to line without stalls.

### Your library, fully yours

> *"Once you learn to read, you will be forever free."*\
> — attributed to Frederick Douglass

- **Organized shelves.** Cover or spine views, *Reading / Up Next / Finished* filters, and custom shelves.
- **Reading & listening Journal.** Daily minutes, gentle goals, and activity history kept strictly on your device.
- **Portable notes.** Export bookmarks and annotated quotes as plain text or Markdown anytime.
- **Local backups you control.** Export everything as `.prosona.json` (or `.prosona.zip` including your EPUB and PDF files).
  Restoring merges safely in a single transaction and never deletes existing data; Dinle's `.dinle.*` backups restore
  too.

---

## Privacy and security

Prosona's privacy does not rely on a toggle or a promise—it is enforced by Android itself.

- **Cannot access the internet.** The app does not declare the `INTERNET` permission, and Media3's
  `ACCESS_NETWORK_STATE` permission is explicitly stripped at build time. The operating system blocks any network
  activity.
- **No broad file access.** Prosona never requests storage permissions. Every EPUB, PDF, font, voice pack, or backup is
  opened strictly through Android's system file picker (Storage Access Framework), so the app only sees the exact file
  you pick.
- **No trackers, ads, or Play telemetry.** Zero analytics or crash-reporting SDKs, Google Play's `dependenciesInfo`
  signing block is disabled in release APKs, and Android cloud backup is off (`allowBackup="false"`).
- **Verifiable open source.** Licensed under GNU GPL v3.0 or later—anyone can inspect the source code, build it from
  scratch, or verify release APKs with their published SHA-256 checksums.

These four permissions are all Prosona requests:

| Permission | Why Prosona needs it |
|---|---|
| `FOREGROUND_SERVICE` | Keeps audio playback running as a media service while the screen is off. |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Required service type on Android 14+ for media playback. |
| `WAKE_LOCK` | Partial wake lock held only while playing, buffering, or preparing so sentences are not cut off. |
| `POST_NOTIFICATIONS` | Displays the playback controls notification (Android 13+ asks before allowing). |

Not requested: `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`,
`MANAGE_EXTERNAL_STORAGE`, or `WRITE_SETTINGS`. Release builds also declare AndroidX's internal
`app.prosona.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, which guards internal broadcasts and grants no external access.

Read the full privacy policy in [`PRIVACY.md`](PRIVACY.md).

---

## The idea behind Prosona

In the spirit of Hemingway's *The Old Man and the Sea*: **Prosona is the fishing rod, you bring the bait, and the catch
is yours.**

The name follows the same idea. *Prose* is the book you bring; *sona*, after the Latin *sonare* (to sound), is the voice
the rod can add when you ask for it; and *persona*, the Latin word for the mask an actor spoke through, is the cast that
lets each character speak for themselves. The tool stays in the background; what you take from the book is yours.

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/metaphor-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/metaphor-light.svg">
    <img alt="Three cards. The fishing rod: Prosona, a calm EPUB reader with optional offline neural voices. Plus the bait: your DRM-free EPUBs, and voice packs only if you want to listen. Gives the catch: meaning, through focused reading and synced listening when you want it. Prosona bundles and sells no books and is not a screen reader." src="docs/assets/metaphor-light.svg" width="100%">
  </picture>
</p>

---

## Under the hood

*For developers and technical reviewers.*

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/architecture-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/architecture-light.svg">
    <img alt="Prosona's architecture. Your EPUBs, voice packs, fonts and backups come in through Android's file picker. Inside the app sandbox, the :core text pipeline feeds offline neural TTS (EngineManager with Supertonic 3 Quality and Piper Eco, paced by ResourceGovernor), which feeds playback (PlaybackEngine to AudioTrack, synced highlight, media session, sleep timer). Data lives in filesDir, DataStore and Room v5. The internet is outside: the app has no INTERNET permission." src="docs/assets/architecture-light.svg" width="100%">
  </picture>
</p>

The codebase is split into two modules:

- **`:core`** is pure Kotlin on the JVM with zero `android.*` dependencies. It cleans text-based PDFs (de-hyphenation, headers/footers, outlines) and parses EPUB XHTML with preserved
  `<br/>` line breaks (`XhtmlBlockExtractor`), cleans and segments text deterministically (`TextCleaner`,
  `Segmenter`), prepares speech (`SpeechNormalizer`, `PronunciationReplacer`), detects speakers (`BookCastAnalyzer`,
  `VoiceCastAssigner`), performs offline search (`BookTextSearcher`), and implements the zero-dependency backup codec
  (`BackupJson`). Normalisation writes only to a separate `speakText`, keeping page text and stored offsets invariant.
- **`:app`** contains the Android layer: Jetpack Compose & Material 3, Room (`v5`), DataStore, `sherpa-onnx` behind a
  single `EngineManager`, and an `AudioTrack` driven by the actor-based `PlaybackEngine` and exposed via Media3.

| Verified for v1.7.0 | |
|---|---|
| Version | 1.7.0 (`versionCode = 16`) · application id `app.prosona` |
| Android | `minSdk 26` (Android 8.0) · `targetSdk 36` · `compileSdk 37.1` |
| ABI · APK size | `arm64-v8a` · ~42 MB (release, R8 enabled) |
| Database | Room schema version 5 |
| Text pipeline | `TEXT_PIPELINE_VERSION = 2` |
| Unit tests (JVM) | 1,614 passing: 618 in `:core`, 996 in `:app` |
| Instrumented tests | 24 `@Test`s, run on an emulator in CI: `MigrationTest` (8), `PdfBoxDocumentReaderTest` (8), `DaoTest` (6), `BackupRollbackTest` (2) |
| Android Lint | 0 errors |
| Packaging | 16 KB page-aligned (`zipalign -c -P 16 4`), `dependenciesInfo` disabled |
| Speech runtime | `sherpa-onnx 2.0.3` and `piper-phonemize 1.6.1`, vendored AARs |
| Network permissions | None |

Design notes live in [`docs/PLAN.md`](docs/PLAN.md), and per-release specifications live in [`docs/specs/`](docs/specs/).

<details>
<summary><b>Main voice and lighter voice, side by side</b></summary>

| | **Main voice** | **Lighter voice** |
|---|---|---|
| Model | Supertonic 3 (int8, sherpa-onnx package) | Piper (VITS) |
| Sample rate | 44.1 kHz | 22.05 kHz |
| Voices | 10, in one model that speaks English and Turkish | One model per language, e.g. `tr_TR-fettah-medium` |
| Persona cast | Yes | No (single voice) |
| Threads | 2, fixed while the engine is loaded | 1, at background priority |
| Speed on reference phone | RTF 0.37–0.49 (2.0–2.7× faster than real time) | Lighter; no device figure published |
| Read-ahead buffer | 20–60 s | 8–20 s |
| Weights licence | BigScience OpenRAIL-M | Each voice's own `MODEL_CARD` |

RTF (real-time factor) is synthesis time divided by audio duration; below 1 means synthesis stays ahead of playback.
Both engines run through `sherpa-onnx` and its bundled ONNX Runtime. `EngineManager` keeps one engine in memory at a
time on a dedicated thread; changing speakers or flow steps never reloads the model.

</details>

<details>
<summary><b>Thermal stability without degrading audio: ResourceGovernor</b></summary>

The read-ahead buffer acts as the thermal budget. `ResourceGovernor` watches runway rather than a fixed timer: when
the phone warms up, it inserts silent cooldown pauses between syntheses while at least 30 s is buffered, which is
inaudible. It lowers flow steps (5 → 4 → 3) only if the buffer is genuinely draining, without reloading the
model. When the phone stays severely hot for 30 s (or at once at critical heat), or when the main voice still cannot
keep up at three steps, Prosona switches to an installed lighter voice at the next sentence. This safety net is always
on and has no switch. After a heat switch, once the phone has stayed cool for two minutes, the main voice (and any
Persona cast) returns at a sentence start; heat that comes back soon after doubles the next cool-down, up to 16
minutes. After a keep-up switch, the main voice is tried again the next time you play. None of this changes your saved
settings.

</details>

<details>
<summary><b>Backup and restore, in detail</b></summary>

*Settings → General → Backup and restore.*

- **`.prosona.json`** (default): library metadata, reading positions, shelves and statuses, Journal history, bookmarks
  and quotes, pronunciation rules, voice-cast locks/merges, and app/reader preferences. Books are matched across
  devices by the SHA-256 hash of their EPUB or PDF file.
- **`.prosona.zip`** (optional, *Include book files*): everything above plus the EPUB/PDF files and your custom fonts
  (stored without recompression). Voice packages are never included.
- **Merge-first, never destructive.** A preview displays file contents before writing. Newer records win and
  duplicates are recognised, all inside a single Room transaction that rolls back atomically on error.
- **EPUB pending.** Restoring a `.prosona.json` on a fresh phone shows each book with its saved progress and an *EPUB
  pending* badge; importing the same EPUB or PDF later reconnects all data in place by hash.
- **Backups from Dinle.** A `.dinle.json` or `.dinle.zip` made by Dinle (v1.5.3 and earlier) uses the same format and
  restores as it is. Restore tells JSON from ZIP by the file's first bytes, never by its name.

</details>

<details>
<summary><b>Build and test</b></summary>

Requires JDK 17+ (tested on 21) and the Android SDK (`android-37.1`, build-tools `36.1.0`). No NDK is needed—native
libraries are prebuilt in `app/libs/`. Configure the SDK via `ANDROID_HOME` or `local.properties`
(`sdk.dir=/path/to/android-sdk`). Versions are pinned in `gradle/libs.versions.toml`.

```bash
# Unit tests: 1,614 total (618 :core, 996 :app)
./gradlew :core:test :app:testDebugUnitTest

# Lint
./gradlew :app:lintDebug

# Clean release build (R8 enabled)
./gradlew :app:clean :app:assembleRelease -Pksp.incremental=false
```

Instrumented tests (24: Room migrations, DAOs, restore rollback, PDF reading) need an emulator or a phone:
`./gradlew :app:connectedDebugAndroidTest`. The debug APK packages `x86_64` native libraries next to `arm64-v8a`, so
it also installs on an x86_64 emulator. Keystores (`*.jks`, `*.keystore`) and `local.properties` are git-ignored;
never commit them.

GitHub Actions runs five workflows; only publishing a release or the dependency graph gets write access:

- **Prosona CI** (pull requests, and pushes to `main` and working branches): `scripts/qa-gate.sh`, which checks the
  offline-only manifest, the pure-JVM `:core` and the Room v5 lock, then runs both unit-test suites and Android Lint.
- **Prosona Android Integration** (pull requests and pushes to `main` that touch data, backup, import, `:core`,
  schemas or the build; weekly; or by hand): the instrumented suite on an x86_64 emulator, API 36 by default and
  API 26 + 36 on the weekly run.
- **Prosona Supply Chain Audit** (pull requests and pushes to `main` that touch `app/libs/`, `licenses.md` or the
  build; weekly; or by hand): blocks on a vendored AAR whose SHA-256 differs from `licenses.md` or an untrusted
  Gradle Wrapper, submits the dependency graph for PR dependency review, and reports OSV advisories without failing.
- **Prosona Release** (`v*` tags or by hand): the QA gate, then an R8 release build that is signed, verified and
  published with its `.sha256`.
- **F-Droid source build** (by hand): rebuilds the native libraries from source in place of the vendored AARs, then
  tests, lints and verifies the release APK.

The README's images are made from code. The SVGs in [`docs/assets/`](docs/assets/) are written by
[`scripts/readme_svgs/build.py`](scripts/readme_svgs/build.py) (`python3 scripts/readme_svgs/build.py`; edit the copy in
its modules, not in the SVGs), and the framed screenshots by [`scripts/frame_screenshots.py`](scripts/frame_screenshots.py)
(see [`docs/screenshots/README.md`](docs/screenshots/README.md)). The store images in `fastlane/metadata/android/` come
from [`scripts/store_assets/build.py`](scripts/store_assets/build.py).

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
# (plus app.prosona.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION from AndroidX)
$BT/aapt2 dump permissions "$APK"

# Sign with your own key before installing
$BT/apksigner sign --ks your-release-key.jks --out prosona.apk "$APK"
```

</details>

<details>
<summary><b>Credits and licences</b></summary>

Prosona stands on the work of others:

- [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) by k2-fsa (Apache-2.0), with Microsoft's
  [ONNX Runtime](https://github.com/microsoft/onnxruntime) inside (MIT).
- [piper-phonemize](https://github.com/csukuangfj/piper-phonemize) and [espeak-ng](https://github.com/espeak-ng/espeak-ng)
  (GPL-3.0), the phonemizer behind the Piper voices.
- Reading fonts under the SIL Open Font License 1.1: [Literata](https://github.com/googlefonts/literata), Merriweather,
  Source Serif 4, Lora, Source Sans 3, PT Sans, Noto Sans, Atkinson Hyperlegible Next, OpenDyslexic, Roboto Mono,
  Source Code Pro, Alice and Comfortaa. Roboto is the phone's own system font; Prosona bundles no copy.
- Material Icons by Google (Apache-2.0), a subset redrawn as Android vector drawables.
- AndroidX, Jetpack Compose, Media3, Room, DataStore, Kotlin and kotlinx.coroutines (Apache-2.0); jsoup (MIT); Apache
  Commons Compress (Apache-2.0).

Exact versions, sources and checksums are in [`app/src/main/assets/licenses.md`](app/src/main/assets/licenses.md),
which the app also shows under **Settings → Licenses**.

**Voices are not part of Prosona** and are not covered by its licence. Supertonic 3 (Supertone Inc.) is under the
BigScience OpenRAIL-M licence, which forbids impersonating real people and asks you to disclose machine-generated
speech when you share it. Each Piper voice carries its dataset's licence in its `MODEL_CARD`: `tr_TR-fettah-medium`
is CC0, while `tr_TR-dfki-medium`, for example, is non-commercial only.

</details>

## License

Copyright © the Prosona contributors (Prosona was called Dinle up to v1.5.3). Prosona is free software: you can
redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software
Foundation, either version 3 of the License, or (at your option) any later version. It comes with no warranty; see
[`LICENSE`](LICENSE) for the full text.
