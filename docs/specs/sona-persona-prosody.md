# Prosona `v1.7.x` Architecture Specification: `Sona / Persona` Narration Split & Natural Prosody Engine

- **Document Path:** `docs/specs/sona-persona-prosody.md`
- **Spec Version:** `v3` (Locked — Updated with A1 Codebase Discovery Findings)
- **Target Release:** `v1.7.x` (Baseline: `v1.6.2`, `versionCode = 15`)
- **Scope:** Two-axis listening architecture (`Sona` / `Persona` × `Standard` / `Power Saver`), preferred vs. effective runtime state separation, centralized tempo & pause planning in `:core`, PCM pause integration in `:app`, and inclusive EN/TR UI updates

---

## 1. Vision & Problem Statement

The goal of Prosona `v1.7.x` is not simply to speak more slowly. The goal is to behave like a calm narrator sitting beside the reader: conveying the natural rhythm of punctuation and paragraphs, offering a consistent high-quality single voice (`Sona`) to listeners who want solo narration, offering multi-voice character casts (`Persona`) to listeners who want dramatized dialogue, and doing so while respecting battery, thermals, and privacy.

In `v1.6.2`, exposing `Quality` vs. `Eco` directly in the primary playback bar conflated narration style with hardware efficiency, nudging single-voice readers away from power-saving options due to low-quality framing. Meanwhile, `SherpaSupertonicEngine` applied a hidden `NATURAL_SPEED = 1.05f` multiplier on top of user speed, and inter-sentence gaps relied only on coarse block types (`180 / 450 / 700 ms`).

Prosona `v1.7.x` resolves both issues by aligning the architecture with the brand triad (**Prose · Sona · Persona**) and introducing a pure-Kotlin prosody core.

---

## 2. Non-Negotiable Invariants

Every phase (`A2`, `A3`, `A4`) must preserve all of the following invariants:

