---
name: prosona-compose-ui-l10n
description: >-
  Playbook for Prosona's Jetpack Compose screens and EN/TR copy. Trigger on: editing or designing ListenBar,
  ListeningSheet, EngineSegments, RhythmSegments, VoiceModeSegments, EngineStatus (RuntimeNotice, EnginePill),
  ReaderScreen, ReaderPager, VoiceCastScreen, SettingsScreen (PauseScaleRow), ThemeSwatches, Material 3 components or
  palettes, TalkBack semantics, 200% font-scale layout, SettingsRepository preferences the UI reads or writes,
  SonaDefaultMigration, or app/src/main/res/values and values-tr strings.xml; symptoms such as clipped or wrapped
  labels at large font scale, the listen bar changing height, a slider that restarts playback while dragging,
  TalkBack reading a percentage, a StringResourcesTest failure, or old Quality/Eco wording. Do NOT trigger on: audio,
  JNI, tempo or actor logic inside PlaybackEngine, AudioTrackSink or ResourceGovernor (use prosona-tts-playback);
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

1. **Find the shared component.** Segmented rows (`VoiceModeSegments`, `RhythmSegments`, `EngineSegments`) and
   `ThemeSwatches` are each used in both the Listening sheet and Settings, and Voice cast reuses
   `VoiceModeSegments`. Done when you have listed every call site of the component you change.
2. **Check the API.** Before using a Material 3 or Compose API new to this codebase, query Context7 or inspect the
   resolved Material 3 artifact (`material3` 1.5.0, `composeBom` 2026.12.00 in `gradle/libs.versions.toml`). An
   example is the `SegmentedButton` `contentPadding` parameter that `EngineSegments` uses. Done when the exact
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

- Controls bind to the preference. In `ListeningSheet` and Settings, `EngineSegments(selected = preferred engine)`
  binds to `Settings.engine`, Narration to the book's `VoiceCastMode`, and Rhythm to `Settings.prosodyPreset`.
- What plays comes from `PlaybackEngine.runtimeState` (`EffectivePlaybackState`). `runtimeNotice(preferred,
  runtime)` turns it into a `RuntimeNotice` (`AUTO_HOT`, `AUTO_RUNWAY`, `LOWERED`, `LOWERED_HOT`,
  `LOWERED_BATTERY`, `OTHER_ENGINE`), shown as a note under the row. `enginePill(...)` gives the dock its
  `EnginePill`, where `POWER_SAVER_AUTO` reads "Power Saver · auto".
- A runtime value is never saved. The only UI path back to the engine is a user pick through
  `ReaderViewModel.useEngine`, which consults `forwardsEngineChoice` (see prosona-tts-playback).
- The Persona fallback note is the shared `PersonaFallback.noteRes()`. The Listening sheet and Voice cast must
  always say the same thing.

## Rule 2: ListeningSheet hierarchy

The order is fixed (A4): **Narration** (`Sona` | `Persona`, three availability states) → **Rhythm** (`Calm` ·
`Natural` · `Brisk`) → **Speed** → **Engine** (`Standard` | `Power Saver`) → Voice → Sleep → Pronunciation. Settings
mirrors the same order and labels. Persona availability comes only from `personaAvailability(...)`: Persona is
disabled with `narration_no_cast` in `NO_DISTINCT_CAST`, never because of a character count.

## Rule 3: layout stability at 200%

- **`ListenBar` never changes height with playback, sleep or error state.** Its status area uses one or two rows,
  chosen from `LocalDensity.current.fontScale >= LARGE_FONT_SCALE` (1.5f) alone. It is never content-driven (no
  `FlowRow` wrapping keyed on text).
- **Never clamp label columns to a rigid width.** `ThemeSwatches` scrolls horizontally (`horizontalScroll`). Each
  swatch is `widthIn(min = 64.dp)` and widens to a one-line label (`maxLines = 1`, `softWrap = false`), so
  "Otomatik" and "Siyah" never clip.
