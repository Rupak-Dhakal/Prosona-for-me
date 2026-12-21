---
name: android-audio-engineering
description: >-
  Guardrail checklist for any change that can alter what Prosona plays or when it plays it. Trigger on: playback,
  TTS synthesis, sherpa-onnx engine load or release, EngineManager, PlaybackEngine, PlaybackService, TtsPlayer,
  AudioFocusController, WakeLockHolder, Media3 session or notification artwork (CoverArtwork), AudioTrackSink,
  PcmFeeder, PlayedRing, comma breath pauses, voice or engine switching, ResourceGovernor, PacingPolicy,
  RunwayMonitor, thermal pacing, idle release, R8 or JNI keep rules for sherpa-onnx / piper-phonemize, and any
  reader-audio mode transition, including the planned Listen / Sync / Read modes. Use it as the pre-flight and
  sign-off gate; prosona-tts-playback holds the deep domain contracts and regression catalog. Do NOT trigger on:
  EPUB/PDF import or segmentation (use prosona-epub-pdf-pipeline); pure Compose layout or strings (use
  prosona-compose-ui-l10n); release packaging, signing or CI (use android-release-validation).
---

# Android Audio Engineering (Prosona)

A short gate for audio work. It names the rules that break silently (a reload nobody hears in a unit test, a
highlight that drifts by 200 ms, a notification that loses its cover) and the checks that catch them.
`CLAUDE.md` holds the global architecture invariants; `prosona-tts-playback` holds the per-value ownership rules.
Read that skill's `references/regressions.md` before touching `PlaybackEngine`, `ResourceGovernor`,
`SynthesisPipeline` or `PlayedRing`.

## Workflow

1. **Classify the change.** Does it touch a native engine (load, release, threads), the actor (`restartAt`), the
   sink (`AudioTrackSink`, `PcmFeeder`, `SinkTimeline`), the cache (`PlayedRing`), or the system surface (service,
   focus, wake lock, Media3)? Each class has a section below.
2. **Prove zero reload.** If the change is a mode, pace, breath, voice-within-model or UI transition, show that no
   path reaches `EngineManager`'s load. Done when a test or trace confirms it.
3. **Test first**, in the guarding test from the map below. Done when the new case fails on the unfixed code.
4. **Run the loop** (commands at the end). Done when all pass.
5. **Report NEEDS-DEVICE** items with the exact command from the device checklist.

## 1. Locked contracts and module purity

- `core/src/main/kotlin/app/dinle/core/model/Contracts.kt` and `core/src/main/kotlin/app/dinle/core/tts/TtsContracts.kt`
  are frozen. `TEXT_PIPELINE_VERSION` is `2`; the only allowed edit is incrementing it, and audio work never needs
  to. If a contract looks wrong, stop and report.
- `:core` has zero `android.*` imports (`scripts/qa-gate.sh` check 1.3). Pure timing logic (`PcmFeeder`,
  `SinkTimeline`, `PacingPolicy`) stays free of `android.*` so it is unit-testable even though it lives in `:app`.

## 2. Zero ONNX reload

- `EngineManager` is the only sherpa-onnx caller, on its single `tts-synth` thread, one engine resident.
- QUALITY (Supertonic 3) loads with `numThreads = 2`, ECO (Piper) with `1`
  (`app/src/main/java/app/dinle/playback/ProfileResolver.kt`). Do not raise it: heat, not speed, is the limit.
- Prosody preset, pause scale, comma breath, speed, and any reader-mode change restart the sentence through
  `restartAt` and **never reload the model**. `onSetProsody` returns early when nothing changed.
- Legitimate releases only: a user engine switch, Auto-Eco, a memory-trim release, and the idle release after
  `PlaybackEngine.IDLE_RELEASE_MS` (5 min paused). Resume after an idle release reloads via BUFFERING.
- **Listen / Sync / Read (planned):** switching modes is a UI/actor state change. It must not reload the engine,
  must not flush `PlayedRing`, and must keep the persisted position `(chapterIndex, charOffset)`.

## 3. JNI and R8 safety

- `app/proguard-rules.pro` keeps `com.k2fsa.sherpa.onnx.**`, `com.github.csukuangfj.piper.phonemize.**`,
  `kotlin.jvm.functions.Function1`, and `app.dinle.tts.SherpaProgressCallback.invoke(float[])`: JNI resolves them
  by name. Never rename or inline `SherpaProgressCallback`; guard: `app/src/test/java/app/dinle/tts/SherpaProgressCallbackTest.kt`.
- espeak ends a sentence at an abbreviation dot but piper-phonemize adds no `.` phoneme there, so
  `app/src/main/java/app/dinle/tts/PiperSentences.kt` merges the fragment into the next sentence. Guard:
  `PiperSentencesTest`. Supertonic's TR circumflex fold lives only in `SupertonicGeneration`.
- Any change to engine wrappers or keep rules needs `./gradlew :app:assembleRelease` and a device play of both
  engines on the release build (R8 failures surface only at runtime).

