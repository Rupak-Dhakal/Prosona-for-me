---
name: prosona-tts-playback
description: >-
  Playbook for Prosona's speech path: prosody planning, sherpa-onnx engines, the PlaybackEngine actor, the PCM sink
  and the reader's sentence clock. Trigger on: editing or debugging core/prosody (ProsodyPlanner, ProsodyProfile,
  SegmentContext as the planner consumes it), SherpaSupertonicEngine / SupertonicGeneration, SherpaPiperEngine,
  EngineManager, PlaybackEngine, EffectivePlaybackState / runtimeState, ResourceGovernor, Auto-Eco, RunwayMonitor,
  SynthesisPipeline, SpeechSpanSynthesizer, CommaBreathPlanner / CommaBreathStitcher (comma breaths), AudioTrackSink,
  SinkTimeline, PcmFeeder, PcmChunk / GapPolicy, PlayedRing, SplitSentenceTurnScheduler / SentenceClock; symptoms such
  as wrong tempo, doubled or missing pauses, a breath in a list or at a dash, stale audio after a Rhythm change,
  highlight drift, Auto-Eco not ending or reverting on Stop, a stuck degraded
  chip, thermal behaviour, or Turkish circumflex mispronunciation. Do NOT trigger on: EPUB/PDF import, Segmenter,
  SpeechNormalizer, TextCleaner or BookCastAnalyzer heuristics (use prosona-epub-pdf-pipeline); Compose layout,
  strings, theming or TalkBack copy (use prosona-compose-ui-l10n); release, CI or F-Droid work (CLAUDE.md and
  scripts/qa-gate.sh own those).
---

# Prosona TTS & Playback

The speech path runs **plan → synthesize → sink → ear**. Every quantity on it (tempo, trailing pause, silence frames,
runtime state) has exactly one **owner**. Most regressions in the v1.7.0 cycle came from a second place quietly
applying something its owner had already applied. `CLAUDE.md` holds the global threading, actor and wake-lock rules.
This skill covers the domain contracts that sit under them.

## Workflow

1. **Locate the seam.** Find the file in the map below. A change touching more than one layer (planner, pipeline,
   sink, actor, reader) needs a test at each layer. Done when you can name the owner of every value your change
   reads or writes.
2. **Check single application.** For tempo, pause, comma breath, `pause_scale` and silence frames, trace the value from
   `ProsodyPlanner.plan` to the ear and confirm it is multiplied once (rules below). Done when no new `* pauseScale`,
   speed multiplier or ms→frames conversion appears outside its owner.
3. **Write the test first.** Extend the guarding test class from the test map, or add a case to it. Done when the
   new case fails on the unfixed code.
4. **Run the fast loop.** Run `./gradlew :core:test` after any `:core` edit, then the targeted `:app` tests (see
   `references/device-checks.md`). Done when everything passes.
5. **Walk the regression catalog.** Check the diff against every entry in `references/regressions.md`. Done when
   each entry is either untouched by the diff or still covered by its named test.
6. **Report device checks.** Anything audible, thermal or wake-lock related goes in the report as NEEDS-DEVICE, with
   the exact command from `references/device-checks.md`.

## Invariant 1: single application (tempo and pause)

- `ProsodyPlanner.plan(context, language, preset, userSpeed, pauseScale)` in
  `core/src/main/kotlin/app/dinle/core/prosody/ProsodyPlanner.kt` is the **only** place that:
  - calibrates tempo: `calibrateTempo` = `userSpeed × ProsodyProfile.baseTempo`, clamped to `0.5f..2.0f`, the
    `SynthesisParams` window;
  - computes `trailingPauseMs`, applying `pauseScale` once (clamped `0.5f..2.0f`), inverse to user speed, with
    deterministic ±8 % jitter, clamped to the floor (`floor × √scale`, never under `MIN_PAUSE_MS` = 90) and
    `MAX_PAUSE_MS` = 2200.
- `SynthesisPipeline.Run.params.speed` is the **user's** speed. The pipeline plans once per segment and synthesizes
  with `run.params.copy(speed = plan.ttsSpeed)`. Never pass `Run.params` to an engine directly.
