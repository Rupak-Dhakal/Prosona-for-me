# TTS & playback regression catalog (v1.7.0 – v1.7.1)

Each entry: **symptom** → the guard in code → the test that holds it. Before you finish, check the diff against every
row. A row that your diff touches must still pass its test, and that test must still assert the same thing.

## A3: planner wired into playback (`0851695`)

| Symptom if broken | Guard | Test |
|---|---|---|
| Voice ~5 % fast at every preset | `SupertonicGeneration.config` passes `params.speed` unscaled (no `NATURAL_SPEED`) | `SupertonicGenerationTest.theCalibratedTempoIsForwardedUnscaled` |
| Skip, Stop or the sleep timer lets the old sentence play on | `restartAt` and `halt` flush the sink before they join the producer | `PlaybackEngineTest.aSkipSilencesTheOldSentenceAtOnce…`, `stopIsSilentAtOnce…`, `theSleepTimerIsSilentAtOnce…` |
| UI shows "playing" until the native call returns after Stop or the sleep timer, or bounces back afterwards | `halt { … }` publishes the end state and flushes the place **before** it joins; `showingStop` shows a Stop that waits behind a join or a load, and `publish` holds IDLE until its message is handled | `PlaybackEngineTest.stopShowsIdleWhileTheNativeCallStillRuns…`, `theSleepTimerShowsPausedWhile…`, `stopWhileTheModelLoads…`, `stopDuringASkipsJoin…` |
| Pauses ×pauseScale² | `pauseScale` applied only in `ProsodyPlanner`; the sink only calls `GapPolicy.framesFor` | `ProsodyPlaybackTest.thePauseScaleIsAppliedOnceInThePlanAndNowhereElse` |
| Faster speed shortens pauses twice | Pause divided by user speed once, in the planner | `ProsodyPlaybackTest.aFasterUserSpeedShortensThePauseOnceAndSpeedsTheVoiceOnce` |
| Governor sees fake buffer, Auto-Eco fires early or late | `Sample.addedMs = audioMs + chunk.gapMs` | `ProsodyPlaybackTest.theGovernorCountsEachSegmentsPlannedPauseAsBufferItAdded` |
| Highlight jumps ahead during a pause | `SinkTimeline` boundary at PCM start; silence after PCM | `SinkTimelineTest.theHighlightStaysOnSentenceOneThroughItsWholeTrailingPause` |
| Allocation spike on a long heading pause | Silence from the `PcmFeeder` zero buffer in pieces of at most `DEFAULT_ZERO_FRAMES` | `SinkTimelineTest.aLongHeadingPauseIsFedInZeroBufferPiecesWithNoLargeWrite` |
| Stale tempo after a Rhythm change | `PcmKey.params` holds calibrated `ttsSpeed` | `PlaybackEngineTest.aPresetChangeRestartsTheCurrentSentenceAtTheNewTempoWithoutAReload` |
| Multi-voice spans at a different pace from narration | Spans use `params` that already hold `plan.ttsSpeed` | `MultiVoicePlaybackTest.everySpanIsReadAtTheSameSpeedAsTheSingleVoiceSentencesAroundIt` |
| Speaker pause lost, or trailing pause doubled | Inner pauses in `SpeechSpanSynthesizer`; trailing pause once from the chunk | `MultiVoicePlaybackTest.speakerSpansGetThePlannedTempoAndKeepTheirInnerPauseWhileTheSentenceGetsItsTrailingPauseOnce` |
| Page turns drift late after long pauses | `recordSentence` subtracts `trailingPauseMs` | `SplitSentenceTurnSchedulerTest.aSectionPauseDoesNotSlowTheCalibratedRate` |

## A3.1: QA blockers (`325d285`)

