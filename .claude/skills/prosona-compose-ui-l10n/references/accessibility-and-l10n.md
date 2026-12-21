# Accessibility, layout and localization reference

## 1. Palettes and contrast

- Surface palettes: `Palette` = `PAPER`, `SEPIA`, `NIGHT`, `BLACK` (`app/src/main/java/app/dinle/ui/theme/Theme.kt`).
  - The reader picks via `ReaderTheme` (`AUTO`, `PAPER`, `SEPIA`, `NIGHT`, `BLACK`).
  - The app chrome picks via `AppTheme` (`SYSTEM`, `PAPER`, `NIGHT`, `AMOLED` → `BLACK`).
- The interactive accent ("ember" in tests and comments) is `colorScheme.primary`. It comes from `AccentPalette`,
  default `TERRACOTTA` (`app/src/main/java/app/dinle/ui/theme/Accent.kt`), and is applied by
  `ColorScheme.withAccent`. Reading surfaces never change with the accent.
- Contrast is test-enforced. Run `PaletteContrastTest`, `AccentPaletteSchemeTest`, `AppThemeResolutionTest`
  (AMOLED AA 4.5:1, body text 7:1) and `BrightnessStripContrastTest` after any colour change. Use `MaterialTheme`
  roles or `LocalPalette`, never hard-coded colours.

## 2. StringResourcesTest rules

| Test | Rule |
|---|---|
| `translatableKeysMatch` | Every translatable EN key exists in TR, and TR has no extras |
| `placeholdersMatch` | Same `%1$s`-style placeholders per key |
| `noThreeDotEllipsis` | Write `…` (U+2026), never `...`, in both files |
| `untranslatableKeysStayInEnglishOnly` | `translatable="false"` keys never appear in TR |
| `percentSignSidesFollowTheLanguage` | EN `37%` (`%1$d%%`), TR `%37` (`%%%1$d`) |
| `theBookDefaultNarrationKeepsItsTurkishWords` | TR `cast_mode_default` = `Varsayılan` |
| `segmentWordsFitTheirWidthBudgetInEveryLanguage` | Every word of a segmented label, by real glyph widths, fits a stacked option at 200% on 360 dp |
| `a4NarrationAndRhythmLabelsAreTheSpecsWords` | `Sona` / `Persona` in both languages; `Calm` / `Natural` / `Brisk` and `Sakin` / `Doğal` / `Akıcı` |
| `v171EnginesAreTheMainAndTheLighterVoice` | `engine_quality` = Main voice / Ana ses; `engine_eco` = Lighter voice / Hafif ses (TR ≤ 10); no `Quality`, `Eco`, `Standard`, `Power Saver`, `Kalite`, `Eko`, `Standart`, `Güç Tasarrufu` as words anywhere |
| `v171ModelNamesAppearOnlyInManageVoicePacks` | `Supertonic`, `Piper`, `onnx`, `sherpa`, `vits` only in `voices_*` and `reject_*` keys |
| `v171SafetyNetNoticesNameNoEngineAndOfferNoOverride` | `autoeco_hot` / `autoeco_runway` word for word; `autoeco_*`, `listening_notice_*`, `listening_lowered_help`, `narration_fallback_*`, `cd_engine*`, `settings_voices_help` name no engine, mode or "thermal" |
| `v171RetiredEngineControlsHaveNoStrings` | No `autoeco_use_quality`, `listening_engine`, `settings_default_engine`, `settings_auto_eco`, `settings_save_battery` (and their help keys) |
| `v171SettingsGroupsAreNamed` | The four group titles and `settings_manage_voices`, in both languages |
| `a4NarrationNotesAreTheSpecsWords` | `narration_no_cast` (spec words) and the v1.7.1 `narration_fallback_power_saver`, word for word |
| `a4TurkishPolicyKeysAreKept` | `app_name` = Prosona; TR `pron_preview_listen` = `Dinle`, `sentence_listen_from_here` = `Buradan dinle`; `backup_restore_body` keeps `.dinle.json, .dinle.zip`; `backup_error_not_backup` keeps `Dinle` |

Protected on purpose: the Turkish verb **"Dinle"** ("listen") and the legacy `.dinle.*` backup names. The app's old
name lives on in them; restores of old backups depend on that copy. Do not "rebrand" them to Prosona.

