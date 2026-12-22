---
name: prosona-compose-ui-l10n
description: >-
  Playbook for Prosona's Jetpack Compose screens and EN/TR copy. Trigger on: editing or designing ListenBar,
  ListeningSheet, RhythmSegments, VoiceModeSegments, EngineStatus (RuntimeNotice, EnginePill), ReaderScreen,
  ReaderPager, VoiceCastScreen, SettingsScreen (its four groups, PauseScaleRow, SpeedRow), VoicePackNames,
  ThemeSwatches, Material 3 components or palettes, TalkBack semantics, 200% font-scale layout, SettingsRepository
  preferences the UI reads or writes, SonaDefaultMigration, or app/src/main/res/values and values-tr strings.xml;
  symptoms such as clipped or wrapped labels at large font scale, the listen bar changing height, a slider that
  restarts playback while dragging, TalkBack reading a percentage, a StringResourcesTest failure, a raw model id
  outside Manage voice packs, or old Quality/Eco or Standard/Power Saver wording. Do NOT trigger on: audio, JNI, tempo or actor logic inside PlaybackEngine, AudioTrackSink or ResourceGovernor (use prosona-tts-playback);
  EPUB/PDF parsing or BookCastAnalyzer heuristics (use prosona-epub-pdf-pipeline); release or CI (CLAUDE.md and
  scripts/qa-gate.sh).
---

# Prosona Compose UI & L10n

The UI reads two kinds of truth and must never blur them. The **preference** is what the user chose, held in
`SettingsRepository` and Room. The **runtime** is what really plays now: `PlaybackEngine.runtimeState`. Controls show
the preference. Runtime differences appear as a calm note beside the control and are never written back. Every
screen must also hold its shape at **200% font scale** in both English and Turkish. `CLAUDE.md` covers ViewModel,
StateFlow, Turkish-I and `Locale.ROOT` rules; this skill covers the screen-level contracts.

## Workflow

1. **Find the shared component.** Segmented rows (`VoiceModeSegments`, `RhythmSegments`), `ThemeSwatches` and the
   speed slider constants (`SPEED_RANGE`, `SPEED_INNER_STEPS`, `speedLabel`) are each used in both the Listening
   sheet and Settings, and Voice cast reuses `VoiceModeSegments`. Done when you have listed every call site of the component you change.
2. **Check the API.** Before using a Material 3 or Compose API new to this codebase, query Context7 or inspect the
   resolved Material 3 artifact (`material3` 1.5.0, `composeBom` 2026.12.00 in `gradle/libs.versions.toml`). An
   example is the `SegmentedButton` `contentPadding` parameter the segmented rows rely on. Done when the exact
   signature you call is confirmed.
3. **Design for both axes.** Check the change against the layout rules and the
   `references/accessibility-and-l10n.md` checklist: font scale 1.0 and 2.0, EN and TR, light and dark palette,
   TalkBack. Done when each checklist row is satisfied or explicitly marked NEEDS-DEVICE.
4. **Edit strings in both files at once.** Change `app/src/main/res/values/strings.xml` and
   `app/src/main/res/values-tr/strings.xml` in the same change. Done when `StringResourcesTest` passes.
5. **Run the gate:** `./gradlew :app:testDebugUnitTest :app:lintDebug`, plus `:app:assembleDebug` for resource
   changes. Done when there are no new lint errors.
6. **Report** visual and TalkBack checks as NEEDS-DEVICE, using the adb recipes in the reference file.

## Rule 1: preference vs runtime

- Controls bind to the preference: Narration to the book's `VoiceCastMode`, Rhythm to `Settings.prosodyPreset`,
  Speed to `Settings.speed`.
- **There is no engine control (v1.7.1).** The main voice (Supertonic) is always preferred; the lighter voice (Piper)
  is an automatic safety net (see prosona-tts-playback). Add no engine, Auto-Eco, Save-battery or thermal toggle, and
  no "use the main voice" override on any notice.
- What plays comes from `PlaybackEngine.runtimeState` (`EffectivePlaybackState`). `runtimeNotice(runtime)` turns it
  into a `RuntimeNotice` (`AUTO_HOT`, `AUTO_RUNWAY`, `LOWERED`, `LOWERED_HOT`, `OTHER_ENGINE`), shown as a plain card
  at the top of the Listening sheet. `enginePill(...)` gives the dock its `EnginePill` (`MAIN`, `MAIN_LOWERED`,
  `LIGHTER`, `LIGHTER_AUTO` = "Lighter voice · auto"). The Auto-Eco snackbar has no action.
- A runtime value is never saved, and the UI has no path back to `switchEngine`.
- The Persona fallback note is the shared `PersonaFallback.noteRes()`. The Listening sheet and Voice cast must
  always say the same thing.

## Rule 2: ListeningSheet and Settings hierarchy

