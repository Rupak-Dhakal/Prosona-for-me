---
name: android-device-compatibility
description: >-
  Gate for any change whose behaviour can differ by Android version, device class, screen or ABI. Trigger on:
  minSdk 26 / targetSdk 36 / compileSdk 37 guards (Build.VERSION.SDK_INT, @RequiresApi), runtime permissions,
  POST_NOTIFICATIONS, FOREGROUND_SERVICE_MEDIA_PLAYBACK, per-app locales (locales_config, AppLocaleController),
  enableEdgeToEdge and window insets, DinleApp.onTrimMemory, native heap or dumpsys meminfo, idle engine release,
  DeviceSignals, thermal status or headroom, Doze, WakeLockHolder, low-end CPU or RTF budgets, compact or landscape
  layouts (BoxWithConstraints, ReaderListenStage), 200% font scale, the AMOLED palette, PdfBox-Android, arm64-v8a or
  16 KB page alignment, and the API 26 / API 36 android-integration emulator matrix. Symptoms: a crash only on
  Android 8, a missing notification on Android 13+, content under the navigation bar, an OOM or RSS that never
  drops, a phone that heats up, a clipped layout in landscape. Do NOT trigger on: synthesis, actor or sink logic
  (use android-audio-engineering / prosona-tts-playback); copy and screen contracts (use prosona-compose-ui-l10n);
  signing, packaging or release workflows (use android-release-validation).
---

# Android Device Compatibility (Prosona)

Prosona runs from Android 8.0 (API 26) phones with little RAM to current flagships, offline, with a native TTS
engine that is the largest thing in its heap. Most compatibility bugs pass every JVM test: an API guard missing on
one branch, a layout that only clips in landscape, a release that never frees native memory. This skill lists the
device-facing rules and where each is checked. Sibling skills own the deep contracts; this one cross-references them.

## Workflow

1. **Name the axis.** API level, memory, thermal/power, display, or ABI. Each has a section below. Done when every
   axis the diff touches is listed.
2. **Guard by API, not by device.** Every call above API 26 sits behind `Build.VERSION.SDK_INT` with
   `@RequiresApi` on the helper, inline so lint sees it (pattern: `DeviceSignals`, `AppLocaleController.create`).
   Done when `./gradlew :app:lintDebug` reports no new API-level error.
3. **Run the gate:** `./scripts/qa-gate.sh --base origin/main`.
4. **Report NEEDS-DEVICE / NEEDS-CI** with the exact command from the checklist at the end.

## 1. API levels (`minSdk 26` → `targetSdk 36`, `compileSdk 37`)

- `app/build.gradle.kts`: `minSdk = 26`, `targetSdk = 36`, `compileSdk` `release(37) { minorApiLevel = 1 }`.
  compileSdk 37 only widens the build-time API surface; runtime behaviour follows targetSdk 36. Never call an API
  37 method unguarded because it compiles.
- **API 26–28:** no `PowerManager` thermal listener (API 29) and no `getThermalHeadroom` (API 30). `DeviceSignals`
  guards both; below 29 the governor runs on the runway rule alone. Keep that fallback when adding a signal.
- **API 26 instrumented tests:** `.github/workflows/android-integration.yml` runs `:app:connectedDebugAndroidTest`
  on API 36 for PRs and pushes, and on API 26 + 36 on the Sunday schedule or a `matrix` dispatch. The API 26
  emulator can fail `adb logcat -c` while booting, hence `|| true` on that line only. Test code must run on API 26
  (`app/src/androidTest`: Room migrations, DAOs, backup rollback, `PdfBoxDocumentReaderTest`).
- **Android 13+ (API 33):** `POST_NOTIFICATIONS` is requested once, at first play, not at launch
  (`MainActivity.askForNotificationsOnce`, guarded by `TIRAMISU`). Playback must work when it is denied.
  Per-app locales use the framework store from API 33 (`android:localeConfig="@xml/locales_config"`, `en` + `tr`)
  and a prefs store below it (`AppLocaleController`, test `AppLocaleControllerTest`). Add a language to both.
- **Android 14+ (API 34):** `PlaybackService` declares `foregroundServiceType="mediaPlayback"` and the manifest
  requests `FOREGROUND_SERVICE_MEDIA_PLAYBACK`. Media3's `MediaSessionService` starts and stops the foreground
  service; do not call `startForeground` yourself. It does so only for a playing state, so report BUFFERING with
  `playWhenReady` from the moment Play is pressed, engine load included; otherwise the cached-app freezer stalls
  synthesis (`docs/PLAN.md`, Doze and screen off). Permission set: android-release-validation §2.
- **Android 15+ (targetSdk ≥ 35):** edge-to-edge is enforced. `MainActivity` calls `enableEdgeToEdge()`, and
  `SystemBarsAppearance` sets bar icons from the resolved theme. Every bottom bar or sheet pads
  `WindowInsets.navigationBars` (`ListenBar`, `ReaderModeBar`, `DinleSheet`, `SettingsScreen`); `MainShell` sets
  `contentWindowInsets = WindowInsets(0)` and consumes the padding itself. A new bottom surface needs the same.