Long descriptive text goes in subtitle or help strings (`cast_mode_single_sub`, `cast_mode_multi_sub`,
`prosody_calm_help`, `prosody_natural_help`, `prosody_brisk_help`), never in the segment label.

## 3. 200% font-scale and TalkBack checklist

| Check | Pass condition |
|---|---|
| `ListenBar` height | Identical while playing, paused, buffering, with the sleep timer on, and in error; two status rows from font scale 1.3 |
| `ListenBar` voice pill at 2.0 | Full "Lighter voice · auto" / "Hafif ses · oto" label on its own row, never truncated |
| `ThemeSwatches` at 2.0, TR | "Otomatik" and "Siyah" on one line each; the row scrolls instead of clipping |
| Settings at 2.0, TR | Four groups; voice rows read "Ana ses · Türkçe" with a friendly pack name, never a raw model id; Default speed and pause sliders keep their labels on one line |
| `AdaptiveSegments` at 2.0 (Voice cast, three segments) | Stacked full-width rows; no word breaks; TalkBack still reads radio button and selected |
| Sona / Persona with subtitles at 2.0, TR | "Persona / Karakter sesleri" wraps inside its border, checked or not, in Settings and the Listening sheet |
| `RhythmSegments` at 2.0 | Three labels fit; help line below, not inside |
| Pause and speed sliders, TalkBack | Announce "1.25×" / "1.0×" while adjusting; the sentence restarts once, on release |
| Persona in State 3 | Disabled segment announced as disabled; `narration_no_cast` note read after it |
| Runtime notice | A plain-text card at the top of the Listening sheet, no button; the snackbar has no action |

Device recipes (NEEDS-DEVICE):

```bash
adb shell settings put system font_scale 2.0
```

```bash
adb shell settings put system font_scale 1.0
```

To switch the app to Turkish, use the in-app language setting (`AppLanguage`), or set the system locale and
force-stop: `adb shell am force-stop app.prosona`. Enable TalkBack from Accessibility settings and check each row in
the table, at both font scales.

## 4. UI tests to run

```bash
./gradlew :app:testDebugUnitTest --tests 'app.dinle.StringResourcesTest' --tests 'app.dinle.ui.reader.*' --tests 'app.dinle.ui.cast.*' --tests 'app.dinle.ui.theme.*' --tests 'app.dinle.ui.common.*' --tests 'app.dinle.ui.settings.*' --tests 'app.dinle.data.SettingsRepositoryTest'
```

Then `./gradlew :app:lintDebug :app:assembleDebug`. Relevant classes:

- `EngineStatusTest`: notices and pills.
- `VoicePackNamesTest`: friendly pack labels, never raw ids.
- `SettingsViewModelTest`: retired engine setters, default speed commit, legacy Power Saver store.
- `VoiceCastViewModelTest`: Persona states and fallback.
- `SegmentLabelFitTest`: a wrapped segment label stays inside its border beside the check mark.
- `SettingsRepositoryTest`: `SonaDefaultMigration` idempotency, prosody preset fallback, safety-net normalization.
- `PreferencesBackupProsodyTest`: additive backup fields.
- `AdaptiveSegmentsFitTest`, `ListenBarFitTest`, `PagerOverlayLayoutTest`: layout fit.
- `LanguageChoicesTest`: the language picker's pinning, order and search.

## 5. Lessons from v1.7.0 (Polish Package 1, `fc45566`)

- The dock collapsed the engine label to "+ St…" at 200%. The fix is a second status row decided by font scale
  only, so the bar's height never depends on state (I2).
- The theme swatch row clipped "Siyah" and broke "Otomatik" at a fixed 64 dp. The fix is a scrolling row and
  intrinsic swatch width with one-line labels.
- "Güç Tasarrufu" crowded its icon in `EngineSegments`. v1.7.1 retired the row entirely.
- The pause slider read a bare percentage. The fix is `stateDescription`, matching the speed slider.
- Split-page turns ignored the Rhythm preset. The fix is `prosodyPreset` in both `ReaderPager` effect keys.
- v1.7.1 (PR #35 device check): "Persona / Karakter sesleri" spilled past its segment at 200% TR. Material 3
  1.5.0 measures a segment label at the full width but draws it after the 26 dp check-mark slot. The fix is
  `fitBesideSegmentIcon()`, now inside `AdaptiveSegments`.