## 4. Playback pipeline

- **Zero-buffer silence:** `PcmFeeder` writes every gap, including chapter-break pauses, from one fixed zero buffer
  (`DEFAULT_ZERO_FRAMES`). Never allocate a silence array.
- **The highlight follows the ear:** position comes from `AudioTrack.getTimestamp` through `SinkTimeline`, never
  from write time.
- **`PlayedRing` keys** (`PcmKey`) carry the full calibrated `SynthesisParams` and `commaPauseMs`; a preset or breath
  change must miss the ring, not replay old audio. See prosona-tts-playback Invariant 3.
- **Media3 artwork:** `TtsPlayer` passes bytes via `setArtworkData` from `CoverArtwork` (JPEG, `MAX_EDGE_PX = 512`).
  Never a `file://` URI: SystemUI cannot read the app's files dir.
- **Offline manifest:** `ACCESS_NETWORK_STATE`, merged in by a library, is stripped with `tools:node="remove"` in
  `app/src/main/AndroidManifest.xml`. Audio libraries must not add network permissions.
- Foreground service and the `dinle:tts` PARTIAL wake lock (`WakeLockHolder.TAG`) only in PLAYING, BUFFERING or
  PREPARING.
- **`PlaybackService`** (a Media3 `MediaSessionService` over `TtsPlayer`): Media3 owns the media notification and
  foreground start/stop; the service only drives `WakeLockHolder` and `AudioFocusController` from the one
  controller's state. `onDestroy` stops playback, flushes the position, then calls `EngineManager.release()`. A
  headset Play with the app swiped away resumes the last book through `ResumptionCallback`.
- **`AudioFocusController`:** speech focus with ducking refused (`setWillPauseWhenDucked(true)`), so a duck pauses.
  A transient loss resumes on regain only within `AUTO_RESUME_WINDOW_MS` (5 min); a permanent loss or a denied
  request pauses. The becoming-noisy receiver is registered only while active. No JVM test covers it: NEEDS-DEVICE.

## 5. Comma breaths

- Breaths are PCM-only: `CommaBreathPlanner` reads display text, `CommaBreathStitcher` inserts silence between
  clause syntheses. Display text, offsets, `speakText`, bookmarks and `TEXT_PIPELINE_VERSION` never change.
- Base breaths (`ProsodyProfile.commaBreathMs`: CALM 240, NATURAL 180, BRISK 120 ms) stay below each preset's
  shortest sentence-end pause, so a breath never sounds like a full stop. Scaled once in `ProsodyPlanner`.

## 6. Automatic thermal protection (always on)

- `ResourceGovernor` levels drive Auto-Eco: SEVERE held `THERMAL_DWELL_MS` or CRITICAL at once → ECO at the next
  sentence; recovery after `RECOVERY_MS` at LIGHT or cooler. Every automatic switch is `save = false`; no user toggle.
- `PacingPolicy` duty-cycles QUALITY when warm (`DUTY = 0.5`, rests only above `MIN_RUNWAY_MS`, at most
  `MAX_REST_MS`), so it never causes an underrun or a reload.
- `RunwayMonitor` measures effective RTF from `Sample.addedMs = audioMs + gapMs`.

## Test map

| Area | Guarding test (`app/src/test/java/app/dinle/...`) |
|---|---|
| Actor, restart, idle release, Auto-Eco | `playback/PlaybackEngineTest.kt`, `playback/ResourceGovernorTest.kt` |
| Pacing, runway | `playback/PacingPolicyTest.kt`, `playback/RunwayMonitorTest.kt` |
| Zero buffer, highlight timing | `playback/PcmFeederTest.kt`, `playback/SinkTimelineTest.kt` |
| Ring keys | `playback/PlayedRingTest.kt` |
| Breaths | `playback/CommaBreathStitcherTest.kt`, `playback/CommaBreathPlaybackTest.kt` |
| JNI callback, Piper sentences, TR fold | `tts/SherpaProgressCallbackTest.kt`, `tts/PiperSentencesTest.kt`, `tts/SupertonicGenerationTest.kt` |

## Verification

- `./gradlew :core:test` after any `:core` edit; then `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug`.
- Engine wrapper or keep-rule change: `./gradlew :app:assembleRelease`.
- NEEDS-DEVICE when audio code changed (exact commands in prosona-tts-playback `references/device-checks.md`):
  - RAM / leak: `adb shell dumpsys meminfo app.prosona` before, after 10 min play, after engine switch, after idle
    release; native heap must drop after release.
  - Wake lock: `adb shell dumpsys power | grep -i dinle` held only while playing.
  - Thermal: `adb shell cmd thermalservice override-status 3`, then `reset`; expect Auto-Eco, then recovery.
  - Ear test: both engines, EN and TR, one chapter boundary, a speed and preset change mid-sentence (no gap, no
    stale tempo, highlight in step), lock screen shows the cover.