| ID | Symptom if broken | Guard | Test |
|---|---|---|---|
| P0-1 | User taps Power Saver during Auto-Eco: nothing saved, reverts on Stop | `onSwitchEngine`: the `save` guard in **both** the not-engaged branch and the `target == previous` branch (ends Auto-Eco, `publishRuntime()`, `saveEngineChoice`) | `PlaybackEngineTest.choosingEcoDuringAThermalAutoEcoSavesItAndEndsTheDowngrade`, `PlaybackEngineTest.choosingEcoDuringARunwayAutoEcoSavesItAndEndsTheDowngrade` |
| P0-1 | (Retired in v1.7.1 with the engine picker: `forwardsEngineChoice`, `useEngine` and `EngineChoiceTest` are gone. The `save = true` path stays for the frozen `switchEngine` contract.) | — | — |
| P1-1 | Crash on a stale or empty block list | `SegmentContext.of` uses `chapter.blocks.getOrNull(segment.blockIndex)` | `ProsodyPlannerTest.outOfRangeBlockIndexIsNotAHeading`, `ProsodyPlannerTest.emptyBlockListIsNotAHeading` |
| P1-2 | Calibration polluted by restarts or prosody changes | `SentenceClock` resets on a speed, preset or pause-scale change and on `PLAYING/PAUSED → BUFFERING/PREPARING`; `CompletedSentence` carries its own prosody | `SplitSentenceTurnSchedulerTest.aPresetChangeMidSentenceResetsTheClockAndIsNotClean`, `SplitSentenceTurnSchedulerTest.pauseThenBufferingRestartsTheSentence` |
| P1-3 | "Lowered" chip stuck after Stop, end or error | `onStop()`, `finish()`, `fail()` publish `degraded = false`, then `publishRuntime()` | `PlaybackEngineTest.stopClearsTheDegradedReadout`, `PlaybackEngineTest.theEndOfTheBookClearsTheDegradedReadout`, `PlaybackEngineTest.aFailureClearsTheDegradedReadout` |
| P2-1 | New-session Auto-Eco names the last session's RUNWAY | `sessionEngine()` calls `startAutoEco(ResourceGovernor.Cause.THERMAL)` (`blocksQuality()` is heat alone), never `governor.cause()` | `PlaybackEngineTest.heatAfterARunwaySessionStartsAutoEcoWithTheThermalCause` |
| P2-2 | `1990–1995—` or mixed dashes misread as asides | `LanguageProsodyRules.closesAside` counts only the trailing dash's kind and skips digit-flanked en dashes | `ProsodyPlannerTest.numberRangeEnDashDoesNotOpenAnAside`, `ProsodyPlannerTest.onlyADashOfTheTrailingKindPairsWithIt` |
| P2-3 | Pause slider restarts the sentence on every drag step | Local draft, commit once in `onValueChangeFinished` (see prosona-compose-ui-l10n) | Manual / NEEDS-DEVICE |

## A4: two-axis UI cleanups (`b61cc1c`)

| Symptom if broken | Guard | Test |
|---|---|---|
| An armed Auto-Eco fires after the user's own Power Saver pick and claims it | `endAutoEcoByUser()` also sets `autoEcoPending = false` | `PlaybackEngineTest.choosingEcoWhileAutoEcoIsArmedDisarmsIt` |
| Stop after Auto-Eco writes ECO into Settings | `endAutoEcoSession()` calls `onSwitchEngine(settings().engine, save = false)` | `PlaybackEngineTest.stopAfterAutoEcoReturnsToTheSavedEngineWithoutWritingIt` |
| Persona lost after a Power Saver round trip | Narration resolved per run from `CastVoicing`, never persisted | `PowerSaverCastRoundTripTest.powerSaverIsOneVoiceAndStandardRestoresTheCast` |

## Polish Package 1 (`fc45566`)

| Symptom if broken | Guard | Test |
|---|---|---|
| Dead air between paragraphs | Section/paragraph bases: CALM 700/580, NATURAL 580/470, BRISK 460/360; floors 340/260 (`ProsodyProfile`) | `ProsodyPlannerTest.defaultPausesMatchTheSpecTableWithinJitter` |
| Turkish `â î û` misread by Supertonic | `SupertonicGeneration.sanitizeForSupertonic`, TR only, before JNI | `SupertonicGenerationTest.uppercaseCircumflexesFoldAndCapitalIKeepsItsDot`, `SupertonicGenerationTest.decomposedCircumflexesFoldTheSameWayAndAStrayMarkIsDropped` |
| Digits garbled by Supertonic in every language but English | `NumberSpeller.spell` in `SupertonicGeneration.sanitizeForSupertonic`, before JNI; never in `speakText` (Piper reads digits itself, and offsets, goldens and `TEXT_PIPELINE_VERSION` stay put). Turkish is spelled in `speakText` | `NumberSpellerTest`, `SupertonicGenerationTest.onlyEnglishDigitsReachTheModel` |
| Vietnamese main voice stalls, repeats or drops words | `SupertonicGeneration.modelSpeed`, VI only, by text length | `SupertonicGenerationTest.longVietnameseSentencesArePacedInsideTheRangeTheModelCanSpeak` |
| Ukrainian Piper voice made 0.2 s of noise: a voice trained on letters was given phonemes | `ModelManifest.Eco.readsLetters`, from `"phoneme_type": "text"` in Piper's `<model>.onnx.json` (the .onnx metadata says espeak for every voice), sends `PiperLetters` instead | `PiperLettersTest`, `ModelManifestTest.aVoiceTrainedOnLettersIsKnownByItsConfig` |
| Split-page turn timed at the old tempo after a Rhythm change | `ReaderPager` split-turn `LaunchedEffect`s keyed on `prosodyPreset` | Manual / NEEDS-DEVICE |