- `SupertonicGeneration.config` passes `params.speed` to sherpa unscaled. The old hidden `NATURAL_SPEED = 1.05f` is
  gone: its pace is now the `BRISK` preset. `SherpaPiperEngine` passes the same `params.speed` (sherpa applies it as
  `length_scale / speed`). Neither engine may add a multiplier. The one exception (v1.8.0) is
  `SupertonicGeneration.modelSpeed`: Vietnamese only, × 1 up to 30 characters rising to × 1.6 from 75 on (then held in
  1.2..2.0), because the model plans up to twice the time long Vietnamese sentences need. It corrects the model's clock; plan, pauses and Piper never see it.
- `PcmChunk.gapMs` carries `plan.trailingPauseMs` as is. `GapPolicy.framesFor(gapMs, sampleRateHz)` in
  `app/src/main/java/app/dinle/playback/PcmChunk.kt` is the one ms→frames conversion, called from
  `SinkTimeline.enqueue`.
- `PcmFeeder` writes silence from one fixed zero buffer (`DEFAULT_ZERO_FRAMES` = 8,192 frames), in pieces of at most
  that size. Silence is never materialised, so a 2.2 s heading pause at 44.1 kHz costs no allocation.
- `GapPolicy.gapMs(...)` survives **only** to size the pause *inside* a multi-voice sentence. It never sizes a
  trailing pause.
- **Comma breath (v1.7.1)**: `ProsodyPlan.commaPauseMs` is `ProsodyProfile.commaBreathMs` (CALM 240, NATURAL 180,
  BRISK 120) × clamped `pauseScale` ÷ clamped user speed, computed once in the planner, exact (no jitter, no floor).
  The bases were raised 1.5× on device: each clause's edges are trimmed, so smaller breaths vanished into the word
  flow at 1.0×. Each stays below its preset's shortest boundary pause, so a breath never sounds like a sentence end.
  `CommaBreathStitcher.breathFrames` (`sampleRate × ms / 1000`, rounded down) is its one ms→frames conversion. Nothing
  else scales it.

## Invariant 2: preference vs runtime (the actor)

- `PlaybackState` is frozen (`TtsContracts.kt`). What really plays lives on `PlaybackEngine.runtimeState`
  (`EffectivePlaybackState`: `effectiveEngine`, `effectiveNarrationMode`, `governorLevel`, `degraded`,
  `downgradeReason`, `prosodyPreset`). It is rebuilt only by `publishRuntime()` from actor state, and it is
  read-only.
- **Auto-Eco and the governor never write a preference.** `ResourceGovernor` has no DataStore or Room access, and
  every Auto-Eco or Stop path calls `onSwitchEngine(..., save = false)`. Only `save = true`, meaning a user pick,
  reaches `saveEngineChoice`.
- Every Play-from, skip, speed, prosody, voice, cast and engine change goes through `restartAt` (epoch++, flush the
  sink, cancel and join the producer, optional prepare, start). Add no second restart path.
- `onSetProsody` returns early when neither preset nor scale changed. Otherwise it publishes the runtime state and
  restarts the current sentence. It never reloads the model.
- **The lighter voice is an automatic safety net (v1.7.1)**, with no switch anywhere: sustained SEVERE
  (`THERMAL_DWELL_MS`, 30 s) or CRITICAL (at once) → ECO level → Auto-Eco at the next sentence start. It exits only at
  LIGHT or cooler held for `RECOVERY_MS` (relapses double it), then `recoverFromAutoEco` returns to
  `preferredEngine()` at the first sentence heard. RUNWAY Auto-Eco stays session-scoped. Every step is `save = false`.
- `Settings.withAutomaticSafetyNet()` (SettingsRepository, on read and on every write) pins `engine = QUALITY`,
  `autoEco = true`, `governorMode = PREFER_QUALITY`, so legacy ECO / ADAPTIVE stores and backups never strand a user.
  `preferredEngine()` falls back to the installed engine for a language with no main voice, never saved.