- **Identity & Build:** `applicationId = "app.prosona"`, Kotlin `namespace = "app.dinle"`, side-by-side `Prosona Debug` (`.debug`) install, `arm64-v8a` (`minSdk 26`), R8 enabled, 16 KB `zipalign -c -P 16 4`, and `--v4-signing-enabled false`.
- **Frozen Contracts & Room `v5`:** No changes to Room schema version (`v5`), `core/src/main/kotlin/app/dinle/core/model/Contracts.kt` (`TextSegment`, `Block`, `ChapterText`), `core/src/main/kotlin/app/dinle/core/tts/TtsContracts.kt` (`SynthesisParams` speed range `0.5..2.0`), `Segmenter.kt`, or `SpeechNormalizer.kt`.
- **`:core` Purity:** All new prosody models and planners under `core/src/main/kotlin/app/dinle/core/prosody/` must be 100% pure Kotlin with zero Android or PdfBox imports, enabling direct reuse in the future `:desktop` (Linux/Windows) module.
- **Offset & Backup Integrity:** Book text character/sentence offsets, automatic `v1 → v2` remapping, and `.prosona.*` / `.dinle.*` backup compatibility remain intact. Any new preference exported to backups must use nullable additive fields on `BackupPreferences`.
- **Privacy & F-Droid Compliance:** Only the existing 4 permissions (`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `WAKE_LOCK`, `POST_NOTIFICATIONS`) + AndroidX internal permission; zero network/storage permissions, zero new `.so` libraries, pure-Java `PdfBox-Android`.
- **Engine & Performance Discipline:** Supertonic 3 pinned to 2 threads, zero ONNX reloads on speed/step changes, RTF `≤ 0.5`, flat Native Heap RAM curve.
- **Turkish Language & String Gates:** Preserve the Turkish verb `"Dinle"` (`pron_preview_listen`, `sentence_listen_from_here`). Obey `StringResourcesTest` (matching EN/TR keys & placeholders, Unicode `…` instead of `...`, Turkish voice-mode segment labels `≤ 10` characters).

---

## 3. Verified Baseline Facts (From A1 Discovery)

1. **Engine Speed Polarity & Hidden Multiplier:** Both `SherpaSupertonicEngine` (`dur /= speed`) and `SherpaPiperEngine` (`length_scale = 1 / speed`, Kotlin default `lengthScale = 1.0f`) share the same polarity: `> 1.0` is faster, `< 1.0` is slower. `SherpaSupertonicEngine` currently multiplies by a hidden `NATURAL_SPEED = 1.05f`, which will be removed in A3 so `1.0f` is the clean baseline for both engines.
2. **Speed Contract Ceiling:** `SynthesisParams` enforces `require(speed in 0.5f..2.0f)`. Centralized tempo calibration must clamp strictly to `0.5f..2.0f`.
3. **Existing DataStore & Room `v5` Layout:** DataStore already separates `engine` (`QUALITY` / `ECO`), `governor_mode` (`PREFER_QUALITY` / `ADAPTIVE`), `auto_eco`, `speed`, `pause_scale`, and `default_voice_cast_mode` (`MULTI_VOICE` / `SINGLE_VOICE`). Room `v5` `books` already distinguishes all 3 cast analysis states without a schema change:
   - **State 1 (Not analyzed / stale):** `castAnalyzerVersion < 2` (`BookCast.analyzed == false`)
   - **State 2 (Analyzed · Cast found):** `castAnalyzerVersion >= 2 && castStyle != null` (`DRAMA` or `PROSE`)
   - **State 3 (Analyzed · No cast found):** `castAnalyzerVersion >= 2 && castStyle == null && castAnalyzedAt != null` *(UI must inspect `castStyle`, NOT `characterCount == 0`, because locked characters survive into State 3).*
4. **Existing Pause & Sync Path:** `AudioTrackSink` appends silence via `PcmFeeder.DEFAULT_ZERO_FRAMES` (8,192 frames, chunked, zero allocation) after each chunk's PCM, so `BoundaryTracker` automatically keeps line highlighting on Sentence N during trailing silence. `PlayedRing` stores single-voice PCM without the sink gap.
5. **Display Text Requirement:** `SpeechNormalizer` rewrites `—`/`–` to `", "`, strips leading dialogue dashes, and folds quotes in `speakText`. Therefore, `ProsodyPlanner` **must inspect display text**, never `speakText`.
6. **Known Couplings to Address in A3:**
   - `PlaybackEngine.kt:326-333` (`onSwitchEngine` when not engaged) ignores `save` and writes DataStore unconditionally → must guard with `if (save)`.
   - `SynthesisPipeline.kt:187` reports `GapPolicy.gapMs` to `RunwayMonitor` → must report the actual per-chunk `ProsodyPlan.trailingPauseMs`.
   - `SplitSentenceTurnScheduler.kt` (`SentenceClock`) includes trailing gaps in reading-speed calibration → must exclude variable prosody silence.

---

## 4. Two-Axis Architecture (`Sona / Persona` × `Standard / Power Saver`)

- **Narration Mode (`Sona` / `Persona`):** Maps cleanly onto the existing per-book `VoiceCastMode` + global `default_voice_cast_mode` (new default: `SINGLE_VOICE` / `Sona` for fresh installs while preserving existing users' per-book cast settings).
- **Energy Mode (`Standard` / `Power Saver`):** Maps onto `engine` (`QUALITY` / `ECO`) and `governor_mode` (`PREFER_QUALITY` / `ADAPTIVE`).
- **Preferred vs. Effective Runtime Separation:** Leave frozen `PlaybackState` untouched; add a dedicated `StateFlow` on `PlaybackEngine` (following the `sleepTimer` / `events` pattern) publishing `effectiveEngine`, `effectiveNarrationMode`, governor level, cause, and active prosody preset whenever a sentence becomes audible. `ResourceGovernor` never writes DataStore or Room preferences.
- **3-State `Persona` UI Control:**
  1. *Not analyzed (`version < 2`):* Tappable; triggers on-demand `BookCastAnalyzer`.
  2. *Cast available (`version >= 2 && castStyle != null`):* Instant `Sona ↔ Persona` toggle; if `Power Saver` or thermal downgrade is active, preference is saved as `Persona` while an inline note explains single-voice fallback until Standard resumes.
  3. *No distinct cast (`version >= 2 && castStyle == null && castAnalyzedAt != null`):* Disabled with calm inline explanation (*"No distinct character dialogue found in this book"* / *"Bu kitapta ayrı karakter diyaloğu bulunamadı"*).
- **Short Segment Labels (`≤ 10` chars for `StringResourcesTest`):** Use concise segment labels (`Sona` / `Persona` in both EN and TR; `Calm` / `Natural` / `Brisk` and `Sakin` / `Doğal` / `Akıcı`), placing descriptive subtitles beneath the controls.

---

## 5. Centralized Prosody, Tempo & Pause Engine (`:core`)

### 5.1. Locked Engineering Decisions

| Decision | Locked Rule |
|---|---|
| Hidden `NATURAL_SPEED` (`1.05f`) | Removed in A3; engine baseline is `1.0x` |
| Preset base tempo factors (`userSpeed = 1.0x`) | `CALM = 0.90f`, `NATURAL = 0.96f`, `BRISK = 1.05f` |
| Speed calculation | Centralized in `:core` (`ProsodyPlanner.calibrateTempo`) |
| TTS speed clamp | Strictly clamped to `0.5f..2.0f` (`TtsContracts.kt`) |
| `pause_scale` setting | Retained (`0.5f..2.0f`) as an optional fine-tuning multiplier |
| Pause calculation | Computed **once** in one central place (`ProsodyPlanner`); sink never re-multiplies by `pause_scale` |

### 5.2. `:core` Components (`core/src/main/kotlin/app/dinle/core/prosody/`)

- `ProsodyPreset`: `CALM` (default), `NATURAL`, `BRISK`.
- `ProsodyProfile`: Holds `baseTempo`, per-boundary base pauses (ms), per-boundary minimum floors (ms), maximum pause ceiling (ms), and deterministic jitter ratio (`0.08f`, i.e., `±8%`).
- `LanguageProsodyRules`: Language-aware punctuation, ellipsis (`...`, `…`), pause-dash vs. parenthetical-dash distinction, and speaker-independent dialogue opening/closing detection (`TR`, `EN`; extensible for future `DE`, `ES`, `SV`, `JA`).
- `ProsodyPlan`: Pure data output for a single segment:
  - `ttsSpeed: Float` (clamped to `0.5f..2.0f`)
  - `trailingPauseMs: Int` (final single-computed pause in ms, ready for PCM frame conversion)
  - `boundaryType: BoundaryType`
- `ProsodyPlanner`: Pure stateless planner taking display text, segment/block context, `BookLanguage`, `ProsodyPreset`, `userSpeed`, and `pauseScale` to emit a deterministic `ProsodyPlan`.

### 5.3. Single-Boundary Priority (Non-Stacking Rule)

Pauses at the same segment boundary **never stack**. `ProsodyPlanner` classifies the segment's trailing boundary into exactly one dominant `BoundaryType` by descending priority:

| Priority | `BoundaryType` | `CALM` Base (`1.0x`, `pauseScale = 1.0`) | `NATURAL` Base | `BRISK` Base | Detection Rule (on Display Text) |
|---|---|---|---|---|---|
| **1 (Highest)** | `SECTION_OR_HEADING` | `700 ms` | `580 ms` | `460 ms` | Current block is `HEADING`, or last segment of chapter |
| **2** | `PARAGRAPH_BREAK` | `580 ms` | `470 ms` | `360 ms` | Next segment has a different `blockIndex` (even if ending in `.`, `?`, `!`, `…`, `—`) |
| **3** | `ELLIPSIS_OR_PAUSE_DASH` | `520 ms` | `420 ms` | `300 ms` | Trailing `...` or Unicode `…`, or trailing/interruption em/en dash (`—` / `–`) — **excluding** mid-sentence parenthetical dashes (`— aside —`) |
| **4** | `EXCLAMATION_OR_QUESTION` | `460 ms` | `360 ms` | `260 ms` | Trailing `?` or `!` (ignoring closing quotes/brackets) |
| **5** | `SENTENCE_END` | `400 ms` | `310 ms` | `220 ms` | Standard trailing `.` (or default intra-block boundary) |
| **6 (Lowest)** | `DIALOGUE_OR_SUBTLE` | `340 ms` | `260 ms` | `190 ms` | Dialogue opening/closing transition detected from text markers (`"`, `“`, `”`, `«`, `»`, leading `—`/`–`) when no stronger boundary applies |

Minimum floors, shared by all presets: `SECTION_OR_HEADING` 340 ms, `PARAGRAPH_BREAK` 260 ms, `ELLIPSIS_OR_PAUSE_DASH` 200 ms, `EXCLAMATION_OR_QUESTION` 160 ms, `SENTENCE_END` 140 ms, `DIALOGUE_OR_SUBTLE` 110 ms.

> **v1.7.0 calibration:** on-device listening showed the first section and paragraph values (CALM 1050/820, NATURAL 850/640, BRISK 650/460 ms; floors 450/320 ms) as dead air between paragraphs. Only those two rows changed; base tempos and the other rows stand.

### 5.4. Centralized Pause Formula (Single Application)

1. Select `baseMs` from the active `ProsodyProfile` for the single winning `BoundaryType`.
2. Scale inversely with `userSpeed` (clamped to `0.5f..2.0f`): `speedAdjustedMs = baseMs / speedScaleFactor(userSpeed)` so faster playback shortens pauses proportionally without collapsing them.
3. Apply optional `pauseScale` **once** (clamped to `0.5f..2.0f`): `scaledMs = speedAdjustedMs * clampedPauseScale`.
4. Apply deterministic anti-metronome micro-variation (`±8%`) derived from a stable hash of `(segmentIndex, displayText)`.
5. Clamp to `[effectiveFloorMs, maxCeilingMs]` (e.g., ceiling `2200 ms`, floor scaled gently with `clampedPauseScale` so `pauseScale = 0.5f` meaningfully shortens pauses while never dropping below a clean minimum such as `90 ms`).

### 5.5. Centralized Tempo Formula

    ttsSpeed = (userSpeed * profile.baseTempo).coerceIn(0.5f, 2.0f)

- Strictly monotonic in `userSpeed` within the `[0.5f, 2.0f]` clamp window.
- Never double-slows and never violates `TtsContracts.kt` (`require(speed in 0.5..2.0)`).
- At `userSpeed = 1.0f`: `CALM → 0.90f`, `NATURAL → 0.96f`, `BRISK → 1.05f`.

---

## 6. Phased Execution Plan

- **A2 (`:core`, Test-First — Current Phase):** Add `docs/specs/sona-persona-prosody.md` (v3), implement pure-Kotlin `core/prosody/` (`ProsodyModels.kt`, `LanguageProsodyRules.kt`, `ProsodyPlanner.kt`), and build a comprehensive `ProsodyPlannerTest.kt` + circumflex (`â/î/û`) preservation test. Zero `:app` edits.
- **A3 (`:app` Playback, Engine & Settings):** Remove `NATURAL_SPEED = 1.05f` from `SherpaSupertonicEngine`, route per-chunk `ProsodyPlan.trailingPauseMs` through `PcmChunk` → `AudioTrackSink` & `SynthesisPipeline.kt:187` (`RunwayMonitor`), adjust `SentenceClock` in `SplitSentenceTurnScheduler.kt`, guard `onSwitchEngine` `save` bug, add `PlaybackEngine` effective-state `StateFlow`, and wire `ProsodyPreset` into `SettingsRepository`.
- **A4 (`:app` UI, Strings, Backup & On-Device QA):** Update `ListenBar` (remove one-tap Eco), `ListeningSheet` (3-state `Sona`/`Persona` via `castStyle`, `Calm`/`Natural`/`Brisk`, `Power Saver` in details), EN/TR strings (`StringResourcesTest` compliant), additive nullable `BackupPreferences` fields, and on-device A/B listening + Turkish `â/î/û` NFKD verification + battery/thermal measurement.
- **Phase B (Deferred):** `ProsodyChunker` short-sentence synthesis grouping on an isolated branch.
- **Phase C (Expansion):** `DE`, `ES`, `SV`, `JA` rules in `LanguageProsodyRules` and `:desktop` (Linux/Windows) reuse.

---

## 7. Mandatory QA Gate Command (A2–A4)

    ./scripts/qa-gate.sh \
      --lock-room 5 \
      --lock-file core/src/main/kotlin/app/dinle/core/model/Contracts.kt \
      --lock-file core/src/main/kotlin/app/dinle/core/tts/TtsContracts.kt
