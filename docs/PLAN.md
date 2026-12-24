# Dinle: Engineering Plan for an Offline EN/TR EPUB Reader with Neural TTS

*Plan v1 · December 2026 · external facts checked Dec 2026 (see §1.3)*

**Working name:** "Dinle" (Turkish for "listen"), package `app.dinle`. To rename it, change it once in Phase 1, before any other code exists.

**How to use this file:** put it at `docs/PLAN.md` and `CLAUDE.md` at the repo root. Run each phase in a fresh Claude Code session by pasting its handoff prompt (§4). The executor reads only the sections that prompt names. Sections 1–3 are the spec, and §4 holds the scope for each phase.

---

## 1. Tech Stack & Lean Architecture Decisions (ADR)

### 1.1 Decisions

| # | Area | Decision | Why (low boilerplate · FOSS · maintainability) |
|---|------|----------|------------------------------------------------|
| A1 | Language / UI | Kotlin 2.x, Jetpack Compose + Material 3, single Activity | Declarative UI; no XML or Fragments. |
| A2 | Modules | **Two**: `:core` (pure Kotlin/JVM) + `:app` (Android) | The module boundary keeps the text pipeline and contracts Android-free, so they run as plain JVM unit tests in seconds. That is the cheapest feedback loop for the executor. More modules would only add Gradle boilerplate. |
| A3 | DI | Manual `AppContainer` built in `DinleApp` | No KSP or annotation processing for DI, and every edge stays explicit. That suits an LLM executor: nothing is hidden. |
| A4 | Navigation | Hand-rolled back stack: `SnapshotStateList<Route>` + `BackHandler` (~40 lines) | Four screens don't justify a navigation library, and owning the back stack avoids API guesswork. |
| A5 | Async / state | Coroutines + `StateFlow`. One ViewModel per screen. Playback is a **single actor** (one coroutine consuming a command `Channel`) | Serializing commands removes play/skip/switch races by construction. |
| A6 | Persistence | Room (books, chapters, positions, models) + DataStore Preferences (settings) | Standard and well documented. Room's KSP is the only annotation processor in the app. |
| A7 | EPUB | **Custom parser in `:core`**: `java.util.zip.ZipFile` + **Jsoup** (MIT) for both XHTML and OPF/NCX (`Parser.xmlParser()`) | Readium's navigator renders HTML in a WebView, which makes the sentence ↔ scroll mapping (the hardest requirement) indirect and fragile. A native text model gives exact character offsets, so the highlight, the TTS position and the scroll position share one coordinate system. Trade-off accepted: no CSS fidelity, images or tables (audiobook-first). |
| A8 | TTS runtime | **sherpa-onnx** (Apache-2.0) as the only native dependency. It runs Supertonic 3 (supported since 1.13.2; Kotlin API) and Piper/VITS (espeak-ng front end) on its bundled ONNX Runtime | The alternative, raw `onnxruntime-android`, would mean re-implementing Supertonic's 4-graph flow-matching loop **and** a JNI wrapper for espeak-ng G2P for Piper. That is weeks of native work. sherpa-onnx is actively released, supports 16 KB page sizes and ships a Supertonic 3 Android demo. |
| A9 | Audio out | `AudioTrack` (MODE_STREAM, PCM16 mono) fed by our own pipeline, exposed to the system through a custom **`SimpleBasePlayer`** inside a Media3 **`MediaSessionService`** | ExoPlayer decodes media; our audio is generated, so there is nothing to decode. `SimpleBasePlayer` still gives the notification, Bluetooth/headset buttons, lock-screen controls and foreground-service management. |
| A10 | Models | **No `INTERNET` permission.** Models are imported with SAF (`.tar.bz2` via Apache Commons Compress, `.zip`, or an extracted folder). A "Get models" button opens the release page in the browser | "100 % offline" becomes something anyone can check: the manifest has no network permission. The APK stays lean. |
| A11 | Images | No image library. The cover thumbnail is decoded once at import (`BitmapFactory` with `inSampleSize`) and saved as a JPEG | One less dependency. |
| A12 | App license | **GPL-3.0-or-later** | sherpa-onnx links espeak-ng, which is GPL-3.0. Every other dependency (Jsoup MIT, ORT MIT, Commons Compress Apache-2.0, AndroidX Apache-2.0) is compatible. |
| A13 | SDK / ABI | minSdk 26, compile/target SDK 36, Java 17 toolchain. `abiFilters`: `arm64-v8a` (+ `x86_64` for debug emulator only) | API 26 brings `AudioFocusRequest` and adaptive icons. Filtering ABIs cuts the sherpa AAR's native payload by about 75 %. |
| A14 | Tests | JUnit 4 + `kotlinx-coroutines-test`. **Golden-file tests** for segmentation and normalization. Instrumented tests only for Room and, since v1.8.0, the opt-in release QA suite (A16) | Most logic lives in `:core`, so most tests are fast JVM tests. |
| A15 | Versions | Phase 1 resolves the latest *stable* version of each dependency and pins it in `gradle/libs.versions.toml`. No upgrades mid-project | Prevents version churn from costing tokens later. |
| A16 | Release QA (v1.8.0) | One Compose suite, `app/src/sharedTest`, run by Robolectric (`org.robolectric:robolectric`, with `jakarta.annotation:jakarta.annotation-api` in place of its CDDL twin) and by an emulator (`androidx.compose.ui:ui-test-junit4`, `ui-test-junit4-accessibility`; versions from the Compose BOM). Only `testImplementation` / `androidTestImplementation`; runs only with `-PreleaseQa` (`docs/qa/release-qa.md`) | 22 languages × 2 font scales, RTL and TalkBack cannot be checked by hand before each release. Nothing reaches the shipped classpath. |

### 1.2 Rejected alternatives (don't revisit)
Hilt or Koin (A3). Navigation Compose / Navigation 3 (A4). Readium (A7). ExoPlayer for TTS audio (A9). NNAPI or GPU execution providers: NNAPI is deprecated, results vary by device, and these models run well on CPU. The Android system `TextToSpeech` API: it can't give us both engines, sentence-exact callbacks and gapless control. Coil (A11). Multi-flavor builds. Performance experiments have their own list in §3.6.

### 1.3 Verified external facts (Dec 2026). They constrain the design.
- **Supertonic 3** has open weights. It covers 31 languages, **Turkish included** (`tr`), with about 99M parameters across its ONNX assets, and it runs on ONNX Runtime with no cloud calls. It outputs **44.1 kHz**. Weights are under **BigScience OpenRAIL-M** (use restrictions: no impersonation, disclosure of machine-generated content, lawful use); the sample code is MIT. **Supertone Inc. is dissolving.** Its hosted services shut down on 2026-08-31 and the upstream GitHub repo is archived. → Treat the model as frozen. Use sherpa-onnx's repackaged `sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2` and **keep your own backup copy of that archive.**
- **sherpa-onnx Supertonic runtime:** one model covers all languages. The language is chosen per call (`lang`) and the voice by `sid` from `voice.bin`. Defaults: `speed` 1.05, `num_steps` 5, internal chunk `max_len` 300 (120 for ko/ja), 0.3 s silence between internal chunks, `seed` −1 (random). The package contains `duration_predictor/text_encoder/vector_estimator/vocoder.int8.onnx`, `tts.json`, `unicode_indexer.bin` and `voice.bin`. No lexicon is needed.
- **Piper Turkish voices** come in sherpa format as `vits-piper-tr_TR-*-medium` packages (22.05 kHz). **`fettah`**: dataset **CC0**, so it is the default TR Eco voice. `dfki`: dataset CC BY-NC-SA 4.0 (non-commercial), so avoid it as the default. Check `fahrettin`'s and any EN voice's `MODEL_CARD` before recommending them.
- **Media3** 1.9+ is current. It contains the stable `SimpleBasePlayer` and the `media3-ui-compose-material3` module. Media3's automatic wake-lock handling applies to ExoPlayer only, **not** to our custom player.

---

## 2. Package Structure & Immutable Core Contracts

### 2.1 Tree (final state after Phase 5; ★ = created in Phase 1)