- **Segmented rows use `Modifier.equalHeight()`** (from `VoiceModeSegments.kt`), and each `SegmentedButton` uses
  `Modifier.fillMaxHeight()`, so a wrapped label never steps the top border. `EngineSegments` sets
  `contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)` and labels with `maxLines = 2`,
  `TextAlign.Center`, so "Güç Tasarrufu" wraps to two centred lines.

## Rule 4: sliders and TalkBack

- A slider that affects synthesis holds a **local draft** and **commits once**:
  - `var draft by remember(saved) { mutableFloatStateOf(saved) }`;
  - `onValueChange` updates only the draft;
  - `onValueChangeFinished` commits if it changed.
  Committing per drag step rewrites DataStore and restarts the sentence via `restartAt`. `PauseScaleRow`
  (Settings) and `SpeedSection` (Listening sheet) both follow this.
- Give it `Modifier.semantics { stateDescription = label }`, with the label formatted using `Locale.ROOT` (`"%.2f×"`
  for pause, `"%.1f×"` for speed). TalkBack then says "1.25×", not a raw percentage.
- Decorative icons get `contentDescription = null` when the label already names the action.

## Rule 5: ReaderPager split turns

Both split-turn `LaunchedEffect`s in `ReaderPager` include `prosodyPreset` in their keys, next to `speed` and
`listen.status`. A Rhythm change restarts the sentence at a new tempo, so the pending turn must be re-planned. Any
new input to the turn estimate becomes a key too.

## Rule 6: EN / TR terminology

- The user-facing terms are: `Sona` / `Persona` (both languages); `Calm` / `Natural` / `Brisk` = `Sakin` / `Doğal` /
  `Akıcı`; `Standard` / `Power Saver` = `Standart` / `Güç Tasarrufu`.
- The resource **keys** keep legacy names (`engine_quality`, `engine_eco`, `cast_mode_single`, `cast_mode_multi`).
  Change values, never keys. `StringResourcesTest.a4EnginesAreStandardAndPowerSaver` rejects `Quality` / `Eco` /
  `Kalite` / `Eko` as words in any value.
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

## Key file map

| Concern | File |
|---|---|
| Dock: status pills, transport, `LARGE_FONT_SCALE` | `app/src/main/java/app/dinle/ui/reader/ListenBar.kt` |
| Listening sheet, `EngineSegments`, `SpeedSection` | `app/src/main/java/app/dinle/ui/reader/ListeningSheet.kt` |
| `RuntimeNotice`, `EnginePill` | `app/src/main/java/app/dinle/ui/reader/EngineStatus.kt` |
| Rhythm row and help strings | `app/src/main/java/app/dinle/ui/reader/RhythmSegments.kt` |
| Narration row, `equalHeight`, fallback notes | `app/src/main/java/app/dinle/ui/cast/VoiceModeSegments.kt` |
| Voice cast screen | `app/src/main/java/app/dinle/ui/cast/VoiceCastScreen.kt` |
| Persona availability and fallback | `app/src/main/java/app/dinle/ui/cast/VoiceCastViewModel.kt` |
| Reader host and pager | `app/src/main/java/app/dinle/ui/reader/ReaderScreen.kt`, `app/src/main/java/app/dinle/ui/reader/ReaderPager.kt` |
| Reader state, `useEngine`, `forwardsEngineChoice` | `app/src/main/java/app/dinle/ui/reader/ReaderViewModel.kt` |
| Settings, `PauseScaleRow` | `app/src/main/java/app/dinle/ui/settings/SettingsScreen.kt` |
| Theme swatches | `app/src/main/java/app/dinle/ui/common/ThemeSwatches.kt` |
| Palettes and accents | `app/src/main/java/app/dinle/ui/theme/Theme.kt`, `app/src/main/java/app/dinle/ui/theme/Accent.kt` |
| Preferences, `SonaDefaultMigration` | `app/src/main/java/app/dinle/data/SettingsRepository.kt` |
| String gate | `app/src/test/java/app/dinle/StringResourcesTest.kt` |

## References

- `references/accessibility-and-l10n.md`: the palette and contrast map, the StringResourcesTest rule table, the
  protected Turkish keys, the 200% / TalkBack device checklist and the UI tests to run.
