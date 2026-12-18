# TTS & playback verification

## JVM gates (run in the container)

```bash
./gradlew :core:test --tests 'app.dinle.core.prosody.*'
```

```bash
./gradlew :app:testDebugUnitTest --tests 'app.dinle.playback.*' --tests 'app.dinle.tts.*' --tests 'app.dinle.ui.reader.paging.SplitSentenceTurnSchedulerTest' --tests 'app.dinle.ui.reader.EngineStatusTest' --tests 'app.dinle.data.SettingsRepositoryTest'
```

Finish with the full gate from `CLAUDE.md` (`./gradlew :core:test`, then the app line). The invariant gate is
`./scripts/qa-gate.sh` with the `--lock-room 5` and two `--lock-file` flags from spec §7.

## Thermal behaviour to expect

`DeviceSignals` maps `PowerManager` status to `ResourceGovernor.Thermal`. Since v1.7.1 the stored policy always reads
`PREFER_QUALITY` (`Settings.withAutomaticSafetyNet()`), and the lighter (Piper) voice is an always-on safety net with
no switch. `ADAPTIVE` survives only as a dormant governor mode for old values and its tests.

| `override-status` | Thermal | Default (`PREFER_QUALITY`) |
|---|---|---|
| 1 | LIGHT | FULL steps; the cool-down clock runs |
| 2 | MODERATE | FULL steps; a lighter voice already in use **stays** (hysteresis) |
| 3 | SEVERE | After `THERMAL_DWELL_MS` (30 s): ECO level → Auto-Eco at the next sentence start |
| 4 | CRITICAL | At once: ECO level → Auto-Eco at the next sentence start |

Way back: at LIGHT or cooler (forecast headroom < 1.0) held for `RECOVERY_MS` (120 s, doubled after a relapse within
10 min, up to 960 s), the level returns to FULL in one step and the main voice resumes at the first sentence heard
after that, with `save = false`. A RUNWAY Auto-Eco never recovers mid-session; it ends with the session.

## NEEDS-DEVICE checklist (copy into the phase report)

1. **Safety net in and out (v1.7.1)**: Start a main-voice book, then run
   `adb shell cmd thermalservice override-status 4`. Within a sentence: the calm snackbar "Device is warm — using a
   lighter voice temporarily." (no action button) and the "Lighter voice · auto" pill. The Listening sheet shows only
   a notice card, no engine row and no override. Run `adb shell cmd thermalservice reset` and keep playing about
   2–3 minutes. Expected: the main voice returns at a sentence start, and Settings shows no engine choice at all.
2. **SEVERE needs its dwell**: Run `adb shell cmd thermalservice override-status 3`. Nothing changes for about 30 s,
   then the lighter voice takes over. Then `override-status 2`: it stays lighter (no flapping) until
   `adb shell cmd thermalservice reset` and the cool-down pass.
3. **Governor log**: Run `adb logcat -s DinleGovernor:I EngineManager:I PlaybackEngine:I` during steps 1–2. Expect
   `level FULL->ECO cause=THERMAL`, later `auto-eco ended: cooled`, and no `EngineManager` reload on a Rhythm or
   speed change.
4. **Wake lock only while active**: Run `adb shell dumpsys power | grep -i dinle` while playing (expect
   `dinle:tts`), then again after Pause and after Stop (expect none).
5. **Flat native heap**: Run `adb shell dumpsys meminfo app.prosona` at the start, then after 10 minutes of
   playback with three CALM / NATURAL / BRISK switches. Native Heap should stay flat.
6. **Pause audibility**: At 1.0×, CALM, pause scale 1.00, the gap between paragraphs is about 580 ms and between
   sections about 700 ms (±8 %). Neither should feel like dead air.
7. **Turkish circumflex**: In a TR book on the main voice, a sentence with `millî`, `Hâlâ` and `MAHKÛM` is spoken with
   plain vowels, while the screen still shows the circumflexes.
8. **Cold restart**: Run `adb shell am force-stop app.prosona`, reopen and resume. The position is kept and no stale
   tempo audio plays.
9. **Comma breathing (v1.7.1)**: In *Hamlet* (EN) play I.i from "And then it started, like a guilty thing" and in
   *Suç ve Ceza* (TR) a long sentence with a mid-sentence comma, in Sona and then Persona. Expect a clear breath at the
   comma (about 240 / 180 / 120 ms at Sakin / Doğal / Akıcı, pause scale 1.00), no breath in short sentences, short
   lists, numbers or at dashes, and the clause before the breath **not hurried** (Supertonic predicts one duration
   per call; device fix 7 saw short standalone fragments rushed). Switch Sakin → Akıcı and drag Duraklama ölçeği
   mid-sentence: the breath changes at once, and `adb logcat -s EngineManager:I` shows no reload.
