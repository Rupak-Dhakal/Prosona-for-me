# TTS & playback verification

## JVM gates (run in the container)

```bash
./gradlew :core:test --tests 'app.dinle.core.prosody.*'
```

```bash
./gradlew :app:testDebugUnitTest --tests 'app.dinle.playback.*' --tests 'app.dinle.tts.*' --tests 'app.dinle.ui.reader.paging.SplitSentenceTurnSchedulerTest' --tests 'app.dinle.ui.reader.EngineChoiceTest' --tests 'app.dinle.ui.reader.EngineStatusTest'
```

Finish with the full gate from `CLAUDE.md` (`./gradlew :core:test`, then the app line). The invariant gate is
`./scripts/qa-gate.sh` with the `--lock-room 5` and two `--lock-file` flags from spec §7.

## Thermal behaviour to expect

`DeviceSignals` maps `PowerManager` status to `ResourceGovernor.Thermal`. A status must hold for
`ResourceGovernor.THERMAL_DWELL_MS` (30 s) before it acts.

| `override-status` | Thermal | `PREFER_QUALITY` (default) | `ADAPTIVE` |
|---|---|---|---|
| 2 | MODERATE | FULL steps | REDUCED (4 steps) after dwell |
| 3 | SEVERE | FULL steps, producer paces only | ECO level → Auto-Eco at next sentence start (if `autoEco` and an Eco voice exist) |
| 4 | CRITICAL | ECO level → Auto-Eco at next sentence start | ECO level → Auto-Eco |

So to see Auto-Eco on default settings, use status **4**. Status 3 on default settings should only pace.

## NEEDS-DEVICE checklist (copy into the phase report)

1. **Auto-Eco, user takes over (A3.1 P0-1)**: Start a QUALITY book, then run
   `adb shell cmd thermalservice override-status 4` and wait about 35 s. The snackbar and the "Power Saver · auto"
   pill appear. Open the Listening sheet and tap **Power Saver**. Tap Stop, then Play. Expected: still Power Saver,
   no runtime notice, and Settings shows Power Saver. Finish with `adb shell cmd thermalservice reset`.
2. **Auto-Eco reverts on Stop when the user did nothing**: Repeat the override without tapping. Run
   `adb shell cmd thermalservice reset`, wait out the dwell, tap Stop, then Play. Expected: Standard at full quality,
   Settings untouched.
3. **Governor log**: Run `adb logcat -s DinleGovernor:I EngineManager:I PlaybackEngine:I` during steps 1–2. Expect
   `level FULL->ECO cause=THERMAL`, and no `EngineManager` reload on a Rhythm or speed change.
4. **Wake lock only while active**: Run `adb shell dumpsys power | grep -i dinle` while playing (expect
   `dinle:tts`), then again after Pause and after Stop (expect none).
5. **Flat native heap**: Run `adb shell dumpsys meminfo app.prosona` at the start, then after 10 minutes of
   playback with three CALM / NATURAL / BRISK switches. Native Heap should stay flat.
6. **Pause audibility**: At 1.0×, CALM, pause scale 1.00, the gap between paragraphs is about 580 ms and between
   sections about 700 ms (±8 %). Neither should feel like dead air.
7. **Turkish circumflex**: In a TR book on Standard, a sentence with `millî`, `Hâlâ` and `MAHKÛM` is spoken with
   plain vowels, while the screen still shows the circumflexes.
8. **Cold restart**: Run `adb shell am force-stop app.prosona`, reopen and resume. The position is kept and no stale
   tempo audio plays.