```
dinle/
├── CLAUDE.md ★                       docs/PLAN.md ★
├── settings.gradle.kts ★  build.gradle.kts ★  gradle.properties ★  gradle/libs.versions.toml ★
├── core/  (Kotlin/JVM — zero android.* imports)
│   ├── build.gradle.kts ★
│   └── src/main/kotlin/app/dinle/core/
│       ├── model/Contracts.kt ★ LOCKED
│       ├── tts/TtsContracts.kt ★ LOCKED
│       ├── epub/   EpubArchive.kt  OpfParser.kt  TocParser.kt  XhtmlBlockExtractor.kt  BookIndexer.kt        (P2)
│       └── text/   TextCleaner.kt  Segmenter.kt  Abbreviations.kt  SpeechNormalizer.kt  TurkishNumbers.kt   (P2)
│   └── src/test/kotlin/app/dinle/core/   ChapterTextTest ★, text/*Test (golden), epub/EpubFixtures.kt + *Test (P2)
└── app/
    ├── build.gradle.kts ★  proguard-rules.pro ★
    └── src/main/
        ├── AndroidManifest.xml ★
        ├── assets/licenses.md                                                     (P5)
        └── java/app/dinle/
            ├── DinleApp.kt ★  AppContainer.kt ★  MainActivity.kt ★
            ├── data/       db/{DinleDatabase,Entities,Daos}.kt ★  BookRepository.kt ★  PositionRepository.kt ★
            │               SettingsRepository.kt ★  ModelRepository.kt ★  ChapterTextCache.kt (P2)
            ├── importer/   EpubImporter.kt (P2)  ModelImporter.kt  ModelManifest.kt (P3)
            ├── tts/        EngineManager.kt  SherpaSupertonicEngine.kt  SherpaPiperEngine.kt  Pcm.kt (P3)
            ├── playback/   PlaybackEngine.kt  SegmentSource.kt  SynthesisPipeline.kt  AudioSink.kt  TtsPlayer.kt
            │               PlaybackService.kt  AudioFocusController.kt  WakeLockHolder.kt (P4)
            │               ResourceGovernor.kt  RunwayMonitor.kt  PacingPolicy.kt  PlayedRing.kt  SleepTimerJob.kt (P5)
            └── ui/         theme/Theme.kt ★  nav/Navigator.kt ★  library/ (★ shell, P2)  reader/ (P2, P4)
                            models/ (P3)  settings/ (★ shell, P5)
```

**Ownership rules:** `tts/EngineManager` is the **only** class that touches sherpa-onnx. `playback/PlaybackEngine` is the **only** implementation of `PlaybackController`. The UI talks only to ViewModels, and ViewModels talk to repositories and `PlaybackController`.

### 2.2 `core/src/main/kotlin/app/dinle/core/model/Contracts.kt` (LOCKED)

```kotlin
package app.dinle.core.model

import java.util.Locale

/** Bump when cleaner/extractor/segmenter output can shift offsets. Stored per book; mismatch ⇒ re-index (see §3.1). */
const val TEXT_PIPELINE_VERSION: Int = 1

/** Engine-independent segment bounds, in display chars. Identical segments for every engine ⇒ hot-switch keeps the index. */
const val MAX_SEGMENT_CHARS: Int = 240
const val MIN_SEGMENT_CHARS: Int = 12

/** First 16 lowercase hex chars of SHA-256 over the EPUB file bytes (dedupe + stable id). */
@JvmInline
value class BookId(val value: String)

enum class BookLanguage(val tag: String) {
    EN("en"),
    TR("tr");

    /** Use for every case conversion / lookup on book text. Never rely on Locale.getDefault(). */
    val locale: Locale get() = Locale.forLanguageTag(tag)

    companion object {
        fun fromTag(tag: String?): BookLanguage? {
            val t = tag?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_') ?: return null
            return entries.firstOrNull { it.tag == t }
        }
    }
}

data class Book(
    val id: BookId,
    val title: String,
    val author: String?,
    val language: BookLanguage,      // dc:language, user-overridable per book
    val chapters: List<Chapter>,     // linear spine items only, spine order
    val coverPath: String?,          // app-private JPEG thumbnail
    val textVersion: Int,            // TEXT_PIPELINE_VERSION at index time
) {
    val totalChars: Int get() = chapters.sumOf { it.charCount }
}

/** One linear spine item. [index] = position among linear spine items. */
data class Chapter(
    val index: Int,
    val href: String,                // zip entry path of the XHTML
    val title: String,               // nav/NCX title, else first heading, else "Chapter n"
    val charCount: Int,              // == ChapterText.text.length
    val startCharInBook: Int,        // prefix sum, for progress %
)

enum class BlockKind { HEADING, PARAGRAPH, QUOTE, LIST_ITEM, PREFORMATTED }

/** [start, end) into ChapterText.text. Consecutive blocks are separated by exactly one '\n'. */
data class Block(val index: Int, val kind: BlockKind, val start: Int, val end: Int)

/** Smallest unit of speech AND highlight. Never crosses a block. Engine-independent. */
data class TextSegment(
    val index: Int,                  // 0-based within chapter
    val blockIndex: Int,
    val start: Int,                  // [start, end) into ChapterText.text (display offsets)
    val end: Int,
    val speakText: String,           // language-normalized speech text (§3.2), engine-agnostic
)

/** Pure function of (EPUB bytes, chapterIndex, TEXT_PIPELINE_VERSION). Derived on demand, never persisted. */
data class ChapterText(
    val chapterIndex: Int,
    val text: String,
    val blocks: List<Block>,
    val segments: List<TextSegment>,
) {
    /** Segment containing [charOffset], else the first segment after it, else the last; -1 if no segments. */
    fun segmentIndexAt(charOffset: Int): Int {
        if (segments.isEmpty()) return -1
        var lo = 0
        var hi = segments.lastIndex
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (segments[mid].end <= charOffset) lo = mid + 1 else hi = mid
        }
        return lo
    }
}

data class SegmentRef(val chapterIndex: Int, val segmentIndex: Int)

enum class PositionSource { TTS, MANUAL, JUMP }

/**
 * The one persisted position per book. Anchored by char offset (robust to re-segmentation).
 * Segment index is always derived via ChapterText.segmentIndexAt, never stored.
 */
data class ReadingPosition(
    val bookId: BookId,
    val chapterIndex: Int,
    val charOffset: Int,             // start offset of the anchored segment when written
    val source: PositionSource,
    val updatedAtMillis: Long,
)
```

### 2.3 `core/src/main/kotlin/app/dinle/core/tts/TtsContracts.kt` (LOCKED)

```kotlin
package app.dinle.core.tts

import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.SegmentRef
import kotlinx.coroutines.flow.StateFlow

/** QUALITY = Supertonic 3 (multilingual, 44.1 kHz). ECO = Piper/VITS (one model per language, 22.05 kHz). */
enum class EngineKind { QUALITY, ECO }

/** Load-time identity of a native engine. Any field change ⇒ close() + reload. */
data class EngineProfile(
    val kind: EngineKind,
    val modelId: String,             // InstalledModel id = directory name under filesDir/models/
    val numThreads: Int,             // QUALITY default 2, ECO default 1
) {
    init { require(numThreads in 1..4) { "numThreads out of range: $numThreads" } }
}

/** Per-call knobs. Changing these never reloads a model. */
data class SynthesisParams(
    val language: BookLanguage,
    val voiceId: Int = 0,            // sherpa "sid"
    val speed: Float = 1.0f,         // 1.0 = natural pace
    val numSteps: Int = 5,           // Supertonic flow-matching steps; ignored by ECO
) {
    init {
        require(speed in 0.5f..2.0f) { "speed out of range: $speed" }
        require(numSteps in 2..10) { "numSteps out of range: $numSteps" }
    }
}

interface TtsEngine : AutoCloseable {
    val profile: EngineProfile
    val sampleRate: Int
    val languages: Set<BookLanguage>
    val voiceCount: Int

    /**
     * Blocking. Called ONLY on EngineManager's single "tts-synth" thread.
     * Returns mono PCM16 at [sampleRate], leading/trailing silence trimmed (keep 20 ms),
     * or null if [isCancelled] became true during generation.
     */
    fun synthesize(text: String, params: SynthesisParams, isCancelled: () -> Boolean): ShortArray?

    /** Idempotent. Frees native memory. Called ONLY on the "tts-synth" thread. */
    override fun close()
}

enum class PlaybackStatus { IDLE, PREPARING, PLAYING, BUFFERING, PAUSED, ENDED, ERROR }

enum class PlaybackError { NO_MODEL, MODEL_LOAD_FAILED, LOW_MEMORY, SYNTHESIS_FAILED, AUDIO_OUTPUT_FAILED }

sealed interface SleepTimer {
    data class Minutes(val minutes: Int) : SleepTimer
    data object EndOfChapter : SleepTimer
}

data class PlaybackState(
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val bookId: BookId? = null,
    val current: SegmentRef? = null, // segment AUDIBLE now (PLAYING) or last audible (PAUSED)
    val engine: EngineKind? = null,
    val bufferedMs: Long = 0,
    val error: PlaybackError? = null,
    val degraded: Boolean = false,   // ResourceGovernor lowered quality (Phase 5)
    val sleepAtMillis: Long? = null,
)

/** The single command surface for UI + MediaSession. Implemented only by playback/PlaybackEngine (actor). */
interface PlaybackController {
    val state: StateFlow<PlaybackState>
    fun play(bookId: BookId, from: SegmentRef)
    fun pause()
    fun resume()
    fun skip(deltaSegments: Int)
    fun switchEngine(kind: EngineKind)
    fun setSpeed(speed: Float)
    fun setSleepTimer(timer: SleepTimer?)
    fun stop()
}
```