## v1.7.1: automatic safety net (Settings redesign PR)

| Symptom if broken | Guard | Test |
|---|---|---|
| Sustained SEVERE never steps down on default settings | `ResourceGovernor.thermalLevel()` PREFER_QUALITY: `sustained(SEVERE)` → ECO | `ResourceGovernorTest.sustainedSevereGoesEcoAfterTheDwellByDefault`, `PlaybackEngineTest.sustainedSevereStepsDownToTheLighterVoiceWithoutSaving` |
| CRITICAL waits 30 s | `thermal >= CRITICAL` → ECO with no dwell | `ResourceGovernorTest.criticalGoesEcoAtOnce`, `ResourceGovernorTest.criticalBlocksQualityAtOnce` |
| Voices flap at MODERATE | `heatHold()`: a THERMAL ECO holds while hotter than `RECOVERY_THERMAL` (LIGHT) | `ResourceGovernorTest.aWarmButNoLongerSeverePhoneKeepsTheLighterVoice`, `PlaybackEngineTest.aWarmPhoneKeepsTheLighterVoiceUntilItIsCool` |
| Stuck on the lighter voice after cooling | `onGovernor` arms `recoverPending`; `onAudible` → `recoverFromAutoEco` (`save = false`) | `PlaybackEngineTest.criticalSwitchesToEcoAtTheNextSentenceStartAndBackOnceCooled`, `PlaybackEngineTest.theWayBackWaitsWhilePausedAndHappensAtTheFirstSentenceHeardAfterResume` |
| Rapid relapse flaps | Relapse back-off doubles `recoveryMs`; heat recovery is one step to FULL, RUNWAY still one level at a time | `ResourceGovernorTest.aRelapseSoonAfterRecoveringDoublesTheNextCoolDown`, `PlaybackEngineTest.heatReturningSoonAfterTheWayBackStepsDownAgainAndWaitsLongerToReturn`, `ResourceGovernorTest.aRunwayEpisodeStillStepsBackOneLevelAtATime` |
| Legacy `autoEco = false` disables the net | `autoEcoAllowed()` ignores `Settings.autoEco` | `PlaybackEngineTest.theRetiredAutoEcoSwitchNoLongerTurnsTheSafetyNetOff` |
| v1.7.0 Power Saver user stranded on Piper | `Settings.withAutomaticSafetyNet()` on read and on every write (restores included) | `SettingsRepositoryTest.aV170PowerSaverStoreReadsAsTheAutomaticSafetyNetAndKeepsEverythingElse`, `SettingsRepositoryTest.restoredBackupsWithEveryOldEngineAndPolicyNameRestoreCleanly` |
| A book with only a lighter voice errors | `preferredEngine()` falls back to the installed engine, never saved, re-resolved per session and book | `PlaybackEngineTest.aBookWithOnlyALighterVoicePlaysOnItWithoutAnErrorOrAWrite` |

## v1.7.1: intra-sentence comma breathing (PR 4)