- **16 KB pages:** native libraries must have every LOAD segment aligned to `0x4000`. Checked by
  `scripts/fdroid-build-libs.sh` and `fdroid-source-build.yml` (`llvm-readelf`); details in
  android-release-validation §3.
- **No `file://` URIs across processes:** SystemUI cannot read app files. Media artwork goes as bytes via
  `setArtworkData` from `CoverArtwork` (`MAX_EDGE_PX = 512`); see android-audio-engineering §4.

## 2. Memory and native heap

- The sherpa-onnx model (plus piper-phonemize for ECO) is the dominant native allocation. One engine is resident at
  a time; `EngineManager.release()` runs on `tts-synth` under its mutex, so a close never overlaps a generate.
- Legitimate releases: idle after `PlaybackEngine.IDLE_RELEASE_MS` (5 min paused), engine switch, Auto-Eco,
  `PlaybackService.onDestroy` (stop, flush position, then release), and memory trim. Everything else must keep the
  model loaded: the zero-reload rule is android-audio-engineering §2.
- `DinleApp.onTrimMemory` releases only at `TRIM_MEMORY_RUNNING_CRITICAL` or higher and **never while speaking**
  (`status in PlaybackEngine.ACTIVE`). Do not lower the threshold or drop the speaking check: a reload mid-chapter
  is an audible gap and a heat spike. Keep the work off the main thread (`appScope.launch`).
- Bitmaps are bounded at decode: `CoverArtwork` 512 px, `CoverDecoder.MAX_EDGE_PX = 1600` for the cover page.
- Target: native heap returns near its pre-load level after a release (debug Voice test shows
  `Debug.getNativeHeapAllocatedSize()`).

## 3. Performance, thermal and power

- QUALITY loads with `numThreads = 2`, ECO with `1` (`ProfileResolver`); no governor decision changes
  `EngineProfile`. Heat, not speed, is the limit on low-end CPUs.
- `ResourceGovernor` (always on): SEVERE held `THERMAL_DWELL_MS` (30 s) or CRITICAL at once → Auto-Eco, the lighter
  Piper voice, at the next sentence; recovery after `RECOVERY_MS` at `RECOVERY_THERMAL` (LIGHT) or cooler. Devices
  that never report a status are raised to SEVERE by the headroom forecast. Details: android-audio-engineering §6.
- RTF budget (`docs/PLAN.md`): QUALITY target ≤ 0.5 (measured 0.37–0.49). `RunwayMonitor` degrades only when the
  effective RTF leaves the buffer at risk, so a slow phone gets fewer steps or ECO, never an underrun.
- Wake lock: one PARTIAL lock, tag `dinle:tts`, non-reference-counted, 15 min timeout re-taken per segment, held only
  in PREPARING / PLAYING / BUFFERING (`WakeLockHolder`). Released on every other state and in `onDestroy`.
- `DeviceSignals` registers its receiver and thermal listener only for the service's lifetime; pair every
  `start()` with `stop()`.

## 4. Display, layout and ABI

- Compact and landscape: size decisions come from `BoxWithConstraints` (`ReaderScreen`, `ReaderPager`,
  `ReaderListenStage`). The Listen stage goes side by side in landscape or below 560 dp height
  (`listenStageSideBySide`, test `ReaderModeLayoutTest`). Split screen counts as a short window.
- 200% font scale, EN and TR: rules and checklist live in prosona-compose-ui-l10n (Rule 3, `LARGE_FONT_SCALE`).
- AMOLED (Black) palette: `surface` is pure `#000000` (`BlackRoles` in `ui/theme/Color.kt`); new opaque bars use
  `surface`, not a tinted container, so the panel stays off behind them.
- PDF goes through pure-Java PdfBox-Android (`PdfBoxDocumentReader`), so it adds no `.so`. Release ships
  `arm64-v8a` only; debug adds `x86_64` for the emulator. A dependency that brings native code needs a PLAN
  reference and the ABI/alignment checks in android-release-validation §3.

## Verification

- `./scripts/qa-gate.sh --base origin/main`; `./gradlew :app:lintDebug` for any API guard.
- Instrumented: `./gradlew :app:connectedDebugAndroidTest` on an API 26 and an API 36 emulator, or dispatch
  `android-integration.yml` with `api_level: matrix` (NEEDS-CI).
- NEEDS-DEVICE:
  - Memory: `adb shell dumpsys meminfo app.prosona` before play, after 10 min, after an engine switch, after the
    5 min idle release; native heap must drop after release.
  - Doze: play, then `adb shell dumpsys deviceidle force-idle`; playback continues (PLAN Phase 4). Pause, then
    `adb shell dumpsys power | grep -i dinle` shows no `dinle:tts` lock.
  - Thermal: `adb shell cmd thermalservice override-status 3`, then `reset`; expect Auto-Eco, then recovery.
  - Android 13+: deny notifications at first play; playback still works. Switch app language in system settings.
  - Display: rotate the reader in Listen mode, use split screen, and set font scale 2.0
    (`adb shell settings put system font_scale 2.0`); nothing clips or sits under the navigation bar.