**Contract rules:** these two files are written in Phase 1, verbatim, and are never edited afterwards. The one exception is incrementing `TEXT_PIPELINE_VERSION` when a text-pipeline change moves offsets. If a phase believes a contract must change, it stops and reports. It does not work around the contract. Room entities mirror the contracts in `:app` (`BookEntity`, `ChapterEntity`, `PositionEntity`, `InstalledModelEntity`) with mapper functions. They never leak into `:core`.

---

## 3. Critical Engineering Risks & Upfront Mitigations

### 3.1 Seamless audio ↔ manual-reading sync

**Failure mode:** after you toggle TTS off, the reader shows a different spot than the voice was at; or pressing play replays a paragraph or skips one; or highlights drift after an app update.

**Single coordinate system.** Everything is addressed as `(chapterIndex, charOffset)` into `ChapterText.text`. The reader renders that same string, block by block. TTS speaks `segment.speakText`, but highlights `[segment.start, segment.end)` in the *display* text. Normalization never changes display offsets.

**Determinism.** `ChapterText` is a pure function of the EPUB bytes and `TEXT_PIPELINE_VERSION`. The segmenter is our own pure Kotlin, so its output can't change with the Android version's ICU data, and segment boundaries are **engine-independent**. If `book.textVersion != TEXT_PIPELINE_VERSION`, re-index the book's chapters and map each saved position with `newOffset = old * newLen / oldLen`, snapped to the start of that segment.

**Audible-time truth.** `PlaybackState.current` changes when the segment's first frame is *audible*, not when it is written to the `AudioTrack`. `AudioSink` keeps a boundary list of `(startFrame, SegmentRef)` and polls every 40 ms with `AudioTrack.getTimestamp()`, falling back to `playbackHeadPosition`. That includes Bluetooth latency.

**Viewport anchor** (`ReaderViewModel`): the first visible block comes from `LazyListState`. Its cached `TextLayoutResult` (stored from `onTextLayout`) gives `getLineForVerticalPosition(scrollOffset)` → `getLineStart(line)` → `segmentIndexAt`. If no layout has been cached yet, use the block's first segment.

**Play-button resolution, deterministic, first match wins:**
1. `anchor`: a segment the user tapped (selection outline) → play from it, then clear it.
2. `lastSpoken = state.current ?: savedPosition.takeIf { source == TTS }`. If its block is visible in the viewport → restart from the start of that segment.
3. Otherwise → the viewport-anchor segment.

**Follow mode:** while PLAYING with follow on, if the current segment's line leaves the band from 15 % to 75 % of the viewport, call `animateScrollToItem(block, lineTop − 0.30·viewport)`. A user drag during playback (detected through the list's `interactionSource`, not programmatic scrolls) turns follow off and shows a "Return to audio" chip. Tapping the chip turns follow back on and scrolls. When playback crosses into another chapter, the reader loads it if follow is on.

**Pause behavior:** the last spoken segment keeps a dim highlight (an underline) so your eye lands on it when you switch to manual reading.

**Persistence** (`PositionRepository`): one row per book, and a single write path.
- During PLAYING, write each new audible segment as `source=TTS`, debounced 3 s.
- While not playing, a manual scroll writes the viewport anchor as `source=MANUAL` after 800 ms of scroll idle, **but only once the last spoken segment has left the viewport.** A small nudge therefore doesn't overwrite the listening position.
- `flush()` immediately on pause, stop, `onStop` of the Activity, and `onDestroy` of the service.

**Restore:** when a book opens, scroll so that the saved segment's line sits 48 dp below the top.

**Test:** unit-test the resolution rules as a pure function `resolvePlayStart(anchor, lastSpoken, visibleBlocks, viewportAnchor)`.

### 3.2 EN & TR normalization and segmentation

**Failure modes:** the Turkish-I bug (`"TITLE".toLowerCase()` on a Turkish device gives `"tıtle"`); decomposed Unicode (`s`+U+0327) that Supertonic's `unicode_indexer` can't map; false sentence breaks at `Dr.`, `vb.`, `1. Dünya`; quote attribution split off its quote; segments so long they make the first audio slow.

**`TextCleaner`** (applied to the *display* text, so offsets are post-clean):
1. Normalize to NFC (`java.text.Normalizer`).
2. Remove U+00AD, U+200B–U+200D, U+2060 and U+FEFF.
3. Turn U+00A0, U+202F and tabs into spaces.
4. Collapse runs of whitespace inside a block to one space, and trim each block.

**`XhtmlBlockExtractor`:**
- Blocks are `h1–h6, p, blockquote, li, pre, dt, dd`, plus any `div` or `section` whose text sits directly in it.
- Skip `script, style, nav, aside[epub:type~=footnote|endnote], a[epub:type=noteref]` and `sup` elements that hold only digits or `*`.
- Turn `<br>` into a space.
- Drop images.
- Drop empty blocks.

**`Segmenter`** (pure, per block; blocks are hard boundaries):
1. **Candidate break:** after `.`, `!`, `?`, `…` or `...`, plus any closing characters `"”’»)]`, when whitespace follows **and** the next character is an uppercase letter (`Char.isUpperCase()`, which covers Ç Ğ İ Ö Ş Ü), an opening quote `"“«‘`, a dash `—` or `–`, or a digit.
2. **Suppress the break if** any of these hold:
   - the token before the dot, lowercased with `language.locale`, is in that language's `Abbreviations` set;
   - the token is a single uppercase letter (initials: `J. R. R.`);
   - **TR only:** the token is all digits (ordinal `1. Dünya Savaşı`), unless it ends the block;
   - an ellipsis is followed by a lowercase letter.
3. A closing quote followed by a lowercase word (`"Gel!" dedi.`, `"Stop!" she cried.`) never breaks.
4. **Length shaping:** split any piece longer than `MAX_SEGMENT_CHARS` at the last `; : , — –` before the limit, else at the last space. Merge any piece shorter than `MIN_SEGMENT_CHARS` into the next piece in the same block, if the result is ≤ `MAX_SEGMENT_CHARS`. 240 chars keeps Supertonic below its 300-char internal chunking (one chunk means predictable latency and no internal 0.3 s gaps) and keeps Piper's first audio under about 1 s at Eco speeds.

**`SpeechNormalizer`** (language-level and engine-agnostic; it produces `speakText`):
- Curly quotes become straight quotes; dashes become `", "`; `…` becomes `...`; `[12]`-style markers are removed.
- Abbreviations are expanded:
  - **TR:** Dr.→Doktor, Prof.→Profesör, Doç.→Doçent, Av.→Avukat, Sn.→Sayın, bkz.→bakınız, vb.→ve benzeri, vs.→vesaire, örn.→örneğin, M.Ö.→milattan önce, M.S.→milattan sonra, Hz.→Hazreti, Cad.→Caddesi, Sok.→Sokağı, Mah.→Mahallesi.
  - **EN:** Mr.→Mister, Mrs.→Missus, Ms.→Miz, Dr.→Doctor, Prof.→Professor, e.g.→for example, i.e.→that is, etc.→et cetera, vs.→versus, Jr.→Junior.
- **TR numbers** (`TurkishNumbers`, so Supertonic and Piper say them identically):
  - cardinals up to 10¹²;
  - TR thousands dots (`1.000.000` → *bir milyon*);
  - decimal comma (`3,5` → *üç virgül beş*);
  - percent (`%50` → *yüzde elli*);
  - ordinals (`3.` + space → *üçüncü*);
  - times `hh:mm` / `hh.mm` (*on otuz*);
  - an apostrophe suffix is appended as written (`1914'te` → *bin dokuz yüz on dörtte*; `3'üncü` → *üçüncü*).
- EN digits pass through unchanged; both engines read them.

**Locale invariant:** every case conversion uses `lowercase()` / `uppercase()` (locale-invariant in Kotlin) or `lowercase(language.locale)`. Java `toLowerCase()` with no locale and `String.format` with no locale are banned. Lint's `DefaultLocale` check is an error.

**Golden tests** (`core/src/test/resources/golden/*.txt`, one expected segment per line). Required before any UI work:

| Lang | Input | Expected segments |
|---|---|---|
| EN | `Mr. Smith arrived at 5 p.m. on Friday. He left.` | 2 |
| EN | `"Stop!" she cried. "Now."` | `"Stop!" she cried.` · `"Now."` |
| EN | `J. R. R. Tolkien wrote it. It sold well.` | 2 |
| EN | `It was late... Then the door opened.` | 2 |
| EN | `He was born in 1990. The war ended.` | 2 |
| TR | `Dr. Ayşe geldi. Prof. Dr. Kaya ise gelmedi.` | 2 |
| TR | `1. Dünya Savaşı 1914'te başladı.` | 1 |
| TR | `— Gel buraya! dedi annem. — Hayır, gelmem.` | 2 |
| TR | `Kitap, defter vb. şeyler aldık. Sonra döndük.` | 2 |
| TR | `Saat 10.30'da buluştuk.` | 1 |
| TR | `«Neden?» diye sordu.` | 1 |
| TR | `İstanbul'a gittik... Orada kaldık.` | 2 |
| TR | NFD input `şehir` | display text == NFC `şehir` |

Normalizer goldens: `%50` → `yüzde elli`; `1923` → `bin dokuz yüz yirmi üç`; `3. kez` → `üçüncü kez`; `Doç. Dr.` → `Doçent Doktor`.

### 3.3 Gapless background playback

**Failure modes:** gaps or stutters between sentences; playback dies with the screen off or in Doze; Bluetooth buttons don't work; the process gets frozen while it waits for the first synthesis.

**Pipeline** (built in Phase 4):

```
PlaybackEngine (actor, Main.immediate)
   │ commands: Play/Pause/Resume/Skip/SwitchEngine/SetSpeed/Stop/Sleep
   ├─ SegmentSource  — book-level iterator over (chapter, segment); loads next ChapterText via ChapterTextCache (LRU 3); skips empty chapters
   ├─ SynthesisPipeline (producer, runs on EngineManager's "tts-synth" thread)
   │     loop: while bufferedMs < HIGH_WATER → synthesize next → Channel<PcmChunk>(UNLIMITED, bounded by watermark logic)
   │           then suspend until bufferedMs < LOW_WATER   (burst-then-idle; lets CPU sleep and cool)
   └─ AudioSink (dedicated "tts-audio" thread, THREAD_PRIORITY_AUDIO)
         AudioTrack MODE_STREAM, PCM16 mono, rate = engine.sampleRate, buffer = 4× getMinBufferSize
         writes chunk PCM + generated silence gap; tracks (startFrame, SegmentRef) → emits audible-segment events
```

- **Epoch fencing:** every Skip, SwitchEngine, SetSpeed or Play-from increments `epoch`. Each `PcmChunk(epoch, ref, pcm, endsBlock, isHeading)` carries its epoch, and the sink drops stale epochs. The producer's `isCancelled` lambda checks `epoch != myEpoch`, which is read before and after each engine call. A running native call cannot be interrupted: sherpa calls back once, when the text is done, and Supertonic ignores the answer, so a superseded call runs to its end and its audio is dropped. There is **one restart path**, `restartAt(ref)`: epoch++ → `sink.pauseAndFlush()` (silence at once; rebase the frame counter) → `producer.cancelAndJoin()` (waits for a running call) → start the producer at `ref`. Stop, the sleep timer and the idle release (`halt()`) use the same order. Speed and engine changes reuse it, so the current sentence restarts from its beginning.
- **Watermarks:** QUALITY low 20 s / high 60 s; ECO low 8 s / high 20 s. Buffered audio is PCM16: 60 s at 44.1 kHz is about 5.3 MB.
- **Gaps** come from the sink, not the model: 180 ms after a sentence, 450 ms at the end of a block, 700 ms after a heading, multiplied by the user's pause scale (0.5–2×). Model output is trimmed of silence below about −40 dBFS (|s| < 328), keeping 20 ms of padding, so gaps stay uniform.
- **Underrun:** an empty queue while `playWhenReady` is true → `BUFFERING` (not PAUSED), keeping the foreground service and the wake lock.
- **Media3 wiring:** `TtsPlayer : SimpleBasePlayer` mirrors `PlaybackController.state` in `getState()` and calls `invalidateState()` on every change.
  - Commands: `PLAY_PAUSE`, `SEEK_TO_NEXT` / `SEEK_TO_PREVIOUS` → `skip(±1)`, `STOP`.
  - Media items: one per chapter, duration `C.TIME_UNSET` (no fake seek bar). Metadata: album = book, artist = author, title = chapter, artwork = cover. It updates **per chapter**, not per sentence (avoids notification churn).
  - Player state map: PREPARING/BUFFERING → `STATE_BUFFERING`; PLAYING/PAUSED → `STATE_READY` with `playWhenReady` true/false; ENDED → `STATE_ENDED`; IDLE/ERROR → `STATE_IDLE` (+ `PlaybackException` for ERROR).
  - `PlaybackService : MediaSessionService` owns the `MediaSession(TtsPlayer)`. Media3 handles the media-style notification, starting and stopping the foreground service, and media-button routing. Headset double/triple-press is handled by Media3 itself.
  - Manifest: `foregroundServiceType="mediaPlayback"`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `WAKE_LOCK`, `POST_NOTIFICATIONS` (requested at first play).
- **Process topology:** the UI calls `PlaybackController` directly (same process), and `MainActivity` keeps a `MediaController` connected so the service exists. Bluetooth and the notification go MediaSession → `TtsPlayer` → `PlaybackController`. Both paths converge on the one actor.
- **Audio focus** (`AudioFocusController`): `AudioAttributes(USAGE_MEDIA, CONTENT_TYPE_SPEECH)`, `AUDIOFOCUS_GAIN`, `setWillPauseWhenDucked(true)` (speech should pause, not duck).
  - Transient loss → pause, and auto-resume on gain if the loss lasted under 5 min.
  - Permanent loss → pause.
  - `ACTION_AUDIO_BECOMING_NOISY` → pause; the receiver is registered only while PLAYING.
- **Doze and screen off:** being a real foreground service while active is what keeps playback alive.
  - Report `STATE_BUFFERING` + `playWhenReady=true` from the moment Play is pressed, including engine load. Otherwise Media3 won't start the foreground service, and Android 14+'s cached-app freezer will stall synthesis.
  - `WakeLockHolder`: one `PARTIAL_WAKE_LOCK` ("dinle:tts"), held only in PLAYING/BUFFERING/PREPARING, acquired with a 15 min timeout and re-acquired on each segment. Release it on pause, stop or error. Never hold it while paused.
  - No exact alarms, WorkManager or battery-optimization exemption requests.
- **OEM killers:** test on one aggressive-OEM device (for example Xiaomi/Poco HyperOS or Samsung One UI). If playback dies there, document the per-OEM battery setting in the app's help text. Don't add workarounds.

### 3.4 Memory & lifecycle safety