- The exact A3.1/A4/v1.7.1 guards (the `save` branches, `endAutoEcoByUser`, degraded clearing, the THERMAL cause,
  hysteresis and recovery) are listed with their tests in `references/regressions.md`. Read it before touching
  `onSwitchEngine`, `sessionEngine`, `onGovernor`, `recoverFromAutoEco`, `onStop`, `finish`, `fail` or
  `ResourceGovernor.thermalLevel`.

## Invariant 3: cache and timing

- **`PlayedRing` holds speech only.** Single-voice entries never include the sink's trailing silence; the pause
  travels on the chunk and is re-planned on replay. `PcmKey` includes the full `SynthesisParams` with the
  **calibrated** `ttsSpeed`, so a CALM / NATURAL / BRISK switch misses the ring instead of replaying audio at the
  old tempo. Nothing reloads ONNX.
- **Comma breaths are inside the buffer**, so `PcmKey.commaPauseMs` holds the breath a buffer was stitched with, or `0`
  when it was made in one piece. A preset or pause-scale change misses only the sentences that breathe; the others keep
  their entry. Never key a breathing buffer without it (equal `ttsSpeed` does not mean an equal breath).
- A multi-voice buffer bakes in its inner speaker pauses, so its `PcmKey.pauseScale` is `run.pauseScale`. A
  single-voice key uses `1f`.
- **The governor is told the real buffer added:** `ResourceGovernor.Sample.addedMs = audioMs + chunk.gapMs`, which
  feeds `RunwayMonitor.effectiveRtf`. Report the planned gap, never a fixed `GapPolicy` constant. `audioMs` already
  holds the comma breaths (they are PCM), so they count once; `synthMs` spans every clause call.
- **Multi-voice** (`SpeechSpanSynthesizer.synthesize`): every span gets the run's calibrated params (only `voiceId`
  changes, never a reload). There is `GAP_MS` = 55 between voices, a sentence pause after a `pauseAfter` span, and
  `plan.trailingPauseMs` once, at the segment boundary, from the sink.
- **Sentence clock**: `SentenceClock.onState` takes `(status, current, speed, preset, pauseScale, nowMs)`. It
  reports each `CompletedSentence` with the prosody it was heard at (`speed` is derived through `calibrateTempo`).
  It resets, and is no longer clean, on a mid-sentence speed, preset or pause-scale change, or on
  `PLAYING/PAUSED → BUFFERING/PREPARING`. `SplitSentenceTurnScheduler.recordSentence(chars, audibleMs, speed,
  trailingPauseMs)` subtracts the planned pause before calibrating. `ReaderViewModel` re-plans that pause with
  `ProsodyPlanner` for the completed sentence. Comma breaths and multi-voice inner gaps are *not* subtracted: they lie
  inside the sentence, so they belong to its rate and a split-page turn inside it is not early.
- **The highlight follows the ear.** `SinkTimeline` registers a boundary at the first frame of each chunk's PCM. The
  chunk's silence follows its own PCM, so the highlight and position stay on sentence N through its pause (and through
  its comma breaths, which are part of that PCM).

## Invariant 5: comma breathing on display text (v1.7.1)

- `CommaBreathPlanner.clauses(displayText, language)` (`core/src/main/kotlin/app/dinle/core/prosody/CommaBreathPlanner.kt`) reads **display
  text only**. `SpeechNormalizer` turns aside dashes into commas and spells `3,5`, so planning on `speakText` breathes
  where the author wrote none. Segments, offsets, `speakText` and `TEXT_PIPELINE_VERSION` never change.
- A comma breathes only if: whitespace follows it (past a closing quote) and no digit flanks both sides; both the
  clause it closes and **the whole remainder** have ≥ `MIN_WORDS` (4) words and ≥ `MIN_CHARS` (20) chars (whitespace
  runs count as one, the comma counts); the same floor holds inside its quotes or brackets; it is not in a short list
  (an item under 4 words between commas beside it, or a 1–2 word item before and/or/ve/veya right after it unless a
  clause opener like but/ama follows); and fewer than `MAX_SPLITS` (3) breaths were taken. Otherwise one `Clause`
  (the whole text) is returned and synthesis is the earlier single call.