| Symptom if broken | Guard | Test |
|---|---|---|
| Breath where the author wrote a dash (`—`/`–` became `, ` in speakText) | `CommaBreathPlanner` reads display text; Sona plans on `item.context.displayText`, Persona on each slice's display | `CommaBreathPlannerTest.dashesAreNeverBreathsEvenThoughSpeakTextTurnsThemIntoCommas`, `CastPlannerTest.clausesArePlannedOnDisplayTextSoAnAsideDashIsNoBreath` |
| Breath inside `1,000` / `3,5`, a short list or `"yes, sir"` | Digit-flanked commas skipped; list and quote/bracket floors | `CommaBreathPlannerTest.aThousandsCommaIsNeverASplitPoint`, `CommaBreathPlannerTest.aShortSerialListIsNeverBroken`, `CommaBreathPlannerTest.aShortQuotedOrBracketedAsideIsNeverBroken` |
| Short sentences chopped (`"Well, I think so."`) | ≥ 4 words and ≥ 20 chars on both sides, the right side being the whole remainder | `CommaBreathPlannerTest.shortSentencesAreNeverSplit`, `CommaBreathPlannerTest.nineteenCharactersAreTooFewEvenWithFourWords`, `CommaBreathPlannerTest.fourWordsAndTwentyCharactersOnBothSidesSplit` |
| A run-on sentence multiplies engine calls and starves the runway | `MAX_SPLITS` = 3 (≤ 4 calls per sentence or span) | `CommaBreathPlannerTest.aRunOnSentenceStopsAtTheSplitCap` |
| Breath inaudible at 1.0× (trimmed clause edges swallow it), or as long as a sentence end | Bases CALM 240 / NATURAL 180 / BRISK 120 ms (raised 1.5× after device listening), each below its preset's shortest boundary base | `ProsodyPlannerTest.commaBreathBasesAreExactPerPreset`, `ProsodyPlannerTest.theCommaBreathStaysBelowEveryBoundaryPauseOfItsPreset` |
| Breath ×pauseScale², or not shortened by speed | `commaPauseMs` planned once in `ProsodyPlanner`; `breathFrames` is the only conversion | `ProsodyPlannerTest.commaBreathIsScaledOnceByThePauseScale`, `CommaBreathStitcherTest.breathFramesAreSampleRateTimesMillisecondsOverAThousand` |
| Stale breath replayed after Rhythm or pause-scale change | `PcmKey.commaPauseMs` (0 when unsplit) | `CommaBreathPlaybackTest.aPauseScaleChangeMissesOnlyTheSentencesThatBreathe`, `CommaBreathPlaybackTest.aPresetChangeResynthesizesTheBreathAtTheNewLengthWithoutAReload`, `PlayedRingTest.aDifferentCommaBreathMissesEvenAtTheSameTempoAndScale` |
| Trailing pause doubled or moved into the buffer | Breath inside PCM, trailing pause on `chunk.gapMs` only | `CommaBreathPlaybackTest.sonaReadsEachClauseApartWithTheExactBreathAndOneTrailingPause` |
| Extra pause at a quote/attribution boundary in Persona | Clauses per span; `SpeechSpanSynthesizer` joins spans with the old gaps only | `SpeechSpanSynthesizerTest.aLongLineBreathesInsideItsSpanAndKeepsTheVoiceChangeGapAtTheBoundary`, `CommaBreathPlaybackTest.personaBreathesInsideALongLineAndKeepsTheVoiceChangeGapAtItsBoundary` |
| Skip/Stop still synthesizes the rest of a sentence | `isCancelled()` + `ensureActive()` between clauses | `CommaBreathStitcherTest.aCancelledClauseCancelsTheSentence`, `CommaBreathPlaybackTest.aSkipDuringASentenceStopsBeforeItsRemainingClauses` |
| Governor counts the breath twice or not at all | `audioMs` from the stitched PCM, `+ chunk.gapMs` once | `CommaBreathPlaybackTest.theGovernorCountsTheBreathOnceInsideTheBufferAndThePauseOnceOnTheChunk` |
| Split-page turn early inside a breathing sentence | `recordSentence` subtracts only the trailing pause | `SplitSentenceTurnSchedulerTest.commaBreathsStayInTheSentencesTimeSoATurnInsideABreathingSentenceIsNotEarly` |

## Anti-patterns seen in review

- Calling `GapPolicy.gapMs(endsBlock, isHeading, pauseScale)` for a trailing pause. It is the pre-v1.7 table and is
  now only the multi-voice inner pause.
- Reading `run.params.speed` as the engine tempo. It is user speed; the plan's `ttsSpeed` is the tempo.
- Deriving narration or engine UI from `PlaybackState.engine` alone. Runtime truth is `runtimeState`; preference
  truth is Settings.
- Persisting anything from `onGovernor`, `startAutoEco`, `endAutoEcoSession`, `sessionEngine` or `recoverFromAutoEco`.
- Reintroducing an engine, Auto-Eco or thermal toggle, or a "Use main voice" override on the safety-net notice.
- Looking for comma breaths in `speakText`, or injecting punctuation, ellipses or filler into any text to make one.
  Breaths are zero PCM written by `CommaBreathStitcher`, nothing else.
- Planning clauses across a whole multi-voice sentence: a breath would land on a span boundary on top of `GAP_MS`.

## Doc drift noted (do not "fix" code to match)

- `SplitSentenceTurnScheduler.recordSentence` KDoc says "up to 1,050 ms at a section break". That was the old CALM
  section base; the current base is 700 ms (the planner ceiling is still 2,200 ms).
- Spec §3 item 6 cites `PlaybackEngine.kt:326-333` and `SynthesisPipeline.kt:187`. Those line numbers predate A3.