**Failure modes:** two models resident at once → native OOM or a low-memory kill; `close()` racing an in-flight `generate()` → SIGSEGV (which can't be caught); native handles leaked on service death.

- **Single slot.** `EngineManager` holds **at most one** `TtsEngine`. `acquire(profile)` returns the loaded engine if `profile` matches. Otherwise it closes the old engine first, then loads.
- **Thread confinement.** All sherpa calls (construct, generate, release) run on one `Executors.newSingleThreadExecutor` thread named `tts-synth`, wrapped as a coroutine dispatcher. A close can never overlap a generate because the same thread serializes them.
- **Hot-switch protocol** (`SwitchEngine(kind)` in the actor):
  1. Set status PREPARING; keep `ref = current`.
  2. `epoch++`, cancel the producer and join it.
  3. `sink.pauseAndFlush()`.
  4. `engineManager.acquire(profileFor(kind, language))`, which closes the old engine on the synthesis thread, checks memory, and loads the new one.
  5. `sink.reconfigure(sampleRate)` (recreate the `AudioTrack` if the rate differs).
  6. Start the producer at `ref`.
  7. On the first chunk, PLAYING.

  If step 4 fails, reload the previous profile. If that also fails, go to ERROR(MODEL_LOAD_FAILED); the position is kept either way.
- **Memory preflight:** estimate = 2.5 × the model directory's size on disk. Refuse to load (LOW_MEMORY; the UI suggests Eco) if `ActivityManager.MemoryInfo.lowMemory`, or if `availMem − estimate < 300 MB`.
- **Pre-validation:** before constructing a model, verify that every manifest file exists and is non-empty, so sherpa never sees a bad path. Wrap construction in try/catch and check that the native pointer is valid.
- **Release triggers:** service `onDestroy`; `onTrimMemory(≥ TRIM_MEMORY_RUNNING_CRITICAL)` when not playing; 5 min idle while paused (Phase 5); a language change that needs a different ECO model. Always call sherpa's explicit release/free method, never `finalize`.
- **Native paths:** models live in `filesDir/models/<id>/` as plain files, because native code needs real paths, not SAF URIs. The import flow is: copy to `filesDir/models/.staging-<uuid>` → validate the manifest → atomic `renameTo` → insert the Room row. Delete the staging directory on any failure, and also on app start.
- **R8:** `-keep class com.k2fsa.sherpa.onnx.** { *; }`, because JNI looks fields up by name. Phase 3 checks that a release build still synthesizes.

### 3.5 Thermal & battery throttling (Supertonic 3)

**Baseline QUALITY:** `numThreads=2`, `numSteps=5`, `seed` fixed (42) so that re-listening is repeatable. Thread count is capped at 2: on mobile big.LITTLE chips, a third or fourth thread mostly lands on efficiency cores and adds heat without speed. ECO: `numThreads=1`. The synth thread runs at default priority for QUALITY and at `THREAD_PRIORITY_BACKGROUND` for ECO.

**Measured RTF** (synth time ÷ audio time), rolling mean over the last 10 segments, shown in debug UI from Phase 3.

**`ResourceGovernor`** (Phase 5, v2: `docs/specs/governor-quality-stable.md` has the full rationale and measurements). Principle: the producer's real-time margin (RTF 0.37–0.49) and the 20–60 s buffer *are* the thermal budget; the OS caps CPU frequency for device safety. By default Quality is lowered only when the buffer is really running dry (the runway rule), and Auto-Eco follows a CRITICAL status held for 30 s; SEVERE alone only paces (on-device listening found even 4 steps audible). **No governor decision changes `EngineProfile`**: QUALITY keeps `numThreads=2` for its whole residency, only the per-call `numSteps` changes, so nothing reloads.

Levels (ordered): `FULL` (5 steps) < `REDUCED` (4) < `MINIMAL` (3) < `ECO` (Auto-Eco requested; 3 steps if it is off or no Eco voice exists). "Sustained X" = effective thermal ≥ X for 30 s, where effective thermal = max(status, SEVERE if `getThermalHeadroom(10) ≥ 1.0`). Setting `GovernorMode`: `PREFER_QUALITY` (default, also for existing installs) or `ADAPTIVE` ("Save battery by lowering quality").

| Input | `PREFER_QUALITY` | `ADAPTIVE` |
|---|---|---|
| status `LIGHT`, or headroom ≥ 0.75 | pacing | pacing |
| status `MODERATE` | pacing | pacing; REDUCED once sustained |
| power save, or battery < 20 % and not charging | nothing | MINIMAL at once (POWER) |
| sustained `SEVERE` | pacing only | pacing; ECO |
| sustained `CRITICAL`+ | ECO | ECO |
| runway at risk at FULL | REDUCED (RUNWAY), pacing suspended | same |
| still at risk after ≥ 3 samples at 4 / at 3 steps | MINIMAL / ECO (RUNWAY) | same |

**Runway** (`RunwayMonitor`): effective RTF `R = Σ synthMs / Σ (audioMs + sink gap)` over the last 10 QUALITY samples at the current `numSteps` (≥ 3; cleared at each run start and step change; the first timed segment of a run is not counted). A run is *primed* once a sample shows ≥ 20 s buffered or its synthesis totals ≥ 20 s. `atRisk = primed && (buffered < 6 s || buffered / (1 − 1/R) < 90 s)`, so a producer faster than real time (R ≤ 1) never degrades. **Pacing** (`PacingPolicy`, QUALITY only): on at status ≥ LIGHT or headroom ≥ 0.75, off after 60 s of neither; after a segment, rest `min(synthMs, 5 s)` (duty 0.5) only while 30 s ≤ buffered < high watermark. The rest is a coroutine `delay` that a restart or halt cancels.

Hysteresis: worse levels apply at the next sentence, possibly skipping levels. Recovery is one level per `recoveryMs` (120 s, doubled for an episode that starts within 10 min of the last return to FULL, capped at 960 s, reset after 10 quiet min); a runway episode also needs a sample with ≥ 54 s buffered first. Better levels apply only at a block start. The producer's idle poll calls `evaluate()`, so dwell and recovery advance between bursts. Turning ADAPTIVE off drops at once unless a runway episode is active. At most one Auto-Eco per episode, at the next audible sentence start; never an automatic return to QUALITY. A manual switch back to Quality starts clean: level FULL, episode and back-off cleared, dwell clocks restarted. "Charging" means a plug source (`EXTRA_PLUGGED`), not `EXTRA_STATUS`. `degraded` ("Quality ↓") flips when the lowered audio becomes audible.

**Sources:** `PowerManager.addThermalStatusListener` (API 29+; below that, the runway rule only), `getThermalHeadroom` (API 30+), `isPowerSaveMode` plus `ACTION_POWER_SAVE_MODE_CHANGED`, and the sticky `ACTION_BATTERY_CHANGED`. Logcat: tag `DinleGovernor` (`level`, `applied`, `audible`, `pace`, `auto-eco`) and `EngineManager` (`load …`).

**Wake-lock discipline:** see §3.3. Never hold it while paused. Release it on every exit path, checked with `try/finally` in the actor.

**Test hooks:**
- `adb shell cmd thermalservice override-status 1|2|3|4` and `adb shell cmd thermalservice reset`;
- `adb shell settings put global low_power 1`;
- `adb shell dumpsys battery unplug` and `dumpsys battery set level 15`.

### 3.6 Rejected & Deferred Performance Experiments

Read this before trying to speed up synthesis or playback. The verdicts are the maintainer's historical notes. **Unverified:** no benchmark, log or commit for these experiments is in this repo, so none has a figure here. Numbers that do exist are cited with their source.

**Rejected (don't retry without new evidence)**

| Experiment | Why |
|---|---|
| Weight folding | Excessive RAM overhead. Memory is the tight resource: a load is already refused when the preflight estimate does not fit (§3.4). |
| 4-thread synthesis | No measured gain. It fits the big.LITTLE reasoning in §3.5: extra threads mostly land on efficiency cores and add heat. The only thread benchmark in the repo compares 1 and 2 threads, on x86 (`docs/specs/governor-quality-stable.md`, Appendix A); it says nothing about 4. `numThreads` stays 2 for QUALITY. |
| Off-thread stitching | Negligible gain for the added complexity. `CommaBreathStitcher` only copies finished PCM into one array; the time goes into the model calls, which run on `tts-synth` already. Another thread would add a hand-off to the epoch and cancel checks. |

**Deferred (each needs a measurement on a physical phone first)**

| Experiment | Open question |
|---|---|
| Skip Fix B | Whether it makes a skip respond sooner on a phone. Only the name survives: the repo has no description of the change, so get its definition from the maintainer before starting. What it has to work with: a running native call cannot be interrupted, so `restartAt` waits for it (§3.3). |
| `allow_spinning=0` (ONNX Runtime) | CPU against speed: idle inference threads would sleep instead of spinning, which may save CPU and heat but may slow synthesis. The vendored sherpa-onnx Kotlin config has no field for it, so it would also need a native change. |
| First-comma chunking | Whether playing the first clause while the rest is synthesized shortens the wait for first audio enough to matter. Today a sentence is one `PcmChunk`, sent when all its clauses are done; the split would touch the sink, `PlayedRing` and the highlight. |
| Audio thread wake-up reduction | How much battery it saves. While playing with a full track, `AudioTrackSink` wakes at least every 10 ms and reads the clock every 40 ms; paused or idle it does not wake. Longer waits must not cause underruns or a late highlight. |

To settle one, compare before and after on the same phone, book and voice, and record the device, the method and the raw numbers here with the verdict.

---

## 4. The 5-Phase Implementation Roadmap

> **Phase 0 (you, about 5 min):** create an empty Android project directory `dinle/` with git. Copy `CLAUDE.md` to the root and this file to `docs/PLAN.md`. Download `sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2` and `vits-piper-tr_TR-fettah-medium.tar.bz2` (plus an EN `vits-piper-en_*-medium` whose MODEL_CARD license suits you) from the sherpa-onnx `tts-models` GitHub release. Keep backups, and copy them to the test phone's Downloads. Put 3 test EPUBs on the phone: an EN novel, a TR novel, and an old EPUB2 that has only `toc.ncx`.

Every phase ends with: all checklist items green, or marked **NEEDS-DEVICE** for you to run; one commit; a printed checklist report; then stop.

### Phase 1: Foundation & Locked Contracts

**Goal:** a buildable two-module project with the locked contracts, persistence, DI, an AMOLED theme and a navigation shell.

**Non-goals:** EPUB parsing, any audio or TTS, Media3, the sherpa dependency, real screens beyond placeholders, a settings UI, CI, flavors, any network code.

**Files:**
- Build: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml` (latest stable: AGP, Kotlin, Compose BOM, Material 3, Lifecycle, Activity-Compose, Room + KSP, DataStore, coroutines, Jsoup, JUnit 4).
- `core/build.gradle.kts` (kotlin-jvm, Java 17, deps: coroutines-core, jsoup; test: junit, coroutines-test).
- `core/.../model/Contracts.kt`, `core/.../tts/TtsContracts.kt`: verbatim from §2.2 and §2.3.
- `core/src/test/.../model/ChapterTextTest.kt` (`segmentIndexAt`: empty, inside, gap, beyond the end).
- `app/build.gradle.kts` (namespace `app.dinle`; minSdk 26, compile/target 36; `abiFilters arm64-v8a, x86_64`; R8 on for release; lint `DefaultLocale` as error, `warningsAsErrors=false`).
- `app/proguard-rules.pro`.
- `AndroidManifest.xml`, containing **no** INTERNET permission.
- `DinleApp.kt`, `AppContainer.kt` (lazy singletons), `MainActivity.kt`.
- `data/db/DinleDatabase.kt`, `Entities.kt` (BookEntity, ChapterEntity, PositionEntity, InstalledModelEntity(id, kind, displayName, dirPath, languagesCsv, sizeBytes, sampleRate, voiceCount, licenseName, installedAt)), `Daos.kt`.
- `BookRepository.kt`, `PositionRepository.kt` (`observe`, `save` debounced, `flush`), `SettingsRepository.kt` (a DataStore-backed `Settings` data class: engine, quality/eco model ids per language, voice ids, speed, pauseScale, fontScale, lineHeight, followAudio, autoEco), `ModelRepository.kt` (list + delete only).
- `ui/theme/Theme.kt` (dark only, `background = surface = Color.Black`, dynamic color off), `ui/nav/Navigator.kt` (`sealed interface Route { Library; Reader(bookId); Models; Settings }`).
- `ui/library/LibraryScreen.kt` (empty state, top-bar actions to Models and Settings), `ui/settings/SettingsScreen.kt` (placeholder).
- `app/src/androidTest/.../DaoTest.kt`.

**Verification:**
- [ ] `./gradlew :core:test :app:assembleDebug :app:lintDebug` all pass.
- [ ] `grep -rn "import android" core/src` returns nothing.
- [ ] The two contract files match §2.2 / §2.3 exactly (diff them against the plan).
- [ ] The merged manifest has no `INTERNET` permission.
- [ ] NEEDS-DEVICE: the app launches to a pure-black Library; Settings ↔ Library navigation works; system back exits from Library.
- [ ] NEEDS-DEVICE: `./gradlew :app:connectedDebugAndroidTest` (DaoTest) passes.

**Handoff prompt:**
```text
Execute Phase 1 of Dinle. CLAUDE.md is loaded; docs/PLAN.md is the spec.
Read only these PLAN sections (run `grep -n '^#' docs/PLAN.md`, then Read by line range):
"1.1 Decisions", "2.1 Tree", "2.2", "2.3", "Phase 1".

Do, in order:
1. Resolve the latest STABLE versions (Context7 / Maven metadata) for the libraries listed under Phase 1 › Files and pin them in gradle/libs.versions.toml. Record them; never upgrade later.
2. Create :core and copy the §2.2 and §2.3 code blocks VERBATIM into Contracts.kt and TtsContracts.kt. Write ChapterTextTest and run `./gradlew :core:test` until it passes.
3. Create :app exactly per Phase 1 › Files: manual DI in AppContainer, Room entities with mappers to the contracts, DataStore Settings, a pure-black Material 3 theme, the hand-rolled Navigator, placeholder Library and Settings screens.
Keep each file minimal and working. Leave out code that belongs to later phases.
Done = every Phase 1 › Verification box is checked by you or marked NEEDS-DEVICE.
Then commit "phase 1: foundation + locked contracts", print the checklist with results, and stop.
```

### Phase 2: Text Pipeline + Library + Manual Reader

**Goal:** import EPUBs, read them comfortably, tap a sentence to select it, and get the exact sentence back after the app is killed. All text logic lives in `:core`, test-first.

**Non-goals:** audio; CSS, images or tables; fixed-layout EPUBs; DRM; footnote pop-ups; search, bookmarks or annotations; continuous scrolling across chapters (the reader shows one chapter at a time with next/previous); detecting multiple languages inside one book.

**Files (`:core`):**
- `text/TextCleaner.kt`, `text/Abbreviations.kt` (EN/TR sets + expansion maps), `text/Segmenter.kt`, `text/SpeechNormalizer.kt`, `text/TurkishNumbers.kt`.
- `epub/EpubArchive.kt` (ZipFile, href resolution relative to the OPF, percent-decoding).
- `epub/OpfParser.kt` (container.xml → OPF: metadata, manifest, linear spine, cover via `properties="cover-image"` or `<meta name="cover">`).
- `epub/TocParser.kt` (EPUB3 nav `epub:type="toc"`, EPUB2 NCX; titles mapped to spine hrefs, ignoring #fragments).
- `epub/XhtmlBlockExtractor.kt`.
- `epub/BookIndexer.kt` (`index(file): IndexedBook` and `chapterText(file, chapter): ChapterText`).
- Tests: `text/SegmenterEnTest`, `SegmenterTrTest`, `SpeechNormalizerTest`, `TurkishNumbersTest` (golden files under `src/test/resources/golden/`); `epub/EpubFixtures.kt` (builds EPUB2 and EPUB3 zips in a temp dir from strings; no binary fixtures); `epub/BookIndexerTest`.

**Files (`:app`):**
- `importer/EpubImporter.kt`: SAF `OpenDocument` (MIME `application/epub+zip` and `*/*`) → stream to `filesDir/books/<tmp>` while computing SHA-256 → BookId → dedupe → rename to `<id>.epub` → index → cover thumbnail (max 400 px JPEG) → Room. Runs on `Dispatchers.IO`.
- `data/ChapterTextCache.kt` (LRU of 3, keyed by `(bookId, chapterIndex)`).
- `ui/library/LibraryViewModel.kt`, `LibraryScreen.kt` (grid of cover + title + progress %; import button; long-press → delete or override language EN/TR).
- `ui/reader/ReaderViewModel.kt` (chapter loading, viewport anchor, selection anchor, position save/restore per §3.1).
- `ui/reader/ReaderScreen.kt` (`LazyColumn` over blocks; top bar with chapter title + TOC sheet; prev/next chapter at the ends; font-size and line-height steppers in an overflow sheet).
- `ui/reader/ReaderBlock.kt` (`Text` with an `AnnotatedString` highlight for the selected segment; tap → offset via the cached `TextLayoutResult` → segment).

**Verification:**
- [ ] `./gradlew :core:test` passes, including **every** golden row in §3.2.
- [ ] `BookIndexerTest`: EPUB2 (NCX only) and EPUB3 fixtures give the right chapter titles, linear spine order, cover href, and `charCount == text.length`; non-linear spine items are excluded.
- [ ] `ChapterText` invariants hold (property test on the fixtures): segments are sorted, don't overlap, sit inside their block, and `MIN ≤ len ≤ MAX` except for single-segment blocks.
- [ ] NEEDS-DEVICE: importing all 3 phone EPUBs takes under 3 s per MB; re-importing the same file adds no duplicate.
- [ ] NEEDS-DEVICE: TR text shows İ ı ş ğ ç ö ü correctly; tapping a sentence highlights exactly that sentence.
- [ ] NEEDS-DEVICE: scroll halfway through a chapter, run `adb shell am force-stop app.dinle`, reopen → the same sentence is at the top (±1 line).
- [ ] NEEDS-DEVICE: scrolling a 5 000-paragraph chapter doesn't stutter.

**Handoff prompt:**
```text
Execute Phase 2 of Dinle. CLAUDE.md is loaded; docs/PLAN.md is the spec.
Read only: "3.1 Seamless audio", "3.2 EN & TR", "Phase 2" (grep -n '^#' docs/PLAN.md, then Read by range).
The contracts in core/src/main/kotlin/app/dinle/core/{model/Contracts.kt,tts/TtsContracts.kt} are LOCKED: read them; never edit them.

Work in this order and keep each step green before starting the next:
1. :core text pipeline, test-first: write the §3.2 golden files, then TextCleaner → Abbreviations → Segmenter → SpeechNormalizer → TurkishNumbers until `./gradlew :core:test` passes.
2. :core EPUB pipeline with EpubFixtures (EPUB2+NCX and EPUB3+nav built in-test from strings) → BookIndexerTest passes.
3. :app: EpubImporter, ChapterTextCache, Library and Reader exactly per Phase 2 › Files, with position save/restore as §3.1 specifies (viewport anchor from TextLayoutResult; MANUAL writes after 800 ms idle).
Gotchas: Jsoup also parses the OPF/NCX (Parser.xmlParser()); hrefs resolve relative to the OPF directory and may be percent-encoded; every case conversion passes BookLanguage.locale or is locale-invariant.
Done = every Phase 2 › Verification box is checked or marked NEEDS-DEVICE.
Then commit "phase 2: text pipeline + reader", print the checklist, and stop.
```

### Phase 3: TTS Engines & Model Manager

**Goal:** import Supertonic 3 and Piper packages offline, load and unload them safely through `EngineManager`, and synthesize correct EN/TR speech from a debug Voice Test panel with measured RTF.

**Non-goals:** MediaSession or a service; background playback; reader integration; the governor; hot-switching during playback; downloading inside the app (only a browser link).

**Files:**
- `app/build.gradle.kts`: add sherpa-onnx (try Maven Central `com.k2fsa.sherpa.onnx:sherpa-onnx-android`; if it doesn't resolve or lacks the Supertonic classes, vendor the GitHub release `sherpa-onnx-<ver>.aar` into `app/libs/`; version ≥ 2.0) and `org.apache.commons:commons-compress`. **Phase 3 finding:** sherpa-onnx 2.0.0 removed espeak-ng (`dataDir` is ignored), so Piper text is phonemized by `com.github.csukuangfj.piper-phonemize:piper-phonemize:v1.6.1` (GPL-3.0, vendored AAR in `app/libs/`, its bundled espeak assets excluded) and passed to sherpa as `phonemeCodepoints`. espeak-ng is initialised once per process from `filesDir/espeak-ng-data`, copied from the first imported Piper package's `espeak-ng-data/`.
- `proguard-rules.pro` (sherpa keep rule).
- `importer/ModelManifest.kt`: detect the kind from the files present.
  - QUALITY = `duration_predictor*.onnx`, `text_encoder*.onnx`, `vector_estimator*.onnx`, `vocoder*.onnx`, `tts.json`, `unicode_indexer.bin`, `voice.bin` → languages {EN, TR}.
  - ECO = exactly one `*.onnx` + `tokens.txt` + an `espeak-ng-data/` directory → language from the `en_`/`tr_` prefix of the directory or file name.
  - Anything else → a typed rejection reason.
- `importer/ModelImporter.kt`: SAF file (`.tar.bz2` / `.zip`) or SAF tree → staging → validate → atomic rename → Room (§3.4). Shows license text: OpenRAIL-M notice for QUALITY; `MODEL_CARD` contents for ECO, if present.
- `tts/Pcm.kt` (float → PCM16 with clamping; trim silence with 20 ms padding).
- `tts/SherpaSupertonicEngine.kt` (`lang` from `params.language.tag`, `sid=voiceId`, `speed`, `num_steps`, `seed=42`; a cancelled call runs to its end and returns null, see Epoch fencing).
- `tts/SherpaPiperEngine.kt` (vits config: model, tokens; text → piper-phonemize → `phonemeCodepoints`; `sid`, `speed` = 1/length_scale semantics as sherpa defines them).
- `tts/EngineManager.kt` (single slot, `tts-synth` thread dispatcher, `suspend fun acquire(profile)`, `suspend fun <T> withEngine { }`, `suspend fun release()`, memory preflight).
- `ui/models/ModelsViewModel.kt`, `ModelsScreen.kt` (installed list with size, kind, languages, delete; Import file / Import folder; a "Get models" button that opens the sherpa-onnx `tts-models` release page in the browser).
- `ui/models/VoiceTestPanel.kt` (debug builds only: text field, EN/TR toggle, engine and voice pickers, Speak → plays the PCM through a throwaway `AudioTrack`; shows load ms, synth ms, RTF, `Debug.getNativeHeapAllocatedSize()`).

**Verification:**
- [ ] `./gradlew :core:test :app:assembleDebug :app:assembleRelease :app:lintDebug` all pass.
- [ ] Unit tests: `ModelManifest` on fake directory layouts (valid QUALITY, valid ECO tr/en, missing file, two .onnx files) and `Pcm` trim/convert.
- [ ] NEEDS-DEVICE: import the Supertonic int8 `.tar.bz2` and `vits-piper-tr_TR-fettah-medium` → both listed correctly; a corrupt or unrelated archive is rejected and no `.staging-*` directory remains.
- [ ] NEEDS-DEVICE: the EN and TR sentences below sound correct on both engines: `Dr. Smith met 3 friends at 5:30 p.m.` / `Prof. Dr. Ayşe Kaya 1923'te 3. kez İstanbul'a geldi; %50 indirim vardı.`
- [ ] NEEDS-DEVICE: record RTF for QUALITY (2 threads, 5 steps) and ECO (1 thread). Target QUALITY ≤ 0.5. If it's higher, record it and continue; Phase 5 handles it.
- [ ] NEEDS-DEVICE: alternate load/unload QUALITY ↔ ECO 20× → no crash; after the final release, `adb shell dumpsys meminfo app.dinle` TOTAL PSS is within 30 MB of the value before the first load.
- [ ] NEEDS-DEVICE: a **release** build synthesizes (R8 keep rule works). Record the arm64 APK size; `zipalign -c -P 16 -v 4 app-release.apk` passes (16 KB pages).

**Handoff prompt:**
```text
Execute Phase 3 of Dinle. CLAUDE.md is loaded; docs/PLAN.md is the spec.
Read only: "1.3 Verified external facts", "3.4 Memory", "3.5 Thermal" (just the baseline paragraph), "Phase 3".
The contracts are LOCKED. The TtsEngine interface in TtsContracts.kt is the exact surface you implement.

Step 0 (spike, before any adapter code): add the sherpa-onnx dependency, then use Context7 (/k2-fsa/sherpa-onnx; query "Kotlin OfflineTts Supertonic config GenerationConfig extra lang num_steps callback" and "Kotlin OfflineTtsVitsModelConfig dataDir") to get the exact Kotlin class, field and release-method names. Write them as a 10-line comment at the top of SherpaSupertonicEngine.kt and work only from that list.
Then build per Phase 3 › Files. Rules: only EngineManager touches sherpa; every sherpa call runs on the single "tts-synth" thread; construct with file paths (no AssetManager); validate manifest files before construction; one engine resident at a time.
Done = every Phase 3 › Verification box is checked or marked NEEDS-DEVICE.
Then commit "phase 3: engines + model manager", print the checklist, and stop.
```

### Phase 4: Playback Service, Gapless Pipeline & Read/Listen Sync

**Goal:** press Play in the Reader; the book plays gaplessly with the screen off, the highlight follows the voice, Bluetooth and notification controls work, switching engines mid-book keeps the sentence, and pausing leaves the reader on the spoken sentence.

**Non-goals:** the governor or Auto-Eco, the sleep timer (`setSleepTimer` does nothing until Phase 5), the rewind ring, playback resumption after the app is killed, a speed UI (read speed from Settings), Android Auto browsing, offline audio caching.

**Files:**
- `AndroidManifest.xml`: the service with `foregroundServiceType="mediaPlayback"` and the `MediaSessionService` intent filter; permissions per §3.3.
- `app/build.gradle.kts`: add `media3-session`.
- `playback/PlaybackEngine.kt` (implements `PlaybackController`; actor; epoch; `restartAt`; state machine; position writes).
- `playback/SegmentSource.kt`, `playback/SynthesisPipeline.kt` (watermarks, burst-then-idle, RTF tracking), `playback/AudioSink.kt` (writer thread, gap insertion, `getTimestamp` boundary tracking, `pauseAndFlush`, `reconfigure`).
- `playback/TtsPlayer.kt` (`SimpleBasePlayer` mapping per §3.3), `playback/PlaybackService.kt`, `playback/AudioFocusController.kt`, `playback/WakeLockHolder.kt`.
- `AppContainer.kt` (wire `PlaybackEngine` as an app-scoped singleton), `MainActivity.kt` (connect a `MediaController`; request `POST_NOTIFICATIONS` at first play).
- `ui/reader/ReaderViewModel.kt` (`resolvePlayStart` per §3.1 as a pure function, follow mode, Return-to-audio chip, chapter auto-advance), `ui/reader/ListenBar.kt`.
  - ListenBar is a bottom bar for one-handed use: a 72 dp Play/Pause button in the middle, ◀ sentence and ▶ sentence (48 dp), an engine chip (Quality/Eco) and a buffering indicator.
- `ui/reader/ReaderBlock.kt` (current-segment highlight; dim underline while paused).
- Tests: `ResolvePlayStartTest`, and `PlaybackEngineTest` with a fake `TtsEngine` + fake sink, using `runTest`. Cover: epoch drops stale chunks; skip during synthesis; switch restarts at the same segment; chapter boundary crossing; underrun → BUFFERING.

**Verification:**
- [ ] `./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug :app:lintDebug` all pass.
- [ ] NEEDS-DEVICE: 30 min of screen-off playback on battery → no audible gap beyond the configured pauses + 150 ms. During play, run `adb shell dumpsys deviceidle force-idle` → playback continues.
- [ ] NEEDS-DEVICE: the highlight changes as each sentence starts being heard (wired: ±150 ms; Bluetooth: ±300 ms).
- [ ] NEEDS-DEVICE: pause → the dim underline sits on the last spoken sentence; scroll away and press Play → playback starts at the viewport anchor; scroll back so that sentence is visible and press Play → it restarts that sentence; tap another sentence, then Play → it starts at the tapped sentence.
- [ ] NEEDS-DEVICE: Bluetooth headset play/pause/next/prev all work; unplugging wired headphones pauses; a notification sound causes a transient pause then resume.
- [ ] NEEDS-DEVICE: switch QUALITY ↔ ECO 10× during playback → each switch restarts the same sentence; no crash; one engine resident (meminfo).
- [ ] NEEDS-DEVICE: playback crosses a chapter boundary without a gap and the reader follows; drag-scrolling turns follow off and the chip restores it.
- [ ] NEEDS-DEVICE: `adb shell am force-stop app.dinle` during play → reopen → the reader is at the sentence that was playing.
- [ ] NEEDS-DEVICE: `adb shell dumpsys power | grep -i dinle` shows a wake lock only while playing or buffering.

**Handoff prompt:**
```text
Execute Phase 4 of Dinle. CLAUDE.md is loaded; docs/PLAN.md is the spec.
Read only: "3.1 Seamless audio", "3.3 Gapless", "3.4 Memory" (hot-switch protocol), "Phase 4".
The contracts are LOCKED; PlaybackEngine is the only PlaybackController.

Build the pipeline headless first: PlaybackEngine (actor + epoch + restartAt), SegmentSource, SynthesisPipeline, AudioSink. Prove it with PlaybackEngineTest using a fake TtsEngine and a fake sink (runTest) before touching Media3.
Then add TtsPlayer (SimpleBasePlayer), PlaybackService, AudioFocusController and WakeLockHolder, and finally the Reader integration (resolvePlayStart, follow mode, ListenBar).
Use Context7 (/androidx/media) for the SimpleBasePlayer State.Builder, the MediaSessionService lifecycle, and media-button handling; use only the APIs it shows.
Critical: report STATE_BUFFERING with playWhenReady=true from the moment Play is pressed (this starts the foreground service); highlight timing comes from AudioTrack.getTimestamp, not write time; one restart path for skip, speed and engine switch.
Done = every Phase 4 › Verification box is checked or marked NEEDS-DEVICE.
Then commit "phase 4: playback + sync", print the checklist, and stop.
```

### Phase 5: Resource Governor, Hardening & Release

**Goal:** stay cool and frugal on long commutes, recover gracefully, and ship a release build with complete settings and license screens.

**Non-goals:** any feature not listed here. In particular: bookmarks, search, stats, cloud anything, widgets, an Android Auto browse tree, EPUB images, per-paragraph language switching, F-Droid main-repo build recipes (sherpa would need a source build; IzzyOnDroid accepts the prebuilt AAR).

**Files:**
- `playback/ResourceGovernor.kt`, `RunwayMonitor.kt`, `PacingPolicy.kt` (§3.5 table, runway rule, pacing, hysteresis), with integration in `SynthesisPipeline` and `PlaybackEngine` (`degraded` at audible time, Auto-Eco snackbar event).
- `playback/PlayedRing.kt` (PCM of the last 3 played segments with their params key → ◀ sentence is instant; resuming after a pause over 10 s replays the current sentence from its start using the ring).
- `playback/SleepTimerJob.kt` (Minutes / EndOfChapter, with a 5 s volume fade via `AudioTrack.setVolume`).
- `EngineManager` (release after 5 min idle while paused), `DinleApp.onTrimMemory`.
- `PlaybackService.kt` (`MediaSession.Callback.onPlaybackResumption` → the last book and position, so a headset Play press resumes with the app swiped away).
- `ui/reader/ListenBar.kt` (speed sheet with steps 0.8–1.5, sleep sheet, engine chip showing `degraded`).
- `ui/settings/SettingsViewModel.kt`, `SettingsScreen.kt` (default engine, voice per engine and language, pause scale, Auto-Eco, follow-audio default, font settings; and a help entry on OEM battery settings).
- `ui/settings/LicensesScreen.kt` + `assets/licenses.md` (the app under GPL-3.0-or-later; dependency licenses; OpenRAIL-M notice; per-voice dataset licenses).

**Verification:**
- [ ] `./gradlew :core:test :app:testDebugUnitTest :app:assembleRelease :app:lintRelease` all pass.
- [ ] Unit: `ResourceGovernorTest`, `RunwayMonitorTest`, `PacingPolicyTest` cover every row of the §3.5 table, the runway rule (burst starts and Hamlet cues never degrade), pacing and the hysteresis; `PlaybackEngineTest` shows no engine reload on any level change and `degraded` flipping at audible time; `SleepTimerJob` EndOfChapter fires at the chapter boundary.
- [ ] NEEDS-DEVICE (run `adb logcat -s DinleGovernor:I EngineManager:I PlaybackEngine:I`; finish with `adb shell cmd thermalservice reset`):
  - cool baseline, 15 min Quality: exactly one `load QUALITY … threads=2`, no `level` or `pace` lines;
  - `override-status 1`: `pace on`, no `level` and no `load` line, no audible change; reset → `pace off` ≥ 60 s later;
  - `override-status 2`: nothing in the default mode; with "Save battery by lowering quality" on → `level FULL->REDUCED cause=THERMAL` after ~30 s; off → back to FULL at once, applied at a paragraph start;
  - `override-status 3`: default mode `pace on` only, no `level` and no `load` line; with "Save battery" on, `level FULL->ECO cause=THERMAL` after ≥ 30 s;
  - audible-time chip (with `override-status 2` and "Save battery" on): `applied REDUCED steps=4 from=cXsY`, then `audible degraded=true at cXsY` (same ref);
  - `override-status 4`: after 30 s `level …->ECO`, `auto-eco cause=THERMAL` at the next sentence and the "very hot" snackbar; after reset the level steps down ≥ 120 s apart and the engine stays Eco; tapping Quality instead gives `level ECO->FULL` and 5 steps at once;
  - `adb shell settings put global low_power 1` and `dumpsys battery set level 15` (unplugged): nothing by default, `level FULL->MINIMAL cause=POWER` in "save battery" mode;
  - 8 busy loops (`adb shell 'for i in 1 2 3 4 5 6 7 8; do nohup sh -c "while :; do :; done" >/dev/null 2>&1 & done'`): `cause=RUNWAY` only with `rtfEff` > 1 and `tte` < 90 s, no BUFFERING before it; stop with `adb shell pkill -f 'while :'`;
  - Hamlet, cool, 30 min at pause scale 1.0 and 0.5: zero `level` lines;
  - debug voice test at 5 / 4 / 3 steps (EN and TR): 4 steps ≈ 0.73–0.83 and 3 steps ≈ 0.59–0.66 of the 5-step RTF.
- [ ] NEEDS-DEVICE: pause for over 5 min → meminfo shows the engine released; pressing Play shows BUFFERING and audio starts in ≤ 3 s.
- [ ] NEEDS-DEVICE: ◀ sentence responds in under 100 ms for the last 3 sentences; a 5 min sleep timer and an end-of-chapter timer both stop cleanly.
- [ ] NEEDS-DEVICE: with the app swiped from recents, pressing headset Play resumes the last book at the saved sentence.
- [ ] NEEDS-DEVICE: 2-hour soak per engine, screen off, on battery: record % drain (`adb shell dumpsys batterystats --reset` before) and the peak thermal status; no ANR; PSS stable (±30 MB).

**Handoff prompt:**
```text
Execute Phase 5 of Dinle. CLAUDE.md is loaded; docs/PLAN.md is the spec.
Read only: "3.3 Gapless" (wake-lock bullet), "3.4 Memory" (release triggers), "3.5 Thermal", "Phase 5".
The contracts are LOCKED. Extend the existing classes; preserve every Phase 4 behavior (re-run PlaybackEngineTest after each change).

Order: ResourceGovernor plus its unit tests → wiring into SynthesisPipeline/PlaybackEngine → PlayedRing → SleepTimerJob → idle unload + onTrimMemory → onPlaybackResumption → ListenBar sheets → Settings + Licenses screens → release build.
Governor changes apply only at segment boundaries; Auto-Eco never switches back automatically; read thermal APIs behind API-level checks (29/30).
Done = every Phase 5 › Verification box is checked or marked NEEDS-DEVICE.
Then commit "phase 5: governor + hardening + release", print the checklist, and stop.
```

---

## 5. Compact `CLAUDE.md` Blueprint

Delivered as a separate file: `CLAUDE.md` at the repo root (about 55 lines). It is loaded automatically in every session. It holds only what the executor can't find by looking at the repo: invariants, ownership, commands, and how to read this plan cheaply. Phase scope lives here in §4, not in `CLAUDE.md`, so there is a single source of truth.