- **Listening sheet** (fixed order): runtime notice (if any) → **Narration** (`Sona` | `Persona`, three availability
  states) → **Rhythm** (`Calm` · `Natural` · `Brisk`) → **Speed** → Voice → Sleep → Pronunciation. Persona
  availability comes only from `personaAvailability(...)`: Persona is disabled with `narration_no_cast` in
  `NO_DISTINCT_CAST`, never because of a character count.
- **Settings** is exactly four groups: **Appearance & Reading** (app theme, reader theme, text, follow voice) ·
  **Listening & Voices** (default narration, skip cues, Rhythm, Default speed, pause scale, background playback help;
  then the voices card: the safety-net note, one row per engine × language that has a book or its
  own voice pack (`voiceLanguages`), Manage voice packs, Pronunciation) ·
  **Data & Language** (app language, backup) · **About** (licences, version, offline note).
- **Raw model ids** (`sherpa-onnx-supertonic-…`, `vits-piper-…`) appear only in Manage voice packs
  (`ui/models/ModelsScreen.kt`). Elsewhere a pack is named by `VoicePackNames.labels(...)`: the Piper speaker
  ("Lessac") or `voice_pack_default`, numbered when repeated.

## Rule 3: layout stability at 200%

- **`ListenBar` never changes height with playback, sleep or error state.** Its status area uses one or two rows,
  chosen from `LocalDensity.current.fontScale >= LARGE_FONT_SCALE` (1.3f) alone. It is never content-driven (no
  `FlowRow` wrapping keyed on text).
- **Never clamp label columns to a rigid width.** `ThemeSwatches` scrolls horizontally (`horizontalScroll`). Each
  swatch is `widthIn(min = 64.dp)` and widens to a one-line label (`maxLines = 1`, `softWrap = false`), so
  "Otomatik" and "Siyah" never clip.
- **A segmented choice is an `AdaptiveSegments`** (`ui/common`), never a bare `SingleChoiceSegmentedButtonRow`. It
  measures the longest word of every option and stacks full-width rows when one would not fit, so no word breaks. It
  also holds the equal-height row and Material 3 1.5.0's label fix (the label is measured at the full width but
  drawn after the check-mark slot). `ReaderModeBar` is the one exception: it shrinks its labels instead.
- **The dock's voice pill takes the remainder** (`weight(1f)`); speed and sleep keep their natural width, and sleep is
  the moon alone while it is off, with its full `contentDescription`.

## Rule 4: sliders and TalkBack

- A slider that affects synthesis holds a **local draft** and **commits once**:
  - `var draft by remember(saved) { mutableFloatStateOf(saved) }`;
  - `onValueChange` updates only the draft;
  - `onValueChangeFinished` commits if it changed.
  Committing per drag step rewrites DataStore and restarts the sentence via `restartAt`. `PauseScaleRow`
  and `SpeedRow` (Settings) and `SpeedSection` (Listening sheet) all follow this.
- Give it `Modifier.semantics { stateDescription = label }`, with the label formatted using `Locale.ROOT` (`"%.2f×"`
  for pause, `"%.1f×"` for speed). TalkBack then says "1.25×", not a raw percentage.
- Decorative icons get `contentDescription = null` when the label already names the action.

## Rule 5: ReaderPager split turns

Both split-turn `LaunchedEffect`s in `ReaderPager` include `prosodyPreset` in their keys, next to `speed` and
`listen.status`. A Rhythm change restarts the sentence at a new tempo, so the pending turn must be re-planned. Any
new input to the turn estimate becomes a key too.

## Rule 6: EN / TR terminology

- The user-facing terms are: `Sona` / `Persona` (both languages); `Calm` / `Natural` / `Brisk` = `Sakin` / `Doğal` /
  `Akıcı`; `Main voice` / `Lighter voice` = `Ana ses` / `Hafif ses` (v1.7.1); `Manage voice packs` = `Ses
  paketlerini yönet`. Safety-net copy says the device is warm or playback is kept smooth, never "Piper",
  "Supertonic", "Eco" or "Power Saver".
- The resource **keys** keep legacy names (`engine_quality`, `engine_eco`, `cast_mode_single`, `cast_mode_multi`,
  `narration_fallback_power_saver`). Change values, never keys. `StringResourcesTest` rejects `Quality` / `Eco` /
  `Standard` / `Power Saver` (and the Turkish words) in any value, and engine or model names outside `voices_*` /
  `reject_*`.
- There are 22 book languages: never list them inline, open the shared `LanguageSheet` (`bookLanguageOptions`).
- Never add a string per book language: pass `LanguageProfile.endonym` to a template (`pron_scope_global`). Book languages
  (`BookLanguage`, rows in `core/.../language/LanguageProfiles.kt`) and UI languages (`AppLanguage`, `values-*`,
  `locales_config`) are separate lists. `StringResourcesTest` finds translations by folder.
- Write calm, inclusive copy: say what happens and that the user's choice stands. Avoid alarm and blame.
- `StringResourcesTest` rules are summarised with their exact keys in `references/accessibility-and-l10n.md`.