- A non-final clause **keeps its comma** (`"And then it started,"`): neither engine wrapper strips it, and
  `Pcm.trimSilence` trims any silence the model adds after it, so it never stacks with the breath.
- **Sona**: `SynthesisPipeline` asks `CommaBreathStitcher.prepare` (clauses via `SpeechPrep.speakSpan`, so rules and
  normalizer apply per clause) and `CommaBreathStitcher.speak`, which is one `host.synthesize` with the whole text unless
  `commaPauseMs > 0` and there are ≥ 2 clauses. ECO breathes too.
- **Persona**: `CastPlanner` fills `SpeechSpan.clauses` from each slice's own display text (only the last clause of a
  character's words gets `CastNames.closedSpeech`). `SpeechSpanSynthesizer` stitches clauses **inside** a span; joins
  between spans keep `GAP_MS` / the sentence pause, so a breath never lands on a span boundary.
- Between clauses the stitcher checks `isCancelled()` (epoch) and `ensureActive()`, so Stop, Seek and Skip never
  synthesize the remaining clauses. Every clause is a separate `TtsEngine.synthesize`, so Supertonic's TR circumflex
  fold applies to each.

## Invariant 4: Supertonic Turkish circumflex guard

- Supertonic 3's Turkish voice misreads `â î û`. `SupertonicGeneration.sanitizeForSupertonic(text, language)`,
  inside `app/src/main/java/app/dinle/tts/SherpaSupertonicEngine.kt`, folds them for `BookLanguage.TR` only, right
  before `generateWithConfigAndCallback`:
  - `â→a`, `î→i`, `û→u`, `Â→A`, `Û→U`;
  - `Î→İ` (dotted), because Turkish `I` is a different letter;
  - decomposed `I` + U+0302 becomes `İ`; a stray U+0302 is dropped;
  - `ç ğ ı İ ö ş ü` pass through unchanged.
- The fold belongs there and **nowhere in `:core`**. `TextCleaner` and `SpeechNormalizer` must keep circumflexes in
  display text and `speakText` (guarded by `CircumflexPreservationTest`; see prosona-epub-pdf-pipeline). Piper and
  English text are untouched.

## Key file map

| Concern | File |
|---|---|
| Presets, profiles, `ProsodyPlan`, `SegmentContext` | `core/src/main/kotlin/app/dinle/core/prosody/ProsodyModels.kt` |
| Boundary classification, tempo, pause, comma breath | `core/src/main/kotlin/app/dinle/core/prosody/ProsodyPlanner.kt` |
| Where a sentence breathes (display text) | `core/src/main/kotlin/app/dinle/core/prosody/CommaBreathPlanner.kt` |
| Punctuation reading (ellipsis, dash asides) | `core/src/main/kotlin/app/dinle/core/prosody/LanguageProsodyRules.kt` |
| QUALITY engine, `SupertonicGeneration` | `app/src/main/java/app/dinle/tts/SherpaSupertonicEngine.kt` |
| ECO engine | `app/src/main/java/app/dinle/tts/SherpaPiperEngine.kt` |
| Only sherpa caller, `tts-synth` thread | `app/src/main/java/app/dinle/tts/EngineManager.kt` |
| Actor, `restartAt`, Auto-Eco, `runtimeState` | `app/src/main/java/app/dinle/playback/PlaybackEngine.kt` |
| Runtime readout, `DowngradeReason` | `app/src/main/java/app/dinle/playback/EffectivePlaybackState.kt` |
| Levels, causes, `blocksQuality` | `app/src/main/java/app/dinle/playback/ResourceGovernor.kt` |
| Starvation detection | `app/src/main/java/app/dinle/playback/RunwayMonitor.kt` |
| Producer, per-segment plan, ring lookup | `app/src/main/java/app/dinle/playback/SynthesisPipeline.kt` |
| Multi-voice joins | `app/src/main/java/app/dinle/playback/SpeechSpanSynthesizer.kt` |
| Clause prep and breath stitching (Sona and Persona) | `app/src/main/java/app/dinle/playback/CommaBreathStitcher.kt` |
| Per-span clauses, `closedSpeech` | `app/src/main/java/app/dinle/playback/CastPlanner.kt` |
| Segment + `SegmentContext` walk | `app/src/main/java/app/dinle/playback/SegmentSource.kt` |
| `PcmChunk`, `GapPolicy` | `app/src/main/java/app/dinle/playback/PcmChunk.kt` |
| `AudioTrack` thread (`tts-audio`) | `app/src/main/java/app/dinle/playback/AudioTrackSink.kt` |
| Pure frame arithmetic | `app/src/main/java/app/dinle/playback/SinkTimeline.kt` |
| Zero-buffer writer | `app/src/main/java/app/dinle/playback/PcmFeeder.kt` |
| Replay cache, `PcmKey` | `app/src/main/java/app/dinle/playback/PlayedRing.kt` |
| `SentenceClock`, split-page turns | `app/src/main/java/app/dinle/ui/reader/paging/SplitSentenceTurnScheduler.kt` |

