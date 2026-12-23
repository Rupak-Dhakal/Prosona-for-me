# Prosona

Offline, FOSS (GPL-3.0-or-later) Android EPUB and PDF reader and neural-TTS player for 22 languages.
It was called Dinle up to v1.5.3: the package `app.dinle`, `DinleDatabase` and the `dinle:tts` tag keep that name on purpose.
Two engines sit behind one `TtsEngine`: QUALITY = Supertonic 3, ECO = Piper/VITS, both running on sherpa-onnx.

## Reading the plan (token budget)
- `docs/PLAN.md` is the spec. Read it by section: run `grep -n '^#' docs/PLAN.md`, then Read only the line ranges your phase prompt names.
- One session = one phase. The phase ends at its Verification checklist: commit, print the report, stop.

## Locked contracts
- `core/src/main/kotlin/app/dinle/core/model/Contracts.kt` and `core/src/main/kotlin/app/dinle/core/tts/TtsContracts.kt` are frozen. Build against them.
- The only permitted edit is incrementing `TEXT_PIPELINE_VERSION`. If a contract looks wrong, stop and report; the human decides.

## Architecture invariants (do not refactor)
- `:core` is pure Kotlin/JVM with zero `android.*` imports; `:app` holds everything Android.
- DI is the manual `AppContainer`; navigation is the hand-rolled `ui/nav/Navigator`. These stay as they are.
- A position is `(chapterIndex, charOffset)` into `ChapterText.text`. Segment indices are derived with `segmentIndexAt`; persist offsets only.
- Segmentation is engine-independent. Normalization writes `speakText` only; display text and offsets stay untouched.
- `EngineManager` is the only code that calls sherpa-onnx. Every sherpa call runs on its single `tts-synth` thread, and one engine is resident at a time.
- `PlaybackEngine` is the only `PlaybackController`: a single actor. Skip, speed and engine switch all go through `restartAt` (epoch++).
- The highlight follows audible time (`AudioTrack.getTimestamp`), never write time.
- The foreground service and the PARTIAL wake lock are active only in PLAYING, BUFFERING or PREPARING.
- The app is offline by construction: no `INTERNET` permission, no network code, no analytics.

## Code style
- Kotlin official style; explicit types on public APIs; one ViewModel per screen exposing `StateFlow`.
- Turkish-I safety: use `lowercase()`/`uppercase()` (locale-invariant) or `lowercase(book.language.locale)`; format machine numbers with `Locale.ROOT`.
- Threads: `Dispatchers.IO` for files, `tts-synth` for inference, the `tts-audio` thread for `AudioTrack` writes.
- Small single-purpose files; comments explain *why*. Build the smallest version that satisfies the phase scope.
- Dependencies come only from `gradle/libs.versions.toml`, pinned in Phase 1. A new one needs a PLAN reference.
- Library APIs: check with Context7 before first use (`/k2-fsa/sherpa-onnx`, `/androidx/media`, Room, Compose) and write code from what it shows.

## Commands
- Fast loop, after every `:core` change: `./gradlew :core:test`
- App: `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug`
- R8 check: `./gradlew :app:assembleRelease`
- Device tests: `./gradlew :app:connectedDebugAndroidTest`; cold restart: `adb shell am force-stop app.prosona`
- Memory: `adb shell dumpsys meminfo app.prosona` · Wake locks: `adb shell dumpsys power | grep -i dinle` (the wake lock tag stays `dinle:tts`)
- Doze: `adb shell dumpsys deviceidle force-idle` · Thermal: `adb shell cmd thermalservice override-status 3`, then `reset`

## Testing
- `:core` logic is test-first. Any segmentation or normalization change updates the golden files in `core/src/test/resources/golden/`; if offsets move, bump `TEXT_PIPELINE_VERSION`.
- Checks that need a phone go in the phase report as NEEDS-DEVICE, each with the exact command or tap sequence to run.

## Git
- One commit per phase: `phase N: <summary>`.
- `.gitignore` covers `*.onnx`, `*.tar.bz2`, `*.epub` and `local.properties`. A vendored `app/libs/*.aar` is committed so builds are reproducible.