## Rule 7: preferences the UI writes

- Add a preference to `Settings`, `Keys`, `toSettings()` and `write(...)` in
  `app/src/main/java/app/dinle/data/SettingsRepository.kt`. Unknown or missing values read the default (enum by name
  with a fallback).
- `SonaDefaultMigration` (`FLAG_KEY = "sona_default_migrated_v1"`) runs once and sets the global
  `defaultVoiceCastMode` to `SINGLE_VOICE`. `write(...)` always re-stamps the flag, so a Persona chosen or restored
  later survives. Keep the flag written on every path, backup restore included. Never re-run the migration, and
  never touch Room per-book modes from it.
- A preference exported to backups is a nullable additive field on `BackupPreferences`. Older payloads keep their
  bytes and hash.

## Rule 8: three directions

`ui/common/LayoutDirections.kt` is the only place that sets a layout direction. Say which one a new element belongs to:

- **The UI's** (Android, from the app language): every screen, sheet, dialog and status pill. Inside the reader canvas,
  `UiDirection` returns to it (go-to-page dialog, return chip, the `9 / 40` counter).
- **The book's** (`LanguageProfile.isRtl`, via `BookDirection`): pages, swipe, `tapZone`, `ReaderBlock` bars, the page
  scrubber, the Read-mode progress bar and the generated cover. Never derive it from the UI.
- **Time's** (`MediaDirection`, always left to right, Material's rule for media): the transport and the audio progress
  in `ListenBar` and the Listen stage. Their icons are never `autoMirrored`.

TalkBack reads a window left to right unless a traversal group says otherwise (Material's `Surface` is not one):
`DinleTheme` sets it for the app; every `AlertDialog` / `Dialog` needs `Modifier.readInLayoutDirection()`.

A book's title in the chrome takes `forBookText()`, a figure such as `1.2×` takes `forFigures()`, a hand-drawn progress
bar goes through `progressSpan`. Tests: `LayoutDirectionsTest`, `RtlAuditTest`, `HighlightGeometryTest`.

## Key file map

| Concern | File |
|---|---|
| Dock: status pills, transport, `LARGE_FONT_SCALE` | `app/src/main/java/app/dinle/ui/reader/ListenBar.kt` |
| Listening sheet, `RuntimeNoticeCard`, `SpeedSection`, speed constants | `app/src/main/java/app/dinle/ui/reader/ListeningSheet.kt` |
| `RuntimeNotice`, `EnginePill` | `app/src/main/java/app/dinle/ui/reader/EngineStatus.kt` |
| Rhythm row and help strings | `app/src/main/java/app/dinle/ui/reader/RhythmSegments.kt` |
| Segmented choices that stack instead of breaking a word | `app/src/main/java/app/dinle/ui/common/AdaptiveSegments.kt` |
| Language picker (app and book language): list, pinning and search | `app/src/main/java/app/dinle/ui/settings/LanguageSheet.kt`, `app/src/main/java/app/dinle/ui/settings/LanguageChoices.kt` |
| Narration row, fallback notes | `app/src/main/java/app/dinle/ui/cast/VoiceModeSegments.kt` |
| Voice cast screen | `app/src/main/java/app/dinle/ui/cast/VoiceCastScreen.kt` |
| Persona availability and fallback | `app/src/main/java/app/dinle/ui/cast/VoiceCastViewModel.kt` |
| Reader host and pager | `app/src/main/java/app/dinle/ui/reader/ReaderScreen.kt`, `app/src/main/java/app/dinle/ui/reader/ReaderPager.kt` |
| Reader state | `app/src/main/java/app/dinle/ui/reader/ReaderViewModel.kt` |
| Settings (four groups), `SpeedRow`, `PauseScaleRow` | `app/src/main/java/app/dinle/ui/settings/SettingsScreen.kt` |
| Settings state, `setSpeed` | `app/src/main/java/app/dinle/ui/settings/SettingsViewModel.kt` |
| Friendly voice-pack labels | `app/src/main/java/app/dinle/ui/common/VoicePackNames.kt` |
| Manage voice packs (the only raw ids) | `app/src/main/java/app/dinle/ui/models/ModelsScreen.kt` |
| Theme swatches | `app/src/main/java/app/dinle/ui/common/ThemeSwatches.kt` |
| Palettes and accents | `app/src/main/java/app/dinle/ui/theme/Theme.kt`, `app/src/main/java/app/dinle/ui/theme/Accent.kt` |
| Preferences, `SonaDefaultMigration`, `withAutomaticSafetyNet` | `app/src/main/java/app/dinle/data/SettingsRepository.kt` |
| String gate | `app/src/test/java/app/dinle/StringResourcesTest.kt` |

## References

- `references/accessibility-and-l10n.md`: the palette and contrast map, the StringResourcesTest rule table, the
  protected Turkish keys, the 200% / TalkBack device checklist and the UI tests to run.