## Test map

| Behaviour | Guarding test |
|---|---|
| Tempo and pause tables, jitter, clamps, dash and ellipsis rules, `commaPauseMs` | `core/src/test/kotlin/app/dinle/core/prosody/ProsodyPlannerTest.kt` |
| Comma split rules: floor, lists, numbers, dashes, quotes, cap | `core/src/test/kotlin/app/dinle/core/prosody/CommaBreathPlannerTest.kt` |
| Breath frames, one-call fast path, cancellation between clauses | `app/src/test/java/app/dinle/playback/CommaBreathStitcherTest.kt` |
| Breaths through the engine: Sona, ECO, Persona, ring, governor, skip | `app/src/test/java/app/dinle/playback/CommaBreathPlaybackTest.kt` |
| Plan reaches engine and sink exactly once | `app/src/test/java/app/dinle/playback/ProsodyPlaybackTest.kt` |
| Gap frames, zero-buffer pieces, highlight through the pause | `app/src/test/java/app/dinle/playback/SinkTimelineTest.kt`, `app/src/test/java/app/dinle/playback/PcmFeederTest.kt` |
| Ring keys and retention | `app/src/test/java/app/dinle/playback/PlayedRingTest.kt` |
| Multi-voice tempo and pauses, breaths inside spans | `app/src/test/java/app/dinle/playback/MultiVoicePlaybackTest.kt`, `app/src/test/java/app/dinle/playback/SpeechSpanSynthesizerTest.kt` |
| Per-span clauses on display text | `app/src/test/java/app/dinle/playback/CastPlannerTest.kt` |
| Actor, Auto-Eco, runtime state | `app/src/test/java/app/dinle/playback/PlaybackEngineTest.kt`, `app/src/test/java/app/dinle/playback/ResourceGovernorTest.kt` |
| Effective RTF counts the gap | `app/src/test/java/app/dinle/playback/RunwayMonitorTest.kt` |
| Safety-net normalization of legacy prefs and backups | `app/src/test/java/app/dinle/data/SettingsRepositoryTest.kt` |
| Sentence clock and calibration | `app/src/test/java/app/dinle/ui/reader/paging/SplitSentenceTurnSchedulerTest.kt` |
| Unscaled speed, TR circumflex fold | `app/src/test/java/app/dinle/tts/SupertonicGenerationTest.kt` |

## References

- `references/regressions.md`: the A2–v1.7.1 regression catalog (symptom, guard, test). Read it before any
  change to `PlaybackEngine`, `ResourceGovernor`, `SynthesisPipeline`, `PlayedRing`, `SentenceClock`, `CastPlanner`
  or `CommaBreathPlanner`.
- `references/device-checks.md`: the Gradle targets and the adb thermal, wake-lock and memory checks, with what each
  governor mode should do at each thermal status.
- `docs/specs/sona-persona-prosody.md` §5: the locked pause and tempo tables. The planner is the source of truth
  where they differ (see the drift notes in `references/regressions.md`).
