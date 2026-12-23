# UI polish v1: paper, ink, ember

Status: **LOCKED** on 2026-12-08. The owner approved the direction, the icon, the Turkish UI and the four default decisions. Change this file only with the owner's OK.

Already in the repository with this spec (do not regenerate them):

- `app/src/main/res/font/literata_regular.ttf`, `literata_italic.ttf`, `literata_semibold.ttf`, `literata_semibold_italic.ttf`: Literata 3.103, subset (Appendix B).
- `app/src/main/assets/licenses.md`, section `# Fonts`: the Literata copyright line, what was modified, and the full SIL OFL 1.1 text.

Everything else in this spec is for the implementer to build. No network access is needed: font files are in the repo, and every path, colour and string is in this file.

## 0. How to work

- Read this file by section (`grep -n '^#' docs/specs/ui-polish-v1.md`). The work order is in §15.
- CLAUDE.md applies in full. Before the first use of any library API named in §16, check it with Context7 and write the code from what it shows. If Context7 shows a different signature from the one written here, follow Context7 and mention it in the report.
- If something here conflicts with a locked contract (`Contracts.kt`, `TtsContracts.kt`), stop and report. Nothing in this pass needs a contract change.
- Finish with one commit: `ui-polish v1: paper/ink theme, Literata, icon, screens, Turkish UI`. Then print the report: each command in §14 with its result, the NEEDS-DEVICE list, and any deviation from this spec with its reason.

## 1. Decisions (locked)

| # | Decision |
|---|---|
| D1 | Launcher icon is Concept A, "Speaking Book": an open book with five voice bars rising from its spine. The exact geometry is in §7. *Superseded: the icon is now concept B of [`design/`](../../design/README.md).* |
| D2 | Every user-visible string moves to `res/values/strings.xml`, and full Turkish ships in `res/values-tr/strings.xml` in this pass (Appendix A). |
| D3 | Literata (OFL-1.1) is the serif for headings and for book text. Four static styles are bundled under `res/font`. The UI body text stays in the system sans. |
| D4 | App chrome follows the system light/dark setting: Paper when light, Night when dark. The reader adds its own theme choice: Auto (the default), Paper, Sepia, Night, Black. |
| D5 | The engine switch (Quality/Eco) moves out of the dock and into the Listening sheet. The dock's engine pill only shows the state and opens the sheet. |
| D6 | The Models screen is titled "Voices" ("Sesler"). The code name `Route.Models` and the `ModelsScreen`/`ModelsViewModel` files stay as they are. |
| D7 | Removing a book and removing a voice both ask for confirmation first. |
| D8 | The media notification's small icon is the app's own `ic_stat_dinle`, set through Media3's resource alias (§7.4). |
| D9 | Book text gets `localeList` from the book's language. Never turn ligatures off (`liga 0`): Literata's `locl` feature already stops the `fi` ligature in Turkish, and turning `liga` off would only lose `ff` and `fl` in English. |
| D10 | Literata has no ✓ (U+2713). No UI text uses the ✓ character; selection marks use the `ic_check` vector (§7.5). |
| D11 | Model-import rejections become typed (`Rejection` cases) so the UI can show them in Turkish. This is the only change in `importer/` (§12.2). |
| D12 | Legal texts stay in English: `licenses.md`, model cards and licence notices. The Licenses screen says so in the UI language. |
| D13 | The debug-only `VoiceTestPanel` keeps its English literals in code. It is never in a release build, and its English sample sentences are test data. |
| D14 | The reader's top bar is pinned. It does not hide on scroll, because the reader's viewport height must stay constant for FollowEffect, RestoreEffect and ViewportProbe. |
| D15 | There are no route transition animations. `NavHost` in `ui/nav/Navigator.kt` stays byte-for-byte as it is. |
| D16 | Android 13+ per-app language is enabled with `res/xml/locales_config.xml` (en, tr), so a user can run Dinle in Turkish on an English phone, or the other way round. |

## 2. Intent

Dinle is for long reading and long listening. Today the UI is a pure-black Material 3 default: purple accents, text buttons for every action, Unicode glyphs for media controls, and English only. The aim is a calm, tactile, literary feel ("paper, ink, ember"). A Turkish reader should get a natural Turkish UI, and nothing in this pass may cost the reader the precision of the playback highlight.

**Goals**

- Warm paper and ink palettes with one ember accent, all text pairs at WCAG AA or better (§4.5).
- Literata for book text and headings, so prose and titles read like a book.
- Clear playback state at a glance: which engine, whether it is lowered, the sleep timer, and errors with a way out.
- Turkish UI parity, with natural wording and no broken suffixes.
- Accessible: 48dp targets, TalkBack labels, readable at 200% font scale.

**Non-goals**

- No new reading or playback features beyond what this spec lists (the Continue card, confirmations, the reader theme, the Listening sheet).
- No dynamic colour (Material You). The palette is the identity.
- No icon library, no image loader, no downloadable fonts, no Compose Navigation, no DI framework.
- No tablet- or landscape-specific layouts beyond the max widths given here.

**Anti-goals** (the pass fails even if everything else works)

- Any change to when or how audio plays, skips, switches engines or restarts.
- Any drift of the highlight from the audible sentence, or a lost or shifted reading position.
- Any network permission, network call or new dependency.
- Purple, gradients, glass, heavy shadows or a dashboard look.

## 3. Invariants

I1. **Presentation layer only.** Do not change `PlaybackEngine`, `ResourceGovernor`, `SynthesisPipeline`, `AudioTrackSink`, `PcmFeeder`, `GapPolicy`, `EngineManager`, or any `:core` logic or contract. The complete list of changes allowed outside `ui/`, `res/` and `MainActivity` is in §12. Nothing else outside those may change.

I2. **Reader mechanics are frozen.**
- `FIRST_BLOCK_ITEM = 1`. List item 0 (key `"prev"`) stays the first item and is the only place the chapter header may go. No item may be inserted between item 0 and the first block.
- Block items keep the keys `"b$index"`. The trailing item keeps the key `"next"`, and `"empty"` stays as it is.
- Inside a block item, the block's `Text` starts at the item's top edge: no top padding, no spacer and no header above it. Spacing goes between items (`verticalArrangement`) or at the bottom of an item.
- Do not add vertical `contentPadding` to the reader `LazyColumn`. Horizontal padding may change.
- Keep `FollowEffect` (band 15–75%, target 30%), `RestoreEffect` (`RESTORE_TOP_GAP` 48dp), `ManualSaveEffect` (800ms idle), `ViewportProbe`, `readViewport`, `BlockMarks`, `segmentIndexAt`, and the tap-to-select path exactly as they behave today.
- The viewport height must not change while a chapter is shown. The top bar is pinned (D14), the dock is the same height in every state (§10.3), and the return pill and snackbars overlay the content without resizing it.

I3. **Existing playback paths only.** The UI calls `PlaybackController` methods and the existing `ReaderViewModel` methods. Engine changes go through `controller.switchEngine` (§12.3, `useEngine`). Speed is committed only when the slider is released. Skip, speed and engine switch keep going through the actor's `restartAt`; the UI never calls it directly.

I4. **The highlight follows audible time.** The playing range still comes from `listen.current` (audible) through `BlockMarks.playing`. Only how it is drawn changes (§10.2.4).

I5. **Offline.** No `INTERNET` permission, `ACCESS_NETWORK_STATE` stays `tools:node="remove"`, no network code, no analytics. "Open download page" stays the existing `ACTION_VIEW` intent to `MODELS_URL`, which hands off to the user's browser.

I6. **No new dependencies.** Nothing is added to `gradle/libs.versions.toml` or to any build file. Use only the Compose and AndroidX artifacts already declared. `material-icons-extended` is not added; icons are vector drawables (§7.5).

I7. **16 KB alignment.** `zipalign -c -P 16 -v 4` on the release APK still passes.

I8. **Tests.** Every existing unit test still passes. The new tests in §13 are added.

I9. **Accessibility.**
- Every touch target is at least 48×48dp.
- Every icon-only control has a `contentDescription` from strings.
- Toggles and choices use `toggleable`/`selectable` with a `Role`.
- Section titles have `semantics { heading() }`.
- No information is carried by colour alone (Eco has a leaf icon and a label).
- Layouts do not clip at 200% font scale. Text wraps; it is not truncated where it carries meaning.

I10. **Turkish-I and number safety.**
- Use only `lowercase()`/`uppercase()` (locale-invariant) or `lowercase(book.language.locale)`.
- Format machine numbers with `Locale.ROOT`: speed, line spacing, MB.
- Percent signs come from string resources, because their position differs (EN `42%`, TR `%42`).
- Lint `DefaultLocale` stays an error.

I11. **Architecture.** Keep the manual `AppContainer` and the hand-rolled `Navigator`, and one ViewModel per screen exposing `StateFlow`. Theme and colours live in `ui/theme/`, and shared composables in `ui/common/`.

I12. **NEEDS-DEVICE.** Anything that needs a phone goes into the report's NEEDS-DEVICE list, each with its exact steps (§14.2).

## 4. Colour

### 4.1 Palettes

Four palettes. **Paper** and **Sepia** are light; **Night** and **Black** are dark. The app chrome (Library, Settings, Voices, Licenses, dialogs) uses Paper or Night by the system setting. The reader screen, including its sheets and dock, uses the palette the reader theme resolves to (§4.6).

| Role | Paper | Night | Sepia | Black |
|---|---|---|---|---|
| background = surface | `#FAF6EF` | `#16130F` | `#F2E8D5` | `#000000` |
| onBackground = onSurface | `#231F1A` | `#ECE4D8` | `#3A2E22` | `#DCD4C8` |
| onSurfaceVariant | `#5C544A` | `#C2B7A7` | `#66573F` | `#A99F91` |
| outline | `#857C70` | `#8F8577` | `#8A7A62` | `#7D7468` |
| outlineVariant | `#DDD4C6` | `#3E372F` | `#D9CBB0` | `#2E2924` |
| surfaceContainerLowest | `#FFFDF9` | `#100E0B` | `#F7EFE0` | `#000000` |
| surfaceContainerLow | `#F5F0E7` | `#1C1814` | `#EDE2CC` | `#0F0D0B` |
| surfaceContainer | `#F0EADF` | `#221E19` | `#EADFC9` | `#141210` |
| surfaceContainerHigh | `#EAE3D7` | `#2C2721` | `#E3D7BF` | `#1A1714` |
| surfaceContainerHighest | `#E4DCCF` | `#37312A` | `#DCCFB5` | `#221E1A` |
| surfaceVariant | `#E9E1D4` | `#2C2721` | `#E3D7BF` | `#1A1714` |
| surfaceDim | `#E2DACD` | `#16130F` | `#DCCFB5` | `#000000` |
| surfaceBright | `#FAF6EF` | `#3B352E` | `#F7EFE0` | `#2A2520` |
| primary | `#9A3F24` | `#F0A889` | `#8E3B22` | `#E89E80` |
| onPrimary | `#FFFFFF` | `#4D1A09` | `#FFFFFF` | `#4D1A09` |
| primaryContainer | `#F6DACD` | `#6B2D18` | `#EBCDB9` | `#5A2514` |
| onPrimaryContainer | `#3B1306` | `#FFDBCC` | `#371105` | `#FFDBCC` |
| inversePrimary | `#F0A889` | `#9A3F24` | `#F0A889` | `#9A3F24` |
| surfaceTint | = primary | = primary | = primary | = primary |
| secondary | `#6B5B4B` | `#D8C3AE` | `#66573F` | `#D8C3AE` |
| onSecondary | `#FFFFFF` | `#3A2E22` | `#FFFFFF` | `#3A2E22` |
| secondaryContainer | `#EDE2D3` | `#3F362D` | `#E4D6BC` | `#2E2822` |
| onSecondaryContainer | `#2E251C` | `#EFE0CC` | `#2E251C` | `#EFE0CC` |
| tertiary (Eco) | `#4A6636` | `#B2CE98` | `#4A6636` | `#A8C48F` |
| onTertiary | `#FFFFFF` | `#1F3410` | `#FFFFFF` | `#1F3410` |
| tertiaryContainer | `#D5E6C3` | `#354C26` | `#D3DDB8` | `#2E4221` |
| onTertiaryContainer | `#14250A` | `#CFEAB4` | `#14250A` | `#CFEAB4` |
| error | `#B3261E` | `#F2B8B5` | `#B3261E` | `#F2B8B5` |
| onError | `#FFFFFF` | `#601410` | `#FFFFFF` | `#601410` |
| errorContainer | `#F9DEDC` | `#8C1D18` | `#F9DEDC` | `#8C1D18` |
| onErrorContainer | `#410E0B` | `#F9DEDC` | `#410E0B` | `#F9DEDC` |
| inverseSurface | `#383029` | `#ECE4D8` | `#3A2E22` | `#DCD4C8` |
| inverseOnSurface | `#F6EEE3` | `#2A251F` | `#F2E8D5` | `#1A1714` |
| scrim | `#000000` | `#000000` | `#000000` | `#000000` |

### 4.2 Building the ColorScheme

- Paper and Sepia use `lightColorScheme(...)`; Night and Black use `darkColorScheme(...)`. Pass **every** role in the table.
- If the material3 version in use has roles that are not in the table (for example the `*Fixed` roles), set each one from the table: `xFixed` = `xContainer`, `xFixedDim` = `xContainer`, `onXFixed` = `onXContainer`, `onXFixedVariant` = `onXContainer`. No baseline purple may survive. Check the parameter list with Context7 (§16).
- Dynamic colour stays off.

### 4.3 Reader-only colours

`ReaderColors` is a small `@Immutable` data class provided through `LocalReaderColors`. It holds:

| Token | Paper | Night | Sepia | Black |
|---|---|---|---|---|
| highlightPlaying (rect behind the audible sentence) | `#F3DD9E` | `#4B3C1C` | `#E6C878` | `#3A2F17` |
| highlightSelected (rect behind the tapped sentence) | `#DCE4EE` | `#2C3846` | `#D6DCE0` | `#232D38` |
| spokenUnderline (paused: the last spoken sentence) | primary at 70% alpha | same rule | same rule | same rule |
| quoteBar (QUOTE start bar) | = outlineVariant | = outlineVariant | = outlineVariant | = outlineVariant |

### 4.4 Cover cloths

Generated covers (§10.1.4) use one of eight cloth colours, with cream `#F3E9D6` text and rule:

| Index | 0 | 1 | 2 | 3 | 4 | 5 | 6 | 7 |
|---|---|---|---|---|---|---|---|---|
| Cloth | `#6E2A22` | `#243447` | `#2F4A3A` | `#8A5E1F` | `#4A5560` | `#24575A` | `#5B4330` | `#7A3E4A` |

The covers use the same colours in every theme: they are book objects, not chrome.

### 4.5 Verified contrast

Measured with the WCAG 2.x formula. §13 adds a unit test that keeps these at or above their floors.

| Pair | Ratio | Floor |
|---|---|---|
| onSurface on surface: Paper / Night / Sepia / Black | 15.20 / 14.69 / 10.84 / 14.29 | 7.0 |
| primary on surface: Paper / Night / Sepia / Black | 6.27 / 9.41 / 6.17 / 9.63 | 4.5 |
| onSurfaceVariant on surfaceContainerHighest: Paper / Night / Sepia / Black | 5.47 / 6.50 / 4.55 / 6.35 | 4.5 |
| onPrimary on primary: Paper / Night / Sepia / Black | 6.75 / 7.27 / 7.50 / 6.57 | 4.5 |
| onPrimaryContainer on primaryContainer: Paper / Night | 12.35 / 8.07 | 4.5 |
| onSecondary on secondary: Paper / Night / Sepia | 6.52 / 7.74 / 7.00 | 4.5 |
| onTertiary on tertiary: Paper / Night / Black | 6.47 / 7.82 / 7.04 | 4.5 |
| onSurface on highlightPlaying: Paper / Night / Sepia / Black | 12.2 / 8.49 / 8.09 / 8.94 | 7.0 |
| onSurface on highlightSelected: Paper / Night / Sepia / Black | 12.77 / 9.46 / 9.52 / 9.50 | 7.0 |
| inverseOnSurface on inverseSurface: Paper / Night / Sepia / Black | 11.25 / 12.04 / 10.84 / 12.15 | 4.5 |
| cream `#F3E9D6` on each cloth | 8.64, 10.52, 8.07, **4.71**, 6.32, 6.74, 7.61, 6.67 | 4.5 |

Cloth 3 (`#8A5E1F`) is the weakest at 4.71. The cover title is at least 11sp SemiBold, so this passes AA. Do not lighten the cream.

### 4.6 Resolving the reader theme

```kotlin
enum class ReaderTheme { AUTO, PAPER, SEPIA, NIGHT, BLACK }

enum class Palette(val isLight: Boolean) { PAPER(true), SEPIA(true), NIGHT(false), BLACK(false) }

fun ReaderTheme.resolve(systemDark: Boolean): Palette = when (this) {
    ReaderTheme.AUTO -> if (systemDark) Palette.NIGHT else Palette.PAPER
    ReaderTheme.PAPER -> Palette.PAPER
    ReaderTheme.SEPIA -> Palette.SEPIA
    ReaderTheme.NIGHT -> Palette.NIGHT
    ReaderTheme.BLACK -> Palette.BLACK
}
```

- App chrome uses `if (isSystemInDarkTheme()) Palette.NIGHT else Palette.PAPER`.
- `DinleTheme(palette: Palette, content)` provides `MaterialTheme(colorScheme, typography, shapes)` and `LocalReaderColors`.
- `ReaderScreen` wraps its whole body (Scaffold, sheets, dialogs) in `DinleTheme(settings.readerTheme.resolve(isSystemInDarkTheme()))`.
- **System bars.** `enableEdgeToEdge()` stays in `MainActivity`. While the reader is shown, set `WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = palette.isLight` and `isAppearanceLightNavigationBars = palette.isLight` in a `DisposableEffect(palette)`. On dispose, put both back to `!systemDark`, so Library and Settings follow the system again.

## 5. Typography

### 5.1 Families

```kotlin
// ui/theme/Type.kt
val Literata: FontFamily = FontFamily(
    Font(R.font.literata_regular, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.literata_italic, FontWeight.Normal, FontStyle.Italic),
    Font(R.font.literata_semibold, FontWeight.SemiBold, FontStyle.Normal),
    Font(R.font.literata_semibold_italic, FontWeight.SemiBold, FontStyle.Italic),
)
```

- Serif = `Literata`. Sans = `FontFamily.Default` (the system UI font).
- The heaviest Literata weight is SemiBold (600). Never request `FontWeight.Bold` or W700 with Literata. Where the code says bold today (HEADING), use SemiBold.

### 5.2 Type scale (`Typography`)

| Style | Family | Size / line height (sp) | Weight | Use |
|---|---|---|---|---|
| headlineMedium | Serif | 28 / 36 | 600 | Library title (large top bar) |
| headlineSmall | Serif | 24 / 32 | 600 | Chapter title in the reader header, empty-state titles |
| titleLarge | Serif | 20 / 26 | 600 | Screen titles, sheet titles, dialog titles |
| titleMedium | Serif | 16 / 20 | 600 | Card titles, next-chapter title |
| titleSmall | Serif | 14 / 18 | 600 | Book titles on cards, model names |
| bodyLarge | Sans | 16 / 24 | 400 | Body text in the UI (not book text) |
| bodyMedium | Sans | 14 / 20 | 400 | Supporting text, licence paragraphs |
| bodySmall | Sans | 12 / 16 | 400 | Meta lines |
| labelLarge | Sans | 14 / 20 | 500 | Buttons, chips |
| labelMedium | Sans | 12 / 16 | 500 | Pills, eyebrows |
| labelSmall | Sans | 11 / 16 | 500 | Tags, progress percent |

Other roles (displayX, headlineLarge) are set to the nearest row above with the same family rule. Letter spacing is 0 for every serif style and stays the M3 default for sans styles.

- **Numbers that change in place** (progress percent, speed, sleep time, chapter n of m, text size) use `fontFeatureSettings = "tnum"`, so they don't jitter.
- **No all-caps transforms** anywhere: no `uppercase()` on display text, and no `textAllCaps`. Language tags (`EN`, `TR`) are data and stay as they are.

### 5.3 Book text style

```kotlin
val bookStyle = TextStyle(
    fontFamily = Literata,
    fontSize = 18.sp * settings.fontScale,
    lineHeight = 18.sp * settings.fontScale * settings.lineHeight,
    color = MaterialTheme.colorScheme.onSurface,
    textAlign = TextAlign.Start,
    lineBreak = LineBreak.Paragraph,
    hyphens = Hyphens.Auto,
    localeList = LocaleList(book.language.tag),   // "en" or "tr": hyphenation + Turkish locl (D9)
)
```

- Do not set `fontFeatureSettings` on the book style (D9). Do not set `lineHeightStyle`; keep the default line metrics the probe was tuned on.
- Block kinds (`ReaderBlock`):

| Kind | Style |
|---|---|
| PARAGRAPH | `bookStyle` |
| HEADING | `bookStyle.copy(fontWeight = SemiBold, fontSize = ×1.3, lineHeight = ×1.3)`, plus `Modifier.semantics { heading() }` on the Text, plus bottom padding of 0.25 × the line height inside the item |
| QUOTE | `bookStyle.copy(fontStyle = Italic)`. Start indent 20dp: a 2dp `quoteBar` line drawn at x = 0 with `drawBehind` on the Row, then 18dp of space before the Text. The Text still starts at the item top. |
| LIST_ITEM | The bullet is its own `Text("•", style = bookStyle, color = onSurfaceVariant)` with `width(20.dp)`, as today: the bullet must not enter the block's text or its offsets. |
| PREFORMATTED | `bookStyle.copy(fontFamily = FontFamily.Monospace, fontSize = ×0.9, lineHeight = ×0.9, hyphens = Hyphens.None)` |

- Space between blocks: `Arrangement.spacedBy(0.5 × bookStyle.lineHeight)`, converted to dp with `LocalDensity`. At the defaults (18sp × 1.5) that is 13.5sp.

## 6. Spacing, shape, elevation, motion

### 6.1 Spacing

- 4dp grid.
- Screen side margins: 16dp, or 24dp when the window is at least 600dp wide.
- Reader side padding: 24dp. The reader column has a max width of 640dp and is centred (`Modifier.widthIn(max = 640.dp)` inside a `Box(contentAlignment = TopCenter)`). Licenses has the same 640dp max width.
- Gaps: 8dp between related items, 16dp between groups, 24dp between sections.
- Lists: list rows are at least 56dp tall (72dp with supporting text). Touch targets are at least 48dp.

### 6.2 Shape

| Element | Corner |
|---|---|
| Book covers (real and generated) | 6dp |
| Cards, grouped settings cards, dialogs | 16dp |
| Bottom sheets (top corners) | 24dp |
| Pills, chips, segmented buttons, FAB | fully rounded (`CircleShape` / 50%) |
| Highlight rects | 4dp |

`Shapes(extraSmall = 4.dp, small = 8.dp, medium = 16.dp, large = 24.dp, extraLarge = 28.dp)`.

### 6.3 Elevation

- Elevation is tonal.
  - Dock and top bars: surface or surfaceContainerLow, with a 1dp `outlineVariant` hairline on the edge facing the content.
  - Cards: surfaceContainerLow.
  - Sheets: surfaceContainerLow.
  - Dialogs: surfaceContainerHigh.
- A shadow is allowed only on the Play button and the FAB, and only in light palettes (3dp). Use none in dark palettes.

### 6.4 Motion

- Easing: `CubicBezierEasing(0.2f, 0f, 0f, 1f)` for enters and state changes. Exits use `FastOutLinearInEasing`.
- Durations: 150ms for state flips (pressed states, pill label changes, highlight fade-out). 250ms for enters (return pill, banners).
- No infinite or decorative animations. The only indeterminate animation allowed is the progress indicator while the dock is buffering or a book or voice is importing.
- Compose already follows the system animator duration scale. Do not override it.

## 7. Icons

### 7.1 Launcher icon (D1)

> Superseded. The launcher icon is now concept B, the bound book with a bookmark: see [`design/README.md`](../../design/README.md). The rest of this section is the original v1 icon, kept as a record.

The glyph is an open book (two pages meeting at the spine) with five rounded voice bars rising from the spine. It spans x 30–78 and y 33–77 in the 108dp canvas. Its farthest point is 30.6dp from the centre, inside the 33dp safe-zone radius, so no launcher mask can clip it.

`res/drawable/ic_launcher_background.xml`

```xml
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path
        android:fillColor="#9A3F24"
        android:pathData="M0,0h108v108h-108z" />
</vector>
```

`res/drawable/ic_launcher_foreground.xml`

```xml
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <!-- Pages -->
    <path
        android:fillColor="#F6EEDF"
        android:pathData="M52.5,58C46,53.5 38,52.5 30,54.5L30,74C38,72 46,73 52.5,77Z M55.5,58C62,53.5 70,52.5 78,54.5L78,74C70,72 62,73 55.5,77Z" />
    <!-- Voice bars -->
    <path
        android:fillColor="#F6EEDF"
        android:pathData="M42,40a1.8,1.8 0,0 1,1.8,1.8v2.4a1.8,1.8 0,0 1,-3.6,0v-2.4a1.8,1.8 0,0 1,1.8,-1.8zM48,37a1.8,1.8 0,0 1,1.8,1.8v8.4a1.8,1.8 0,0 1,-3.6,0v-8.4a1.8,1.8 0,0 1,1.8,-1.8zM54,33a1.8,1.8 0,0 1,1.8,1.8v16.4a1.8,1.8 0,0 1,-3.6,0v-16.4a1.8,1.8 0,0 1,1.8,-1.8zM60,37a1.8,1.8 0,0 1,1.8,1.8v8.4a1.8,1.8 0,0 1,-3.6,0v-8.4a1.8,1.8 0,0 1,1.8,-1.8zM66,40a1.8,1.8 0,0 1,1.8,1.8v2.4a1.8,1.8 0,0 1,-3.6,0v-2.4a1.8,1.8 0,0 1,1.8,-1.8z" />
</vector>
```

`res/drawable/ic_launcher_monochrome.xml` is the same file as the foreground with both `fillColor` values set to `#FFFFFFFF`. Android 13+ themed icons tint it.

`res/mipmap-anydpi/ic_launcher.xml` and `res/mipmap-anydpi/ic_launcher_round.xml` (identical; `minSdk` 26 means every device supports adaptive icons, so no PNG mipmaps are needed):

```xml
<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />
</adaptive-icon>
```

`AndroidManifest.xml`, on `<application>`: add `android:icon="@mipmap/ic_launcher"` and `android:roundIcon="@mipmap/ic_launcher_round"` (and `android:localeConfig`, §12.4). Change nothing else in the manifest.

### 7.2 Splash (API 31+)

The system splash shows the adaptive icon on the window background colour:

- `res/values-v31/themes.xml`: same as `values/themes.xml`, plus `<item name="android:windowSplashScreenBackground">#FAF6EF</item>`.
- `res/values-night-v31/themes.xml`: the same with `#16130F`.

### 7.3 Status-bar icon

`res/drawable/ic_stat_dinle.xml` is a 24dp white silhouette: two pages and three bars. It is not a scaled launcher glyph; the shapes are thickened so they still read at 24dp.

```xml
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
    <path
        android:fillColor="#FFFFFFFF"
        android:pathData="M11.2,12.6C9.2,11.3 6.4,11 3.5,11.6V19.4C6.4,18.8 9.2,19.1 11.2,20.5Z M12.8,12.6C14.8,11.3 17.6,11 20.5,11.6V19.4C17.6,18.8 14.8,19.1 12.8,20.5Z" />
    <path
        android:fillColor="#FFFFFFFF"
        android:pathData="M8.5,5.5a1,1 0,0 1,1,1v2a1,1 0,0 1,-2,0v-2a1,1 0,0 1,1,-1zM12,3a1,1 0,0 1,1,1v5.5a1,1 0,0 1,-2,0v-5.5a1,1 0,0 1,1,-1zM15.5,5.5a1,1 0,0 1,1,1v2a1,1 0,0 1,-2,0v-2a1,1 0,0 1,1,-1z" />
</vector>
```

### 7.4 Media3 notification small icon (D8)

`DefaultMediaNotificationProvider` (media3-session) takes the small icon from the drawable resource `media3_notification_small_icon`. The library defines it as an alias. This was checked in `media3-session-1.11.1.aar` (SHA-256 `bc7a495f10fb9964ffc76c50b3aea7e65af249d1b667af6713945a8dc181577e`):

```
R.txt:                 int drawable media3_notification_small_icon 0x0
res/values/values.xml: <drawable name="media3_notification_small_icon">@drawable/media3_icon_circular_play</drawable>
```

The app overrides it with a same-named alias. App resources win over library resources at merge time. Create `res/values/drawables.xml`:

```xml
<resources>
    <!-- Media3's DefaultMediaNotificationProvider reads this name; app resources override the library's alias. -->
    <drawable name="media3_notification_small_icon">@drawable/ic_stat_dinle</drawable>
</resources>
```

Do not change `PlaybackService` or the notification provider.

**Verify before the change** (exact commands; run from the repo root after any build has populated the Gradle cache):

```bash
AAR=$(find ~/.gradle/caches -name 'media3-session-1.11.1.aar' | head -1)
unzip -p "$AAR" R.txt | grep -n 'media3_notification_small_icon'
unzip -p "$AAR" res/values/values.xml | grep -n 'media3_notification_small_icon'
```

Expected: the two lines quoted above. If the name differs in the cached AAR, stop and report: Media3 must not be upgraded in this pass.

**Verify after the change:**

```bash
$ANDROID_HOME/build-tools/36.1.0/aapt2 dump resources app/build/outputs/apk/debug/app-debug.apk | grep -A1 'drawable/media3_notification_small_icon'
```

Expected: the entry resolves to `@drawable/ic_stat_dinle` (shown as its resource id), not to `media3_icon_circular_play`. On a device, the status bar shows the book glyph while playing (NEEDS-DEVICE N2).

### 7.5 In-app icons

- Vector drawables in `res/drawable/`, 24dp, viewport 24, single path, `android:fillColor="#FF000000"`. Compose tints them through `Icon(painterResource(R.drawable.ic_x), contentDescription, tint = …)`.
- `ic_arrow_back` and `ic_chevron_right` get `android:autoMirrored="true"`. The media icons are not mirrored.
- Geometry comes from Google's Material Icons (Apache License 2.0), except `ic_bedtime` and `ic_spark`, which were drawn for Dinle. When these files land, add this line under `# Libraries` in `licenses.md`: `- Material Icons (Google), a subset redrawn as Android vector drawables: Apache License 2.0`.

| File | pathData |
|---|---|
| `ic_arrow_back` | `M20,11H7.83l5.59,-5.59L12,4l-8,8 8,8 1.41,-1.41L7.83,13H20v-2z` |
| `ic_toc` | `M3,9h14V7H3v2zM3,13h14v-2H3v2zM3,17h14v-2H3v2zM19,17h2v-2h-2v2zM19,7v2h2V7h-2zM19,13h2v-2h-2v2z` |
| `ic_text_format` | `M9,4v3h5v12h3V7h5V4H9zM3,12h3v7h3v-7h3V9H3v3z` |
| `ic_play` | `M8,5v14l11,-7z` |
| `ic_pause` | `M6,19h4V5H6v14zM14,5v14h4V5h-4z` |
| `ic_skip_previous` | `M6,6h2v12H6zM9.5,12l8.5,6V6z` |
| `ic_skip_next` | `M6,18l8.5,-6L6,6v12zM16,6v12h2V6h-2z` |
| `ic_add` | `M19,13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z` |
| `ic_remove` | `M19,13H5v-2h14v2z` |
| `ic_more_vert` | `M12,8c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2 -2,0.9 -2,2 0.9,2 2,2zM12,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2zM12,16c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2z` |
| `ic_settings` | `M19.14,12.94c0.04,-0.3 0.06,-0.61 0.06,-0.94c0,-0.32 -0.02,-0.64 -0.07,-0.94l2.03,-1.58c0.18,-0.14 0.23,-0.41 0.12,-0.61l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41h-3.84c-0.24,0 -0.43,0.17 -0.47,0.41L9.25,5.35C8.66,5.59 8.12,5.92 7.63,6.29L5.24,5.33c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58C4.84,11.36 4.8,11.69 4.8,12s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.47,-0.41l0.36,-2.54c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32c0.12,-0.22 0.07,-0.47 -0.12,-0.61L19.14,12.94zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 3.6,-3.6s3.6,1.62 3.6,3.6S13.98,15.6 12,15.6z` |
| `ic_graphic_eq` | `M7,18h2V6H7v12zM11,22h2V2h-2v20zM3,14h2v-4H3v4zM15,18h2V6h-2v12zM19,10v4h2v-4h-2z` |
| `ic_tune` | `M3,17v2h6v-2H3zM3,5v2h10V5H3zM13,21v-2h8v-2h-8v-2h-2v6h2zM7,9v2H3v2h4v2h2V9H7zM21,13v-2H11v2h10zM15,9h2V7h4V5h-4V3h-2v6z` |
| `ic_bedtime` | `M12.3,3a9,9 0 1,0 8.7,11.3a7,7 0 0,1 -8.7,-11.3z` |
| `ic_spark` | `M12,3l2.3,6.7L21,12l-6.7,2.3L12,21l-2.3,-6.7L3,12l6.7,-2.3z` |
| `ic_eco` | `M6.05,8.05c-2.73,2.73 -2.73,7.15 -0.02,9.88c1.47,-3.4 4.09,-6.24 7.36,-7.93c-2.77,2.34 -4.71,5.61 -5.39,9.32c2.6,1.23 5.8,0.78 7.95,-1.37C19.43,14.47 20,4 20,4S9.53,4.57 6.05,8.05z` |
| `ic_expand_more` | `M16.59,8.59L12,13.17 7.41,8.59 6,10l6,6 6,-6z` |
| `ic_expand_less` | `M12,8l-6,6 1.41,1.41L12,10.83l4.59,4.58L18,14z` |
| `ic_chevron_right` | `M10,6L8.59,7.41 13.17,12l-4.58,4.59L10,18l6,-6z` |
| `ic_check` | `M9,16.17L4.83,12l-1.42,1.41L9,19 21,7l-1.41,-1.41z` |
| `ic_delete` | `M6,19c0,1.1 0.9,2 2,2h8c1.1,0 2,-0.9 2,-2V7H6v12zM19,4h-3.5l-1,-1h-5l-1,1H5v2h14V4z` |
| `ic_file` | `M14,2H6c-1.1,0 -1.99,0.9 -1.99,2L4,20c0,1.1 0.89,2 1.99,2H18c1.1,0 2,-0.9 2,-2V8l-6,-6zM16,18H8v-2h8v2zM16,14H8v-2h8v2zM13,9V3.5L18.5,9H13z` |
| `ic_folder` | `M10,4H4c-1.1,0 -1.99,0.9 -1.99,2L2,18c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V8c0,-1.1 -0.9,-2 -2,-2h-8l-2,-2z` |
| `ic_open_in_new` | `M19,19H5V5h7V3H5c-1.11,0 -2,0.9 -2,2v14c0,1.1 0.89,2 2,2h14c1.1,0 2,-0.9 2,-2v-7h-2v7zM14,3v2h3.59l-9.83,9.83 1.41,1.41L19,6.41V10h2V3h-7z` |
| `ic_info` | `M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM13,17h-2v-6h2v6zM13,9h-2V7h2v2z` |

Template:

```xml
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
    <path
        android:fillColor="#FF000000"
        android:pathData="…" />
</vector>
```

Sizes: 24dp in buttons and rows, 28dp for skip in the dock, 36dp for play/pause in the dock, 18dp inside pills and chips.

## 8. Strings and Turkish (D2)

### 8.1 Rules

- **Resources.** Every user-visible string, including every `contentDescription`, snackbar, dialog and error, comes from `res/values/strings.xml` through `stringResource`, `pluralStringResource`, or `context.getString`. The only exceptions:
  - `VoiceTestPanel` (D13);
  - data shown as is: book titles, chapter titles, model display names, licence names and texts, file names;
  - formatted numbers, the `·` separator and the `×` sign (both in Literata and in the system font).
- **ViewModels hold no display strings.** They expose typed values (enums, sealed types, `@StringRes Int` with arguments). The screen turns them into text. Snackbar messages are typed events, and the screen resolves them with `stringResource`/`getString` before showing them.
- **Keys** use the screen prefix and snake_case, exactly as in Appendix A.
- **Turkish** (`values-tr/strings.xml`) has the same keys, except strings marked `translatable="false"`, which live only in `values/`.
  - Formal "siz" in sentences; bare imperative on buttons (Ekle, Kaldır).
  - Never attach a case suffix to a format argument. Vowel harmony depends on the value, so sentences are built around postpositions ("için", "ile") or a colon instead. Proper nouns that are fixed text (Eko, Oynat, Ayarlar, Dinle) can take a suffix with an apostrophe, as Appendix A shows.
- **XML escaping.**
  - Write an apostrophe as `\'` (EN "can\'t", TR "Eko\'ya").
  - Write `&` as `&amp;`.
  - Use the real characters `…` `“ ” ‘ ’` `›` `·` `×` `↓`. Literata and the system font have all of them; never use `...`.
- **Percent.**
  - A string with format arguments writes a literal percent as `%%`: EN `%1$d%%` → "42%"; TR `%%%1$d` → "%42".
  - A string with no arguments that contains `%` gets `formatted="false"` and a single `%`.
- **Plurals.** Use `<plurals>`. Turkish has no plural form after a number, so `one` and `other` are the same text.
- **Times.** Clock times come from `DateFormat.getTimeFormat(context)`, as today, so they follow the phone's 12/24h setting and locale.
- **Machine numbers** use `Locale.ROOT` (I10). Speed: `"%.1f×"`. Line spacing: `"%.1f"`. Pause: `"%.2f×"`. Size: `"%.1f MB"`.
- **Language names** are endonyms, `translatable="false"`: "English", "Türkçe".
- **The OEM battery lines** (`settings_battery_*`) keep vendor and menu names. The Turkish menu paths are the best-known Turkish firmware labels and may differ by firmware version (NEEDS-DEVICE N11 is optional).

### 8.2 Per-app language (D16)

`res/xml/locales_config.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<locale-config xmlns:android="http://schemas.android.com/apk/res/android">
    <locale android:name="en" />
    <locale android:name="tr" />
</locale-config>
```

Manifest `<application>`: `android:localeConfig="@xml/locales_config"`. No AppCompat and no code is needed: on Android 13+ the system's per-app language setting switches the resources. On older versions the app follows the phone language.

Book text is not affected: the reader's `localeList` comes from the book's language (§5.3), not the UI language.

## 9. Foundation

### 9.1 Theme files (`ui/theme/`)

| File | Contents |
|---|---|
| `Color.kt` | The §4.1 values as `private val` constants, and `fun colorSchemeFor(palette: Palette): ColorScheme` (§4.2). |
| `ReaderColors.kt` | `@Immutable data class ReaderColors(highlightPlaying, highlightSelected, spokenUnderline, quoteBar)`, `fun readerColorsFor(palette, scheme)`, and `val LocalReaderColors = staticCompositionLocalOf { readerColorsFor(Palette.PAPER, …) }`. |
| `Type.kt` | `Literata` (§5.1), `DinleTypography` (§5.2), and `fun bookTextStyle(fontScale, lineHeight, language): TextStyle` (§5.3). |
| `Shape.kt` | `DinleShapes` (§6.2) and `CoverShape = RoundedCornerShape(6.dp)`. |
| `Motion.kt` | `EmphasizedEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)`, `DurationShort = 150`, `DurationMedium = 250`. |
| `Theme.kt` | `enum class Palette` and `ReaderTheme.resolve` (§4.6), and `@Composable fun DinleTheme(palette: Palette, content)`. The old dark-only scheme is deleted. |

`MainActivity`: `DinleTheme(if (isSystemInDarkTheme()) Palette.NIGHT else Palette.PAPER) { … }`. Everything else in `MainActivity` stays, apart from the two new navigation callbacks (§12.3).

### 9.2 Window themes

The black window is replaced by a paper or night window, so there is no flash in the wrong colour before Compose draws. The deprecated `statusBarColor`/`navigationBarColor` items are removed; `enableEdgeToEdge()` owns the bars.

| File | Content |
|---|---|
| `res/values/colors.xml` | `<color name="window">#FAF6EF</color>` |
| `res/values-night/colors.xml` | `<color name="window">#16130F</color>` |
| `res/values/themes.xml` | `Theme.Dinle`, parent `android:Theme.Material.Light.NoActionBar`, item `android:windowBackground` = `@color/window` |
| `res/values-night/themes.xml` | the same, parent `android:Theme.Material.NoActionBar` |
| `res/values-v31/themes.xml` | the same as `values`, plus `android:windowSplashScreenBackground` = `@color/window` |
| `res/values-night-v31/themes.xml` | the same as `values-night`, plus `android:windowSplashScreenBackground` = `@color/window` |

All four theme files are needed: Android ranks the night qualifier above the API level when it picks resources.

### 9.3 Shared composables (`ui/common/`)

Small, single-purpose files:

| File | What it is |
|---|---|
| `SectionTitle.kt` | Serif `titleSmall`, onSurfaceVariant, `semantics { heading() }`, padding top 24dp, bottom 8dp. |
| `SettingsGroup.kt` | A surfaceContainerLow card (16dp corners) that stacks rows with 1dp outlineVariant dividers inset 16dp. |
| `Stepper.kt` | `Stepper(label, value, onMinus, onPlus, minusDescription, plusDescription, minusEnabled, plusEnabled)`. A 56dp-tall row: label in bodyLarge (weight 1f); a 48dp `IconButton` with `ic_remove`, drawn as a 40dp circle with a 1dp outline; the value in labelLarge with `tnum`, `widthIn(min = 56.dp)`, centred; then the same button with `ic_add`. |
| `ThemeSwatches.kt` | The five reader-theme swatches (§10.5), used in the reader sheet and in Settings. |
| `ConfirmRemoveDialog.kt` | `AlertDialog`: title, body, a confirm `TextButton` (`action_remove`, error colour) and a dismiss `TextButton` (`action_cancel`). |
| `CoverCloth.kt` | `val COVER_CLOTHS: List<Color>` (§4.4) and `fun coverClothIndex(title: String, author: String): Int` (§10.1.4). Pure; unit-tested. |
| `GeneratedCover.kt` | The cloth cover (§10.1.4). |
| `BookCover.kt` | Shows the real `coverPath` image when it decodes (as `Cover` does today); otherwise `GeneratedCover`. 6dp corners and a 1dp outlineVariant border on both kinds, so light covers keep an edge on Paper. |
| `Pill.kt` | A 32dp-tall `Surface(shape = CircleShape)` with an optional 18dp leading icon and a labelMedium label (`tnum`, `maxLines = 1`, ellipsis). It has `minimumInteractiveComponentSize()`, an `onClickLabel`, and the colours given by its caller. |

## 10. Screens

### 10.1 Library

```
┌────────────────────────────────────────┐
│ Library                       [≋]  [⚙] │  LargeTopAppBar, collapses on scroll
│ ┌ No voices yet ─────────────────────┐ │  only while no voice is installed
│ │ You can read now. To listen, add…  │ │
│ │                       [Get voices] │ │
│ └────────────────────────────────────┘ │
│ ┌ Continue ──────────────────────────┐ │  the last-read (or playing) book
│ │ ┌──┐ Title of the book             │ │
│ │ │  │ Chapter title            (▶)  │ │
│ │ └──┘ ▬▬▬▬▬▬▬▬▬──────────  42%      │ │
│ └────────────────────────────────────┘ │
│  ┌────┐  ┌────┐  ┌────┐                │  GridCells.Adaptive(96.dp)
│  │    │  │    │  │    │                │
│  └────┘  └────┘  └────┘                │
│  Title   Title   Title                 │
│  Author  Author  Author                │
│  42% · EN ⋮ New · TR ⋮ 7% · EN ⋮       │
│                      ( + Add book )    │  Extended FAB
└────────────────────────────────────────┘
```

**10.1.1 Frame**

- **Top bar.** `LargeTopAppBar`, title `library_title`, with `exitUntilCollapsedScrollBehavior` (its nested scroll on the Scaffold). Container surface; scrolled container surfaceContainerLow.
  - Actions: `IconButton(ic_graphic_eq, cd_voices)` → `navigator.push(Route.Models)`; `IconButton(ic_settings, cd_settings)` → `navigator.push(Route.Settings)`.
  - The Import, Models and Settings text buttons are removed.
- **Grid.** `LazyVerticalGrid(GridCells.Adaptive(96.dp))`.
  - Content padding: horizontal = screen margin, top 8dp, bottom 96dp (clearance for the FAB).
  - Spacing: `horizontalArrangement = spacedBy(12.dp)`, `verticalArrangement = spacedBy(20.dp)`.
  - The banner and the Continue card are full-span items (`span = { GridItemSpan(maxLineSpan) }`) before the books.
- **FAB.** `ExtendedFloatingActionButton`, icon `ic_add`, text `library_add_book`. It launches the same document picker with the same MIME types as today.
  - While importing, the icon becomes a 20dp `CircularProgressIndicator` (2dp stroke), the text becomes `library_adding`, and taps do nothing.
  - Hidden while the library is empty, because the empty state has its own button.
- **Messages.** A typed `LibraryMessage { Duplicate; ImportFailed(detail: String) }`, shown in the Scaffold's snackbar host:
  - `Duplicate` → `library_duplicate`;
  - `ImportFailed` → `library_import_failed` with the importer's detail as the argument.

**10.1.2 Book card**

- **Cover.** `BookCover` at 2:3, full cell width.
- **Text under the cover.**
  - Title: `titleSmall` (serif), `maxLines = 2`, ellipsis, top padding 8dp.
  - Author: `bodySmall`, onSurfaceVariant, `maxLines = 1`. Omitted when blank.
  - Meta row, 48dp tall: the progress label (`labelSmall`, `tnum`), then `" · "` and the language tag (`book.language.tag.uppercase()`). Then a trailing 48dp `IconButton(ic_more_vert, 20dp icon, cd_book_options(title))` that opens the menu.
- **Progress label.**
  - `library_new` when the book has no saved position. This needs `LibraryItem.started: Boolean`.
  - Otherwise `percent_value(progressPercent)`.
  - There is no "finished" state: the percent cannot reliably reach 100.
- **Taps.** Tap opens the reader, as today. Long-press opens the same menu as ⋮.
- **Semantics.**
  - The card's clickable area merges its descendants. Its description is `cd_book_with_author(title, author, progressPhrase)`, or `cd_book(title, progressPhrase)` when there is no author.
  - `progressPhrase` is `library_new` or `library_read_percent(p)`.
  - The cover image is decorative (`contentDescription = null`).
- **Menu** (`DropdownMenu` anchored to ⋮), in this order:
  1. A non-interactive label, `library_book_language`: `labelMedium`, onSurfaceVariant.
  2. Two items, `language_en` and `language_tr`. The current one has `ic_check` as its leading icon and `semantics { selected = true }`. On click: `vm.setLanguage(id, lang)`, as today.
  3. A `HorizontalDivider`.
  4. `library_remove_book` with `ic_delete`. It opens `ConfirmRemoveDialog`:
     - title: `dialog_remove_title(title)`;
     - body: `library_remove_body`;
     - confirm: `vm.delete(id)`, exactly as today.

**10.1.3 Continue card and banner**

- **Continue card.** Shown when any book has a saved position.
  - **Which book:** the one the player holds (`controller.state.bookId`) when its status is not IDLE, ENDED or ERROR; otherwise the book with the latest `ReadingPosition.updatedAtMillis`.
  - **Container:** a surfaceContainerLow card with 16dp corners and 12dp padding. The whole card is clickable and opens the reader.
  - **Content**, in a Row:
    - `BookCover` at 56×84dp.
    - A column (weight 1f), 12dp from the cover:
      - Eyebrow (`labelMedium`, onSurfaceVariant): `library_now_listening` while the player is PLAYING, BUFFERING or PREPARING with this book; `library_paused` while PAUSED with it; otherwise `library_continue`.
      - Title: `titleMedium`, `maxLines = 2`.
      - Chapter line (`bodySmall`): the chapter title, or `chapter_number(n)` when the title is blank.
      - Progress row: a 3dp bar (primary on outlineVariant, drawn with `drawBehind`, `clearAndSetSemantics {}`) and the percent (`labelSmall`, `tnum`).
    - A trailing button, only while this book is in the player:
      - `ic_pause` (`cd_pause`) while PLAYING, BUFFERING or PREPARING → `controller.pause()`;
      - `ic_play` (`cd_resume`) while PAUSED → `controller.resume()`.
      - It is a `FilledTonalIconButton`, 48dp.
      - There is no Play-from-library: starting playback needs the reader's viewport (`PlayStart`), so it stays in the reader.
  - **ViewModel:** `LibraryViewModel` gains the `PlaybackController` (from `container.playback`) and exposes `continueItem: ContinueItem?(book, chapterIndex, percent, status)`.
- **No-voices banner.** Shown while no voice model is installed. Use the same installed-models flow that `ModelsViewModel` observes, exposed as `hasVoices`.
  - A secondaryContainer card, 16dp corners, 16dp padding.
  - Title: `library_no_voices_title` (`titleMedium`).
  - Body: `library_no_voices_body` (`bodyMedium`).
  - An end-aligned `TextButton(action_get_voices)` → `Route.Models`.
  - It cannot be dismissed. It goes away when a voice is added.

**10.1.4 Generated cover**

```kotlin
/** Stable across releases: the same title and author always get the same cloth. */
fun coverClothIndex(title: String, author: String): Int {
    val key = Normalizer.normalize(title.trim() + "\u001F" + author.trim(), Normalizer.Form.NFC).lowercase()
    return Math.floorMod(key.hashCode(), COVER_CLOTHS.size)
}
```

- A Box with `CoverShape` and the cloth colour as its background.
- An inset rule: a 1dp border in cream at 35% alpha, inset 6dp, with 3dp corners.
- **Title.**
  - `BasicText` in Literata SemiBold, cream, with `autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 20.sp, stepSize = 1.sp)`.
  - `maxLines = 4`, ellipsis, `lineBreak = LineBreak.Heading`, `hyphens = Hyphens.Auto`, `localeList = LocaleList(book.language.tag)`.
  - Padded 12dp inside the rule and top-aligned.
  - No case transform: Turkish İ/ı show as written.
- **Author.** `bodySmall` sans, cream at 80% alpha, `maxLines = 2`, bottom-aligned, 12dp padding.
- **Small covers.** When the cover is under 72dp wide (the Continue card), show the title only, `maxLines = 3`, `maxFontSize = 13.sp`, with no author.
- **Semantics.** Decorative; the card carries the text.

**10.1.5 Empty state** (no books)

- A centred column, max width 360dp.
- A decorative stack of three plain cloth rectangles (48×72dp, cloths 0, 1 and 2, rotated −6°, 0° and +6°, overlapping by 50%).
- 24dp below it: `library_empty_title` (`headlineSmall`).
- Then `library_empty_body` (`bodyLarge`, onSurfaceVariant, centred).
- Then 24dp of space and a filled `Button` with `ic_add` and `library_add_book`.

### 10.2 Reader

```
┌────────────────────────────────────────┐
│ ←  Book title                  [☰] [Aa]│  pinned TopAppBar (D14)
│    Chapter title                       │
├────────────────────────────────────────┤
│   Previous chapter                     │  ┐
│                                        │  │ item 0, key "prev"
│   Chapter 3 of 12                      │  │ (the header lives here)
│   The Chapter Title                    │  │
│   ───                                  │  ┘
│   Paragraph text in Literata, set in   │  items "b0" … "bN"
│   ▓▓the audible sentence highlighted▓▓ │
│   with a rounded rect per line.        │
│  ┌ Next chapter ──────────────────── › ┐│  item "next"
│  │ Title of the next chapter           ││
│  └─────────────────────────────────────┘│
│           ( ≋ Return to audio )        │  overlay, only when !follow
├────────────────────────────────────────┤
│ ▬▬▬▬▬▬▬▬▬▬▬▬───────────────────────────│  2dp chapter progress
│ (✦ Quality) (≡ 1.0×)         (☾ Sleep) │  status row, 48dp
│        ⏮         ( ▶ )         ⏭       │  controls, 88dp
└────────────────────────────────────────┘
```

**10.2.1 Top bar** (pinned, no scroll behaviour)

- Container surface. The colour does not change on scroll.
- Navigation: `IconButton(ic_arrow_back, action_back)` → `onBack`.
- Title slot, a Column:
  - the book title (`titleMedium` serif, `maxLines = 1`, ellipsis);
  - the chapter label (`labelMedium`, onSurfaceVariant, `maxLines = 1`): the chapter title, or `chapter_number(index + 1)` when it is blank.
  - Both are empty while loading.
- Actions:
  - `IconButton(ic_toc, reader_contents)`, enabled when the book is loaded → Contents sheet;
  - `IconButton(ic_text_format, reader_text_and_theme)` → Text & theme sheet.
- The "Back", "Contents" and "Aa" text buttons are removed.

**10.2.2 Body frame**

- `Box(Modifier.fillMaxSize().padding(scaffoldPadding), contentAlignment = TopCenter)`.
- The chapter list gets `Modifier.widthIn(max = 640.dp).fillMaxWidth()`, `contentPadding = PaddingValues(horizontal = 24.dp)`, and `verticalArrangement = spacedBy(half a line)` (§5.3).
- Everything in I2 holds.

**10.2.3 Item 0: previous link and chapter header**

A Column, top padding 8dp, bottom padding 16dp:

1. **Previous link.** Only if there is a previous chapter: a `TextButton` showing `reader_previous_chapter` (labelLarge, primary), start-aligned → `vm.openChapter(prev.index)`.
2. **Space.** 16dp, or 32dp when there is no previous link.
3. **Eyebrow.** `chapter_of(index + 1, chapterCount)`: `labelMedium`, onSurfaceVariant, `tnum`.
4. **Title.** The chapter title in serif `headlineSmall`, onSurface, `semantics { heading() }`, 4dp under the eyebrow.
   - Omitted when the title is blank.
   - Also omitted when the chapter's first block is a HEADING whose text equals the title. Compare after `trim()`, collapsing whitespace runs to one space, and `lowercase()`. This avoids printing the title twice.
5. **Rule.** 16dp below: a 48dp × 1dp outlineVariant line.

`RestoreEffect` already scrolls to item 0 for a chapter-start restore, so the header shows at the top of a fresh chapter.

**10.2.4 Book text and highlight**

- **Book text.** `ReaderBlock` renders with `bookTextStyle` (§5.3) and the block styles in §5.3. The text passed to `Text` becomes plain: no highlight `SpanStyle`s.
- **Highlights.** Drawn with `Modifier.drawBehind` on the block's `Text`, from its `TextLayoutResult`, in this order:
  1. the `marks.selected` rects in `highlightSelected`;
  2. the `marks.playing` rects in `highlightPlaying`;
  3. the fading rects, in `highlightPlaying` times the fade alpha;
  4. the `marks.spoken` underline (paused): for each line of the range, a 1.5dp-tall bar in `spokenUnderline`, its top at the line's baseline + 2dp, spanning the same x range as a rect without padding.
- **Geometry** is a pure function, `ui/reader/HighlightGeometry.kt`:

```kotlin
/** What highlightRects needs from a text layout; TextLayoutResult in the app, a fake in tests. LTR only (EN/TR). */
interface LineGeometry {
    fun lineForOffset(offset: Int): Int
    fun lineStart(line: Int): Int
    fun lineVisibleEnd(line: Int): Int   // exclusive; trailing whitespace excluded
    fun lineTop(line: Int): Float
    fun lineBottom(line: Int): Float
    fun lineRight(line: Int): Float
    fun x(offset: Int): Float            // caret x before [offset]
}

data class HighlightRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * One rect per line that [range] (inclusive) touches, clipped to the line's visible text, widened by [padX] on
 * each side and inset by [insetY] top and bottom. A line where the clipped span is empty gets no rect.
 */
fun highlightRects(range: IntRange, g: LineGeometry, padX: Float, insetY: Float): List<HighlightRect>
```

- **Rules for `highlightRects`.**
  - For each line `l` from `lineForOffset(range.first)` to `lineForOffset(range.last)`:
    - `s = max(range.first, lineStart(l))`;
    - `e = min(range.last + 1, lineVisibleEnd(l))`;
    - skip the line if `e <= s`.
  - `left = x(s) - padX`.
  - `right = (if (e == lineVisibleEnd(l)) lineRight(l) else x(e)) + padX`.
  - `top = lineTop(l) + insetY`, `bottom = lineBottom(l) - insetY`.
  - An empty range, or one outside the text, gives an empty list.
- **Values.** `padX` = 2dp, `insetY` = 1dp, corner radius 4dp (`drawRoundRect`).
- **Adapter.** `TextLayoutGeometry(result: TextLayoutResult)` maps:
  - `getLineForOffset`, `getLineStart`;
  - `getLineEnd(line, visibleEnd = true)`;
  - `getLineTop`, `getLineBottom`, `getLineRight`;
  - `getHorizontalPosition(offset, usePrimaryDirection = true)`.
- **Timing.** A new playing range draws at full alpha in the same frame its marks arrive, so the highlight never trails the voice.
  - The previous range fades out over 150ms: keep it in `fading` and animate an `Animatable` from 1 to 0.
  - When a block's marks go to `BlockMarks.NONE` because the sentence moved to another block, the same effect fades its last range.
- **Unchanged.** The tap path (`getOffsetForPosition` → `onTap`) and `onLayout` stay as they are.
- **Decorations stay outside the block `Text`.** The LIST_ITEM bullet Text and the QUOTE bar get no highlight.

**10.2.5 Item "next": next chapter or the end**

- **Next chapter exists.** A card: surfaceContainerLow, 16dp corners, full width, 16dp padding, top margin 32dp, bottom margin 48dp (as padding inside the item).
  - Row: a Column (weight 1f) holding `reader_next_chapter` (`labelMedium`, onSurfaceVariant) over the next chapter's title (`titleMedium` serif, `maxLines = 2`; `chapter_number(n)` when blank); then `ic_chevron_right`.
  - Click → `vm.openChapter(next.index)`.
- **Last chapter.** A centred Column, top padding 48dp, bottom padding 64dp:
  - `reader_the_end` in serif `headlineSmall` italic, onSurfaceVariant;
  - a 48dp × 1dp rule;
  - `TextButton(action_back_to_library)` → `onBack`.
- **Empty chapter.** The `"empty"` item shows `reader_empty_chapter` (`bodyLarge`, onSurfaceVariant), with 24dp of vertical padding.

**10.2.6 Return pill**

- **When it shows.** `listen.active && !state.follow`, the same condition as today, through `AnimatedVisibility`:
  - enter: `fadeIn(tween(250, easing = EmphasizedEasing)) + slideInVertically(tween(250)) { it / 2 }`;
  - exit: `fadeOut(tween(150))`.
- **Look.** `Surface(shape = CircleShape, color = inverseSurface, contentColor = inverseOnSurface)`, 40dp tall, `minimumInteractiveComponentSize()`.
  - Shadow 3dp in light palettes, none in dark.
  - Content: `ic_graphic_eq` (18dp) and `reader_return_to_audio` (`labelLarge`), with 16dp horizontal padding.
- **Position.** Bottom centre of the body Box, 16dp above its bottom edge (the dock's top).
- **Click.** `vm.returnToAudio()`, unchanged.

**10.2.7 Loading, errors, Auto-Eco**

- **Loading.** A centred Column: a 32dp `CircularProgressIndicator` (3dp stroke), then, 12dp below, `reader_opening` (`bodyMedium`, onSurfaceVariant).
- **Errors.** `ReaderUiState.error` becomes `ReaderError?`, a sealed type with `BookMissing` and `ChapterUnreadable`. The exception message goes to `Log.w` only.
  - A centred Column, max width 360dp: `ic_info` (32dp, onSurfaceVariant), then the message (`bodyLarge`, centred): `reader_error_book_missing` or `reader_error_chapter`.
  - Then the buttons:
    - for `ChapterUnreadable`, an `OutlinedButton(action_try_again)` → `vm.openChapter(state.chapterIndex)`;
    - for both, a `TextButton(action_back_to_library)` → `onBack`.
- **Auto-Eco.** The `PlaybackEvent.AutoEco` snackbar keeps its trigger. It now shows `autoeco_runway` (cause RUNWAY) or `autoeco_hot` (otherwise), with `actionLabel = autoeco_use_quality` and `SnackbarDuration.Long`. On `SnackbarResult.ActionPerformed` → `vm.useEngine(EngineKind.QUALITY)`.

### 10.3 Dock (`ListenBar`)

- **New signature:**

```kotlin
@Composable
fun ListenBar(
    listen: ListenState,
    engine: EngineKind,
    speed: Float,
    chapterProgress: Float?,      // 0..1 of the audible (or last spoken) segment in the displayed chapter; null: no fill
    onPlayPause: () -> Unit,
    onSkip: (Int) -> Unit,
    onOpenListening: () -> Unit,
    onOpenModels: () -> Unit,
)
```

- **Removed:** `onToggleEngine`, `onSpeed`, `onSleep`, `voice` and `onVoice`, along with `SpeedSheet`, `SleepSheet`, `VoiceList`, `SPEED_STEPS` and `SLEEP_CHOICES` (all replaced by §10.4).
- **Container.** `Surface(color = surfaceContainerLow)`, with a 1dp outlineVariant hairline drawn on its top edge and `windowInsetsPadding(WindowInsets.navigationBars)`.
- **Height.** Fixed: a 2dp progress line, a 48dp status row and an 88dp controls row, so 138dp plus the navigation inset. **The height is identical in every playback and error state** (I2).
- **Progress line.** Drawn with `drawBehind`: the track in outlineVariant, the fill in primary at `chapterProgress` width. `clearAndSetSemantics {}`.
  - The caller computes `chapterProgress` as `(segmentIndex + 1f) / chapter.segments.size` for `listen.current` (or `vm.lastSpoken(chapter)` when not active), only when it is in the displayed chapter. Otherwise null.
- **Status row, normal.** Horizontal padding 12dp, `spacedBy(8.dp)`, centred vertically.
  - **Engine pill.**
    - Icon `ic_spark` (Quality) or `ic_eco` (Eco).
    - Label `engine_quality`, `engine_quality_lowered` (Quality while `listen.degraded`), or `engine_eco`.
    - Colours: Quality uses secondaryContainer/onSecondaryContainer; Eco uses tertiaryContainer/onTertiaryContainer.
    - Description `cd_engine(label)`, or `cd_engine_lowered` when lowered.
    - Click → `onOpenListening`, with `onClickLabel = listening_title`.
  - **Speed pill.**
    - Icon `ic_tune`, label `String.format(Locale.ROOT, "%.1f×", speed)`.
    - Colours: surfaceContainerHigh/onSurface.
    - Description `cd_speed(label)`. Click → `onOpenListening`.
  - `Spacer(Modifier.weight(1f))`.
  - **Sleep pill.**
    - Icon `ic_bedtime`.
    - Label `dock_sleep`; `dock_sleep_at(time)` while `sleepAtMillis != null`; `dock_sleep_chapter_end` for end of chapter.
    - Colours: primaryContainer/onPrimaryContainer while set; otherwise surfaceContainerHigh/onSurface.
    - Description `cd_sleep_off`, or `cd_sleep_on(label)`. Click → `onOpenListening`.
- **Status row, error.** It replaces the normal row under the same conditions as today:
  - `listen.status == ERROR` → `playbackErrorMessage(listen.error)`;
  - otherwise, when `listen.error != null` → `engine_switch_failed(message)`, where the argument is the resolved `playbackErrorMessage` text.
  - Content: `ic_info` (18dp, error colour), then the message (`labelMedium`, onSurface, `maxLines = 2`, weight 1f).
  - When the error is `NO_MODEL`, it ends with `TextButton(action_get_voices)` → `onOpenModels`.
  - `ListenState.error` is still the `PlaybackError` name (a `String?`). Map it back with `PlaybackError.entries.firstOrNull { it.name == error }`. Do not change `ListenState`.
- **`playbackErrorMessage`.** In `ui/reader/PlaybackErrorText.kt`: `@StringRes fun playbackErrorMessage(error: PlaybackError?): Int`, an exhaustive `when`:
  - NO_MODEL → `error_no_model`
  - MODEL_LOAD_FAILED → `error_model_load`
  - LOW_MEMORY → `error_low_memory`
  - SYNTHESIS_FAILED → `error_synthesis`
  - AUDIO_OUTPUT_FAILED → `error_audio_output`
  - null → `error_unknown`
- **Controls row.** `Row(horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally))`, centred vertically.
  - **Previous.** A 56dp `IconButton` with `ic_skip_previous` (28dp), `cd_previous_sentence`, `enabled = listen.engaged` (unchanged) → `onSkip(-1)`.
  - **Play.**
    - A 72dp Box holding a 64dp circular `FilledIconButton` (primary/onPrimary) with `ic_pause` while `listen.active`, else `ic_play` (36dp).
    - Description `cd_pause` or `cd_play`. While PREPARING or BUFFERING, also `stateDescription = state_preparing_audio`.
    - While PREPARING or BUFFERING, a 72dp `CircularProgressIndicator` (3dp stroke, primary) is drawn around the button. It replaces the old 24dp spinner at the right.
    - Click → `onPlayPause` (still `vm.onPlayPause(probe.read())` at the call site).
  - **Next.** A 56dp `IconButton`, `ic_skip_next`, `cd_next_sentence`, `enabled = listen.engaged` → `onSkip(+1)`.
  - **Haptics.** Each of the three calls `LocalView.current.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)` before its callback.

### 10.4 Listening sheet

- **Sheets.** `ReaderSheet` becomes `{ Contents, Text, Listening }`.
- **Container.** `ModalBottomSheet(sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = surfaceContainerLow)`.
- **Body.** A vertically scrolling Column with 24dp horizontal padding and 24dp bottom padding plus the navigation inset.
- **Staying open.** The sheet stays open after a choice, so several settings can be changed in one visit. It closes by swipe, scrim or back.

1. **Title.** `listening_title`: serif `titleLarge`, `heading()`.
2. **Voice engine.**
   - `SectionTitle(listening_engine)`.
   - `SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth())` with two `SegmentedButton`s:
     - `ic_spark` + `engine_quality`, `selected = engine == QUALITY`;
     - `ic_eco` + `engine_eco`, `selected = engine == ECO`.
     - Each `onClick = { vm.useEngine(kind) }`. The icon slot shows the engine icon instead of the default check mark.
   - Below it, 8dp down (`bodyMedium`, onSurfaceVariant): `listening_lowered_help` when Quality is selected and `listen.degraded`; otherwise `listening_quality_help` or `listening_eco_help`.
3. **Voice.** Only when `voice != null && voice.count > 1`.
   - `SectionTitle(listening_voice)`.
   - With 12 or fewer voices: a `FlowRow(horizontalArrangement = spacedBy(8.dp), verticalArrangement = spacedBy(8.dp))` of `FilterChip(selected = id == current, label = voice_number(id))` → `vm.setVoice(id)`.
   - With more than 12 (some Piper voices have hundreds): `Stepper(label = voice_number(current), …)`.
     - Minus and plus call `vm.setVoice(current ∓ 1)`, clamped to `0 until count`.
     - Descriptions: `cd_previous_voice`, `cd_next_voice`.
4. **Speed.**
   - A Row: `SectionTitle(listening_speed)`, then, at the end, the value `"%.1f×"` (`Locale.ROOT`, `labelLarge`, `tnum`).
   - `Slider(value = draft, onValueChange = { draft = it }, valueRange = 0.8f..1.5f, steps = 6, onValueChangeFinished = { commit })`. These are the same eight speeds as the old `SPEED_STEPS`: 0.8, 0.9 … 1.5.
   - `draft` is local state, keyed to `speed`.
   - Commit: `val v = (draft * 10).roundToInt() / 10f; if (abs(v - speed) > 0.001f) vm.setSpeed(v)`. Only the commit restarts the sentence (I3).
   - Under the slider: `0.8×` at the start and `1.5×` at the end (`labelSmall`, onSurfaceVariant).
   - The Slider's `stateDescription` is the value label.
5. **Sleep timer.**
   - `SectionTitle(listening_sleep)`.
   - A `FlowRow` of `FilterChip`s: `sleep_off` (null), `sleep_minutes` for 5, 15, 30, 45 and 60 (`pluralStringResource`, `SleepTimer.Minutes(n)`), and `sleep_end_of_chapter` (`SleepTimer.EndOfChapter`).
   - `selected = listen.sleepTimer == timer` → `vm.setSleepTimer(timer)`.
   - While `sleepAtMillis != null`, `sleep_stops_at(time)` (`bodyMedium`, onSurfaceVariant) appears under the chips.

### 10.5 Text & theme sheet

The sheet container is the same as §10.4. Its title is `reader_text_and_theme`.

1. **Theme.**
   - `SectionTitle(theme_title)`.
   - `ThemeSwatches(selected = settings.readerTheme, onSelect = vm::setReaderTheme)`: a `Row(Modifier.selectableGroup().horizontalScroll(…), spacedBy(12.dp))`.
   - Each swatch is a 64dp-wide Column with `Modifier.selectable(selected, role = Role.RadioButton, onClick)`:
     - a 48dp circle filled with that palette's surface, with a 1dp outline. AUTO is drawn as two halves: Paper on the start side, Night on the end side.
     - "Aa" in Literata 18sp in that palette's onSurface, on every swatch except AUTO. "Aa" is a visual sample, so it is the one literal allowed here.
     - When selected, the ring becomes 2dp primary and an `ic_check` badge (16dp, primary on surface) sits at the top end.
     - Under the circle, the label (`labelMedium`): `theme_auto`, `theme_paper`, `theme_sepia`, `theme_night` or `theme_black`.
2. **Text size.** `Stepper(text_size, value = percent_value(round(fontScale * 100)), onMinus = { vm.setFontScale(-0.1f) }, onPlus = { vm.setFontScale(+0.1f) }, cd_text_smaller, cd_text_larger)`, enabled while within 0.7–2.0.
3. **Line spacing.** `Stepper(line_spacing, String.format(Locale.ROOT, "%.1f", lineHeight), vm.setLineHeight(∓0.1f), cd_spacing_less, cd_spacing_more)`, enabled while within 1.0–2.2.

Changes apply live, as today.

### 10.6 Contents sheet

- The sheet container is the same as §10.4. Its title is `reader_contents`.
- `LazyColumn(state = rememberLazyListState(initialFirstVisibleItemIndex = max(0, state.chapterIndex - 2)))`.
- One `ListItem` per chapter:
  - **Leading:** the chapter number `i + 1` (`labelLarge`, `tnum`, onSurfaceVariant, `width(32.dp)`).
  - **Headline:** the title, or `chapter_number(i + 1)`, in `bodyLarge`, `maxLines = 2`. The current chapter uses primary colour and `FontWeight.Medium`, plus `stateDescription = contents_current`.
  - **Trailing:** while `listen.engaged && listen.current?.chapterIndex == i`, `ic_graphic_eq` (20dp, primary) with `contents_playing` as its description.
  - **Click:** close the sheet, then `vm.openChapter(i)`.

### 10.7 Settings

```
┌────────────────────────────────────────┐
│ ←  Settings                            │
│ Reading                                │
│ ┌────────────────────────────────────┐ │
│ │ Reader theme                       │ │
│ │ (◐) (Aa) (Aa) (Aa) (Aa)            │ │
│ │ Text size            (−) 100% (+)  │ │
│ │ Line spacing         (−) 1.5  (+)  │ │
│ │ Follow the voice              [on] │ │
│ └────────────────────────────────────┘ │
│ Listening                              │
│ ┌────────────────────────────────────┐ │
│ │ Default voice engine               │ │
│ │ [ ✦ Quality |  ❀ Eco ]             │ │
│ │ Switch to Eco when hot        [on] │ │
│ │ Save battery by lowering…    [off] │ │
│ │ Pause between sentences      1.00× │ │
│ │ ──────●────────                    │ │
│ └────────────────────────────────────┘ │
│ Voices                                 │
│ ┌────────────────────────────────────┐ │
│ │ Quality · English    model name    │ │
│ │ Eco · Türkçe       model (Voice 3) │ │
│ │ Manage voice packages            › │ │
│ └────────────────────────────────────┘ │
│ About                                  │
│ ┌────────────────────────────────────┐ │
│ │ Playback stops with the screen off›│ │
│ │ Licenses                         › │ │
│ │ Version 1.0.0                      │ │
│ └────────────────────────────────────┘ │
└────────────────────────────────────────┘
```

- **Frame.**
  - A pinned `TopAppBar`: back icon, `settings_title` (serif `titleLarge`).
  - The body is a vertically scrolling Column: horizontal screen margin, bottom padding 24dp plus the navigation inset.
  - Each group is a `SectionTitle` followed by a `SettingsGroup`.
  - Group titles, in order: `settings_reading`, `settings_listening`, `settings_voices`, `settings_about`.
- **Reading.**
  - Theme row: `settings_reader_theme` (`bodyLarge`), then `theme_auto_help` (`bodyMedium`, onSurfaceVariant), then `ThemeSwatches` → `vm.setReaderTheme`.
  - Text size and line spacing: the `Stepper`s, with the existing `SettingsViewModel` setters and clamps.
  - Follow the voice: a switch row with `settings_follow` and `settings_follow_help`.
- **Listening.**
  - Default engine: `settings_default_engine` and `settings_default_engine_help`, then the segmented Quality/Eco row → `vm.setEngine(kind)`. It replaces the FilterChips.
  - Two switch rows: `settings_auto_eco` with `settings_auto_eco_help`, and `settings_save_battery` with `settings_save_battery_help`.
  - Pause: `settings_pause` with the value `"%.2f×"` (`Locale.ROOT`) at the end, then the existing Slider. Its range, steps and calls are unchanged.
- **Voices.**
  - One row per voice slot, as today:
    - headline: `settings_voice_slot(engineName, languageName)`;
    - supporting: the model name, `settings_no_voice`, or `settings_play_once(name)`;
    - trailing: an `AssistChip(voice_number(id))` when the model has more than one voice.
    - Clickable when there is more than one candidate.
  - Dialog titles: `settings_pick_model` and `settings_pick_speaker`.
  - Dialog rows use `Modifier.selectable(selected, role = Role.RadioButton)` with `RadioButton(onClick = null)`. The close button is `action_close`.
  - Last row: `settings_manage_voices` with `settings_manage_voices_help` and a trailing `ic_chevron_right` → `onModels` (new callback).
- **About.**
  - Battery row: `settings_battery_help` with `settings_battery_help_sub` and a chevron. It opens an `AlertDialog`:
    - title `settings_battery_dialog_title`;
    - a scrolling body: `settings_battery_intro`, then five bullet rows (`settings_battery_xiaomi`, `_samsung`, `_huawei`, `_oneplus`, `_other`) with a hanging indent, then `settings_battery_more`;
    - button `action_ok`.
  - Licenses row: `settings_licenses` with `settings_licenses_help` and a chevron → `onLicenses`.
  - Version row: `settings_version(BuildConfig.VERSION_NAME)` with `settings_offline`. Not clickable.
- **Switch rows.** `Modifier.toggleable(value, role = Role.Switch, onValueChange)` on the row, with `Switch(checked, onCheckedChange = null)`.
- **Names.** Engine names come from `engine_quality` and `engine_eco`; language names from `language_en` and `language_tr`. Never from `enum.name`.

### 10.8 Voices (Models screen)

- **Frame.**
  - A pinned `TopAppBar`: back, `voices_title`.
  - `LazyColumn`: horizontal margin, 8dp gaps, bottom padding 96dp.
  - FAB `voices_add` (`ic_add`) → the Add voice sheet. While importing it reads `voices_adding` with a progress icon and does nothing on tap.
- **List order.**
  1. While importing: a full-width `LinearProgressIndicator`.
  2. With no models: `voices_empty` (serif `titleMedium`), 16dp above the intro card.
  3. **Intro card** (surfaceContainerLow):
     - Title `voices_intro_title`.
     - Three steps, each a 24dp primaryContainer circle with its number (`labelMedium`, `tnum`) next to the text (`bodyMedium`): `voices_step_1`, `voices_step_2`, `voices_step_3`.
     - Then `TextButton(ic_open_in_new + voices_open_download)`. It keeps today's `ACTION_VIEW` intent to `MODELS_URL`. On `ActivityNotFoundException` it shows the `voices_no_browser` snackbar.
     - The card is expanded when no models are installed. Otherwise it is collapsed to one row (`voices_intro_title` with `ic_expand_more`) that toggles open; the state is kept with `rememberSaveable`.
  4. **Groups,** Quality first, then Eco, each only if it has models:
     - `SectionTitle(voices_group_quality | voices_group_eco)`, then a `SettingsGroup` of model rows.
     - **Model row.** 16dp padding.
       - Column (weight 1f):
         - `displayName` (`titleSmall` serif);
         - the meta line (`bodySmall`, onSurfaceVariant): the language tags (`it.tag.uppercase()`, space-separated) + `" · "` + `formatMb(sizeBytes)`, plus `" · " + voices_speakers(voiceCount)` when `voiceCount > 1`;
         - `licenseName` (`labelSmall`, onSurfaceVariant).
       - Trailing: `IconButton(ic_delete, cd_remove_voice(displayName))` → `ConfirmRemoveDialog`:
         - title `dialog_remove_title(displayName)`;
         - body `voices_remove_body(formatMb(sizeBytes))`;
         - confirm `vm.delete(model)`, unchanged: it still releases a resident engine first.
  5. **Debug only** (`BuildConfig.DEBUG`): a card titled `voices_debug_title` with an expand toggle, collapsed by default, holding the unchanged `VoiceTestPanel`.
- **Add voice sheet.** A `ModalBottomSheet` titled `voices_add`, with two `ListItem`s:
  - `ic_file` with `voices_add_file` and `voices_add_file_help` → close the sheet, then `filePicker.launch(…)` with today's MIME types;
  - `ic_folder` with `voices_add_folder` and `voices_add_folder_help` → close the sheet, then `folderPicker.launch(null)`.
- **Licence dialog after import** (unchanged trigger):
  - title `voices_licence_title(modelName)`;
  - the licence text as is (English, D12) in a scrolling column, max 400dp tall;
  - button `action_ok` → `vm.licenseShown()`.
- **Rejection.** A snackbar: `voices_not_added(rejectionText(reason))`, where `ui/models/RejectionText.kt` has `@StringRes fun rejectionText(r: Rejection): Int` plus format arguments: the file names joined with `", "`, or the id for `AlreadyInstalled`.
  - The mapping:
    - `MissingFiles` → `reject_missing_files`
    - `EmptyFiles` → `reject_empty_files`
    - `MultipleOnnx` → `reject_multiple_onnx`
    - `UnknownLanguage` → `reject_unknown_language`
    - `Unrecognized` → `reject_unrecognized`
    - `CannotOpen` → `reject_cannot_open`
    - `NotAnArchive` → `reject_not_archive`
    - `Unreadable` → `reject_unreadable`
    - `AlreadyInstalled` → `reject_already_installed`
    - `CannotMove` → `reject_cannot_move`

### 10.9 Licenses

- **Frame.**
  - A pinned `TopAppBar`: back, `licenses_title`.
  - Content in a `LazyColumn` with a max width of 640dp, centred, with 16dp padding.
  - Everything inside the existing `SelectionContainer`.
- **Header item.** A surfaceContainerLow card, 16dp padding:
  - `app_name` (serif `headlineSmall`);
  - `settings_version(…)` (`bodySmall`);
  - `licenses_intro` (`bodyMedium`);
  - `licenses_english_note` (`bodySmall`, onSurfaceVariant).
- **Lines from `licenses.md`.** The same parser rules as today, restyled:
  - `# ` → serif `titleLarge`, top padding 24dp, `heading()`;
  - `## ` → serif `titleMedium`, top padding 16dp, `heading()`;
  - `- ` → a Row of a 16dp-wide `•` (onSurfaceVariant) and the text (`bodyMedium`), with a hanging indent and 6dp bottom padding;
  - anything else → `bodyMedium`, 8dp bottom padding.
- **No changes needed for the new section.** The `# Fonts` section is written for this parser: one paragraph per line and no dash rules.

## 11. Edge cases

| Case | Expected |
|---|---|
| Long book or chapter titles | Cards: 2 lines and an ellipsis. Top bar: 1 line. Reader header: wraps fully. Contents rows: 2 lines. |
| No author | The generated cover shows the title only; the card has no author line; the description uses `cd_book`. |
| Blank chapter title | `chapter_number(n)` wherever a chapter title would show; no header title. |
| First block repeats the chapter title | The header's title line is omitted (§10.2.3). |
| One-chapter book | "Chapter 1 of 1", no previous link, then "The end". |
| Empty chapter | The `"empty"` item; the next or end item still follows. |
| Hundreds of speakers in one voice | The Listening sheet uses the stepper, not chips. |
| No voice for the book's language | The dock shows `error_no_model` with Get voices, as an error row of the same height. |
| Removing the book that is in the player | Behaviour is unchanged from today; this pass only adds the confirmation. Check it on a device (N9). If it misbehaves, report it; do not fix it in this pass. |
| Theme, text size or spacing change during playback | Recomposition and reflow only. FollowEffect keeps following; playback does not restart. |
| System dark mode changes while reading in Auto | The palette switches and the status-bar icons follow (N5). |
| Font scale 200% | Pills ellipsize at one line. The dock's row heights stay fixed in dp. Cards and settings text wrap. Nothing overlaps (N6). |
| Turkish book in an English UI (and the reverse) | Book text, cover text and hyphenation follow the book's language; all chrome follows the UI language. |
| An import already running | The FAB shows progress and ignores taps (as the buttons were disabled before). |
| No browser installed | `voices_no_browser` snackbar. |
| RTL | Out of scope (EN/TR). Still use start/end in modifiers, and `autoMirrored` on back and chevron. |

## 12. Changes outside `ui/` (the complete list)

### 12.1 Settings: reader theme

- In `SettingsRepository.kt`, next to `GovernorMode`: `enum class ReaderTheme { AUTO, PAPER, SEPIA, NIGHT, BLACK }`.
- `Settings` gains `val readerTheme: ReaderTheme = ReaderTheme.AUTO`, stored under `stringPreferencesKey("reader_theme")` as the enum `name`.
- Reading: `runCatching { ReaderTheme.valueOf(it) }.getOrDefault(ReaderTheme.AUTO)`. A missing key gives AUTO.
- No other field or key changes.

### 12.2 Importer: typed rejections (D11)

- `Rejection` (in `ModelManifest.kt`) gains `data object CannotOpen`, `data object NotAnArchive`, `data object Unreadable`, `data class AlreadyInstalled(val id: String)` and `data object CannotMove`.
- `Rejection.message()` is deleted; the UI's `rejectionText` replaces it.
- `ModelImportResult.Rejected(val message: String)` becomes `Rejected(val reason: Rejection)`.
- `ModelImporter` maps:
  - `openInputStream` returns null → `CannotOpen`;
  - `UnsupportedArchiveException` → `NotAnArchive` (catch it before `IOException` in `withStaging`);
  - any other `IOException` → `Unreadable`, after `Log.w` of its message. This includes "Archive entry escapes the destination", which is still rejected.
  - `ManifestResult.Rejected(r)` → `r.reason`;
  - the target exists → `AlreadyInstalled(id)`;
  - the rename fails → `CannotMove`.
- Nothing else in the importer changes. `ModelManifestTest` compares `reason`, so it keeps passing.
- `ImportResult.Failed(reason: String)` (EPUB) is not changed. The UI wraps the parser's English reason in `library_import_failed`.
- Licence texts and licence names stored at import ("Unknown (no MODEL_CARD)", the no-model-card notice) are model data and stay English (D12).

### 12.3 ViewModels and screen signatures (presentation)

- **ReaderViewModel.**
  - `ReaderUiState.error: ReaderError?`.
  - `fun useEngine(kind: EngineKind) { if ((listen.value.engine ?: settings.value.engine) != kind) controller.switchEngine(kind) }`, which replaces `toggleEngine()`.
  - `fun setReaderTheme(theme: ReaderTheme)` through `updateSettings`.
- **LibraryViewModel.**
  - `LibraryItem` gains `started: Boolean`.
  - `LibraryUiState` gets `message: LibraryMessage?`, `continueItem: ContinueItem?` and `hasVoices: Boolean`.
  - The constructor gains the `PlaybackController` and the installed-models flow.
- **ModelsViewModel.** `message: Rejection?` in place of the string.
- **SettingsViewModel.** `fun setReaderTheme(theme: ReaderTheme)`.
- **Signatures.**
  - `SettingsScreen(container, onBack, onLicenses, onModels)`;
  - `ReaderScreen(container, bookId, onBack, onOpenModels)`.
  - `MainActivity` passes `{ navigator.push(Route.Models) }` for both.

### 12.4 Manifest and assets

- `AndroidManifest.xml`, `<application>`: add `android:icon`, `android:roundIcon` and `android:localeConfig`. Nothing else.
- `licenses.md`: add the Material Icons line (§7.5). The `# Fonts` section is already there.

## 13. Tests

All are JVM unit tests in `:app` (`app/src/test/java/app/dinle/…`). Write each one before the code it covers.

1. **`ui/theme/PaletteContrastTest`.**
   - For each palette, every pair in §4.5 meets its floor. Compute the ratio from `Color.luminance()`.
   - No palette's primary, secondary or tertiary equals M3 baseline purple: `#6750A4`, `#D0BCFF`, `#625B71`, `#CCC2DC`, `#7D5260`, `#EFB8C8`.
2. **`ui/theme/ReaderThemeTest`.** The `resolve()` table in §4.6, for both values of `systemDark`.
3. **`ui/reader/HighlightGeometryTest`.** Use a fake `LineGeometry`: three lines of 10 characters, each 10px wide, 30px tall. Cover:
   - a range inside one line;
   - a range across three lines (first rect starts at `x(s)`, middle rect is the full line, last ends at `x(e)`);
   - a range ending exactly at a line's visible end (no empty rect on the next line);
   - an empty range;
   - `padX`/`insetY` applied.
4. **`ui/reader/PlaybackErrorTextTest`.** `PlaybackError.entries` map to distinct, non-zero ids, and `null` maps to `error_unknown`.
5. **`ui/common/CoverClothTest`.** Values pinned so a cover's colour never changes between releases:
   - `("Kürk Mantolu Madonna", "Sabahattin Ali")` → 6;
   - `("Pride and Prejudice", "Jane Austen")` → 5;
   - `("  PRIDE AND PREJUDICE ", "Jane Austen")` → 5;
   - the decomposed `("Kürk Mantolu Madonna", "Sabahattin Ali")` → 6;
   - any input → a value in `0..7`.
6. **`ui/models/RejectionTextTest`.** Every `Rejection` case maps to a distinct string id.
7. **`data/SettingsRepositoryTest`** (extend the existing test):
   - `readerTheme` round-trips;
   - a missing key gives AUTO;
   - an unknown stored value (`"SPACE"`) gives AUTO.
8. **`StringResourcesTest`.** Read `src/main/res/values/strings.xml` and `src/main/res/values-tr/strings.xml` with `javax.xml.parsers` (the working directory of `:app` unit tests is `app/`). Assert:
   - the translatable keys of `<string>` and `<plurals>` match exactly;
   - each key's set of `%n$x` placeholders matches between languages;
   - no value contains `...`;
   - `values-tr` has no key that `values` marks `translatable="false"`.

## 14. Verification

### 14.1 Commands (all must pass; put the output summary in the report)

```bash
./gradlew :core:test
```

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

```bash
./gradlew :app:assembleRelease
```

```bash
$ANDROID_HOME/build-tools/36.1.0/zipalign -c -P 16 -v 4 app/build/outputs/apk/release/app-release-unsigned.apk
```

```bash
$ANDROID_HOME/build-tools/36.1.0/aapt2 dump badging app/build/outputs/apk/release/app-release-unsigned.apk | grep -E "uses-permission|application-icon|application-label"
```

Expected: an `application-icon` line, and no `INTERNET` or `ACCESS_NETWORK_STATE` permission.

```bash
$ANDROID_HOME/build-tools/36.1.0/aapt2 dump resources app/build/outputs/apk/release/app-release-unsigned.apk | grep -E "font/literata|media3_notification_small_icon"
```

Expected: four `font/literata_*` entries and the alias from §7.4. Today the fonts are absent from the release APK, because resource shrinking drops them until `Type.kt` references them.

```bash
grep -rnE 'Text\("[^"]*[A-Za-z]' app/src/main/java/app/dinle/ui | grep -v VoiceTestPanel
```

Expected: only the `"Aa"` swatch sample.

```bash
grep -rnE 'contentDescription = "|FontWeight.Bold' app/src/main/java/app/dinle/ui
```

Expected: no output.

Lint has 0 errors. `MissingTranslation`, `StringFormatMatches` and `ExtraTranslation` must not appear. The four `UnusedResources` warnings for the fonts disappear once `Type.kt` uses them.

### 14.2 NEEDS-DEVICE

| # | Check | Steps |
|---|---|---|
| N1 | Launcher icon and themed icon | Install the debug APK. Look at the icon on a circle-mask launcher (Pixel) and, if available, a squircle one (Samsung). Android 13+: turn on Wallpaper & style › Themed icons; the icon should be the book glyph, tinted. |
| N2 | Notification small icon | Start playback, pull down the shade, and look at the status bar: the book glyph, not a play-in-circle. |
| N3 | Splash | `adb shell am force-stop app.dinle`, then launch on API 31+ in light mode and in dark mode. The background is `#FAF6EF` or `#16130F`, with no black or white flash. |
| N4 | Every reader theme during playback | For each of Auto, Paper, Sepia, Night and Black: play, and check that the highlight is visible, the paused underline is visible, and the status-bar and navigation-bar icons are legible. |
| N5 | Auto follows the system | With the reader open in Auto, switch system dark mode from Quick Settings. The palette and bar icons switch, and playback is not interrupted. |
| N6 | 200% font scale | Settings › Display › Font size to the maximum (and Display size to large). Check Library, Reader, the dock, both sheets, Settings and Voices: nothing overlaps or clips. |
| N7 | Turkish UI | Settings › System › Languages › App languages › Dinle › Türkçe (Android 13+). Walk every screen and dialog; no English remains outside the debug panel and the licence texts. |
| N8 | Turkish shaping | Open a Turkish EPUB: "fi", "fl" and "İ/ı" render with a dotted i where the text has one (no fi ligature). Open an English EPUB: "fi" is ligated. Check that no character falls back to another font: compare curly quotes, « », — and … against the surrounding text. |
| N9 | Regression: follow and restore | Play; drag away (the pill appears); tap Return to audio (it follows again). Force-stop, reopen the book: the saved sentence is 48dp below the top. Let a chapter end: the next one follows. Remove the playing book (confirm) and note what happens. |
| N10 | Highlight motion | Listen through about 20 sentences, including a block boundary: no flicker, the new sentence appears at once, the old one fades. Skip back and forward quickly: the highlight lands on the audible sentence. |
| N11 | OEM battery text (optional) | On a Xiaomi or Samsung phone set to Turkish, compare the menu path in the battery help dialog with the real settings labels. Report mismatches; don't guess fixes. |
| N12 | TalkBack | With TalkBack on: the dock (pills, skip, play with "Preparing audio"), the segmented engine buttons, the swatches (radio semantics), the steppers, the book card and its menu, and the remove dialogs. Every control has a spoken name and role. |
| N13 | Memory and wake locks unchanged | While playing: `adb shell dumpsys meminfo app.dinle` (compare with before) and `adb shell dumpsys power \| grep -i dinle` (only while PLAYING, BUFFERING or PREPARING). |

## 15. Work order and files

1. **Foundation.** `ui/theme/*` (§9.1), the window themes (§9.2), the icons (§7), `drawables.xml`, `locales_config.xml`, the manifest attributes. Build.
2. **Strings.** Both `strings.xml` files (Appendix A), `StringResourcesTest`, the typed errors (`ReaderError`, `LibraryMessage`, `Rejection`), `PlaybackErrorText` and `RejectionText`, with their tests.
3. **Shared composables.** `ui/common/*` (§9.3), with `CoverClothTest`.
4. **Library** (§10.1).
5. **Reader.**
   - Theme wrap and system bars (§4.6).
   - Top bar, header, next/end, highlight geometry with its test, return pill, loading/error (§10.2).
6. **Dock and the Listening sheet** (§10.3, §10.4). Then the Text & theme and Contents sheets (§10.5, §10.6).
7. **Settings** (§10.7), **Voices** (§10.8), **Licenses** (§10.9).
8. **Verification.** `licenses.md` icon line, the §14.1 commands, the report.

New files:

- `ui/theme/`: `Color.kt`, `ReaderColors.kt`, `Type.kt`, `Shape.kt`, `Motion.kt`.
- `ui/common/`: the nine files in §9.3.
- `ui/reader/`: `HighlightGeometry.kt`, `PlaybackErrorText.kt`, `ListeningSheet.kt`, `TextThemeSheet.kt`, `ContentsSheet.kt`, `ReaderError.kt`.
- `ui/library/`: `ContinueCard.kt`, `BookCard.kt`.
- `ui/models/`: `RejectionText.kt`, `AddVoiceSheet.kt`.
- `res/drawable/`: 3 launcher layers, `ic_stat_dinle`, and the 25 icons in §7.5.
- `res/mipmap-anydpi/`: `ic_launcher.xml`, `ic_launcher_round.xml`.
- `res/values/`: `drawables.xml`, `colors.xml`. `res/values-night/colors.xml`.
- The four theme files (§9.2).
- `res/values-tr/strings.xml`, `res/xml/locales_config.xml`.
- Tests: §13.

Changed files:

- `ui/theme/Theme.kt`.
- Every screen and ViewModel under `ui/`.
- `MainActivity.kt` (theme call, two callbacks).
- `data/SettingsRepository.kt` (§12.1).
- `importer/ModelManifest.kt`, `importer/ModelImporter.kt` (§12.2).
- `AndroidManifest.xml` (§12.4).
- `res/values/strings.xml`, `res/values/themes.xml`.
- `assets/licenses.md` (icon line).
- `test/.../SettingsRepositoryTest.kt`.

## 16. API checklist (check each with Context7 before its first use)

| API | What to confirm |
|---|---|
| `androidx.compose.ui.text.font.Font(resId, weight, style)`, `FontFamily(...)` | Signature; that resource fonts load synchronously. |
| `TextStyle(lineBreak, hyphens, localeList, fontFeatureSettings)`, `LineBreak.Paragraph` / `.Heading`, `Hyphens.Auto`, `LocaleList(String)` | Parameter names in the Compose UI version from the BOM. |
| `BasicText(autoSize = TextAutoSize.StepBased(minFontSize, maxFontSize, stepSize))` | Availability and parameter names in foundation. |
| `lightColorScheme` / `darkColorScheme` | The full parameter list in material3 1.5.0, including any `*Fixed` roles (§4.2). |
| `SingleChoiceSegmentedButtonRow`, `SegmentedButton(selected, onClick, shape = SegmentedButtonDefaults.itemShape(index, count), icon = …)` | Whether it needs an opt-in in 1.5.0; how to replace the check icon. |
| `ModalBottomSheet`, `rememberModalBottomSheetState(skipPartiallyExpanded = true)` | Signature; inset handling. |
| `LargeTopAppBar`, `TopAppBarDefaults.exitUntilCollapsedScrollBehavior()`, `TopAppBar` | Parameters. Use a Column in the title slot for the reader subtitle. |
| `ExtendedFloatingActionButton(text, icon, onClick, expanded)`, `FilledIconButton`, `FilledTonalIconButton`, `FilterChip`, `AssistChip`, `Slider(steps, onValueChangeFinished)`, `Switch`, `AlertDialog`, `SnackbarHostState.showSnackbar(message, actionLabel, duration)` | Signatures. |
| `FlowRow` | Whether it is stable (no opt-in) in this foundation version. |
| `Modifier.selectable(…, role)`, `Modifier.toggleable(…, role)`, `Modifier.selectableGroup()`, `semantics { heading(); stateDescription = … }`, `Modifier.minimumInteractiveComponentSize()` | Parameters. |
| `TextLayoutResult`: `getLineForOffset`, `getLineStart`, `getLineEnd(line, visibleEnd)`, `getLineTop`, `getLineBottom`, `getLineRight`, `getLineBaseline`, `getHorizontalPosition(offset, usePrimaryDirection)` | Signatures (§10.2.4). |
| `androidx.core.view.WindowCompat.getInsetsController(window, view)`, `isAppearanceLightStatusBars`, `isAppearanceLightNavigationBars` | Usage with `enableEdgeToEdge()`. |
| `pluralStringResource(id, count, vararg args)` | Signature. |
| `AnimatedVisibility`, `Animatable`, `tween` | Signatures. |

## Appendix A. Strings (EN → `values/strings.xml`, TR → `values-tr/strings.xml`)

Values are shown exactly as they go into the XML: apostrophes already escaped as `\'`, and `&` as `&amp;`. Copy them as they are. A key marked **NT** is `translatable="false"` and lives only in `values/`. A key marked **NF** gets `formatted="false"`.

### A.1 Common

| Key | EN | TR |
|---|---|---|
| `app_name` NT | `Dinle` | — |
| `action_back` | `Back` | `Geri` |
| `action_close` | `Close` | `Kapat` |
| `action_cancel` | `Cancel` | `Vazgeç` |
| `action_ok` | `OK` | `Tamam` |
| `action_remove` | `Remove` | `Kaldır` |
| `action_try_again` | `Try again` | `Tekrar dene` |
| `action_get_voices` | `Get voices` | `Ses ekle` |
| `action_back_to_library` | `Back to library` | `Kitaplığa dön` |
| `cd_settings` | `Settings` | `Ayarlar` |
| `cd_voices` | `Voices` | `Sesler` |
| `language_en` NT | `English` | — |
| `language_tr` NT | `Türkçe` | — |
| `percent_value` | `%1$d%%` | `%%%1$d` |
| `chapter_of` | `Chapter %1$d of %2$d` | `Bölüm %1$d / %2$d` |
| `chapter_number` | `Chapter %1$d` | `Bölüm %1$d` |
| `dialog_remove_title` | `Remove “%1$s”?` | `“%1$s” kaldırılsın mı?` |
| `engine_quality` | `Quality` | `Kalite` |
| `engine_eco` | `Eco` | `Eko` |
| `engine_quality_lowered` | `Quality ↓` | `Kalite ↓` |
| `voice_number` | `Voice %1$d` | `Ses %1$d` |

### A.2 Library

| Key | EN | TR |
|---|---|---|
| `library_title` | `Library` | `Kitaplık` |
| `library_add_book` | `Add book` | `Kitap ekle` |
| `library_adding` | `Adding…` | `Ekleniyor…` |
| `library_continue` | `Continue` | `Kaldığınız yer` |
| `library_now_listening` | `Now listening` | `Şu an dinleniyor` |
| `library_paused` | `Paused` | `Duraklatıldı` |
| `library_new` | `New` | `Yeni` |
| `library_read_percent` | `%1$d%% read` | `%%%1$d okundu` |
| `cd_book` | `%1$s. %2$s` | `%1$s. %2$s` |
| `cd_book_with_author` | `%1$s by %2$s. %3$s` | `%1$s, %2$s. %3$s` |
| `cd_book_options` | `Options for %1$s` | `%1$s için seçenekler` |
| `library_book_language` | `Book language` | `Kitabın dili` |
| `library_remove_book` | `Remove from library` | `Kitaplıktan kaldır` |
| `library_remove_body` | `The book and your place in it are removed from this phone. Your voices stay installed.` | `Kitap ve kaldığınız yer bu telefondan silinir. Yüklü sesleriniz silinmez.` |
| `library_empty_title` | `Your shelf is empty` | `Rafınız boş` |
| `library_empty_body` | `Add an EPUB from your phone to start reading and listening.` | `Okumaya ve dinlemeye başlamak için telefonunuzdan bir EPUB ekleyin.` |
| `library_no_voices_title` | `No voices yet` | `Henüz ses yok` |
| `library_no_voices_body` | `You can read now. To listen, add a voice package.` | `Şimdi okuyabilirsiniz. Dinlemek için bir ses paketi ekleyin.` |
| `library_duplicate` | `This book is already in your library.` | `Bu kitap zaten kitaplığınızda.` |
| `library_import_failed` | `Could not add this book (%1$s).` | `Bu kitap eklenemedi (%1$s).` |

### A.3 Reader and contents

| Key | EN | TR |
|---|---|---|
| `reader_opening` | `Opening…` | `Açılıyor…` |
| `reader_contents` | `Contents` | `İçindekiler` |
| `reader_text_and_theme` | `Text &amp; theme` | `Yazı ve tema` |
| `reader_previous_chapter` | `Previous chapter` | `Önceki bölüm` |
| `reader_next_chapter` | `Next chapter` | `Sonraki bölüm` |
| `reader_the_end` | `The end` | `Son` |
| `reader_empty_chapter` | `This chapter has no text.` | `Bu bölümde metin yok.` |
| `reader_error_book_missing` | `This book is no longer on this phone.` | `Bu kitap artık bu telefonda yok.` |
| `reader_error_chapter` | `This chapter could not be opened.` | `Bu bölüm açılamadı.` |
| `reader_return_to_audio` | `Return to audio` | `Sese dön` |
| `contents_current` | `Current chapter` | `Şu anki bölüm` |
| `contents_playing` | `Being read aloud` | `Sesli okunuyor` |

### A.4 Dock and playback

| Key | EN | TR |
|---|---|---|
| `cd_previous_sentence` | `Previous sentence` | `Önceki cümle` |
| `cd_next_sentence` | `Next sentence` | `Sonraki cümle` |
| `cd_play` | `Play` | `Oynat` |
| `cd_pause` | `Pause` | `Duraklat` |
| `cd_resume` | `Resume` | `Sürdür` |
| `state_preparing_audio` | `Preparing audio` | `Ses hazırlanıyor` |
| `cd_engine` | `Voice engine: %1$s` | `Ses motoru: %1$s` |
| `cd_engine_lowered` | `Voice engine: Quality, lowered to keep playback smooth` | `Ses motoru: Kalite, oynatma akıcı kalsın diye düşürüldü` |
| `cd_speed` | `Speed %1$s` | `Hız %1$s` |
| `dock_sleep` | `Sleep` | `Uyku` |
| `dock_sleep_at` | `Sleep %1$s` | `Uyku %1$s` |
| `dock_sleep_chapter_end` | `Sleep: chapter end` | `Uyku: bölüm sonu` |
| `cd_sleep_off` | `Sleep timer off` | `Uyku zamanlayıcısı kapalı` |
| `cd_sleep_on` | `Sleep timer: %1$s` | `Uyku zamanlayıcısı: %1$s` |
| `error_no_model` | `No voice is installed for this book\'s language.` | `Bu kitabın dili için yüklü ses yok.` |
| `error_model_load` | `The voice could not be loaded.` | `Ses yüklenemedi.` |
| `error_low_memory` | `Not enough memory for this voice. Try Eco.` | `Bu ses için bellek yetmiyor. Eko\'yu deneyin.` |
| `error_synthesis` | `The voice stopped at this sentence. Press Play to try again.` | `Ses bu cümlede durdu. Yeniden denemek için Oynat\'a basın.` |
| `error_audio_output` | `Audio output failed. Check your headphones or speaker.` | `Ses çıkışı başarısız oldu. Kulaklığınızı veya hoparlörünüzü kontrol edin.` |
| `error_unknown` | `Playback stopped.` | `Oynatma durdu.` |
| `engine_switch_failed` | `Could not switch the voice engine. %1$s` | `Ses motoru değiştirilemedi. %1$s` |
| `autoeco_runway` | `Quality can\'t keep up on this phone right now, so Eco took over.` | `Kalite şu an bu telefonda yetişemiyor; Eko devraldı.` |
| `autoeco_hot` | `The phone is very hot, so Eco took over.` | `Telefon çok ısındı; Eko devraldı.` |
| `autoeco_use_quality` | `Use Quality` | `Kaliteye dön` |

### A.5 Listening sheet

| Key | EN | TR |
|---|---|---|
| `listening_title` | `Listening` | `Dinleme` |
| `listening_engine` | `Voice engine` | `Ses motoru` |
| `listening_quality_help` | `The most natural voice. Uses more battery and warms the phone.` | `En doğal ses. Daha çok pil harcar ve telefonu ısıtır.` |
| `listening_eco_help` | `A lighter voice. Uses less battery and stays cool.` | `Daha hafif bir ses. Daha az pil harcar, telefon serin kalır.` |
| `listening_lowered_help` | `Quality is lowered for now to keep playback smooth.` | `Oynatma akıcı kalsın diye kalite şimdilik düşürüldü.` |
| `listening_voice` | `Voice` | `Ses` |
| `cd_previous_voice` | `Previous voice` | `Önceki ses` |
| `cd_next_voice` | `Next voice` | `Sonraki ses` |
| `listening_speed` | `Speed` | `Hız` |
| `listening_sleep` | `Sleep timer` | `Uyku zamanlayıcısı` |
| `sleep_off` | `Off` | `Kapalı` |
| `sleep_end_of_chapter` | `End of chapter` | `Bölüm sonunda` |
| `sleep_stops_at` | `Stops at %1$s` | `Durma saati: %1$s` |

### A.6 Text & theme

| Key | EN | TR |
|---|---|---|
| `theme_title` | `Theme` | `Tema` |
| `theme_auto` | `Auto` | `Otomatik` |
| `theme_paper` | `Paper` | `Kâğıt` |
| `theme_sepia` | `Sepia` | `Sepya` |
| `theme_night` | `Night` | `Gece` |
| `theme_black` | `Black` | `Siyah` |
| `theme_auto_help` | `Auto follows the phone\'s light or dark setting.` | `Otomatik, telefonun açık veya koyu ayarını izler.` |
| `text_size` | `Text size` | `Yazı boyutu` |
| `line_spacing` | `Line spacing` | `Satır aralığı` |
| `cd_text_smaller` | `Smaller text` | `Yazıyı küçült` |
| `cd_text_larger` | `Larger text` | `Yazıyı büyüt` |
| `cd_spacing_less` | `Less line spacing` | `Satır aralığını azalt` |
| `cd_spacing_more` | `More line spacing` | `Satır aralığını artır` |

### A.7 Settings

| Key | EN | TR |
|---|---|---|
| `settings_title` | `Settings` | `Ayarlar` |
| `settings_reading` | `Reading` | `Okuma` |
| `settings_listening` | `Listening` | `Dinleme` |
| `settings_voices` | `Voices` | `Sesler` |
| `settings_about` | `About` | `Hakkında` |
| `settings_reader_theme` | `Reader theme` | `Okuma teması` |
| `settings_follow` | `Follow the voice` | `Sesi takip et` |
| `settings_follow_help` | `Scroll along with the voice when a book opens.` | `Kitap açıldığında metin sesle birlikte kayar.` |
| `settings_default_engine` | `Default voice engine` | `Varsayılan ses motoru` |
| `settings_default_engine_help` | `Quality sounds best; Eco uses less battery and stays cooler.` | `Kalite en iyi sesi verir; Eko daha az pil harcar ve daha serin kalır.` |
| `settings_auto_eco` | `Switch to Eco when hot` | `Isınınca Eko\'ya geç` |
| `settings_auto_eco_help` | `If the phone overheats or Quality can\'t keep up, Dinle switches to Eco at the next sentence. It never switches back on its own.` | `Telefon aşırı ısınırsa ya da Kalite yetişemezse Dinle bir sonraki cümlede Eko\'ya geçer. Kendiliğinden geri dönmez.` |
| `settings_save_battery` | `Save battery by lowering quality` | `Kaliteyi düşürerek pil tasarrufu yap` |
| `settings_save_battery_help` NF | `Also lowers voice quality in battery saver, below 20% battery, or when the phone is warm. Off: full quality unless the phone overheats or can\'t keep up.` | `Pil tasarrufu modunda, pil %20\'nin altındayken veya telefon ısındığında da ses kalitesini düşürür. Kapalıyken, telefon aşırı ısınmadıkça ya da yetişemedikçe kalite tam kalır.` |
| `settings_pause` | `Pause between sentences` | `Cümleler arası duraklama` |
| `settings_voice_slot` NT | `%1$s · %2$s` | — |
| `settings_no_voice` | `No voice installed for this language` | `Bu dil için yüklü ses yok` |
| `settings_play_once` | `%1$s · play once to list its voices` | `%1$s · seslerini görmek için bir kez oynatın` |
| `settings_pick_model` | `%1$s voice for %2$s` | `%2$s için %1$s sesi` |
| `settings_pick_speaker` | `%1$s speaker for %2$s` | `%2$s için %1$s konuşmacısı` |
| `settings_manage_voices` | `Manage voice packages` | `Ses paketlerini yönet` |
| `settings_manage_voices_help` | `Add, review or remove voices` | `Ses ekleyin, inceleyin veya kaldırın` |
| `settings_battery_help` | `Playback stops with the screen off` | `Ekran kapanınca oynatma duruyor` |
| `settings_battery_help_sub` | `Battery settings on some phones` | `Bazı telefonlarda pil ayarları` |
| `settings_battery_dialog_title` | `Keep playing with the screen off` | `Ekran kapalıyken oynatmaya devam` |
| `settings_battery_intro` | `Dinle plays as a media service, which Android keeps running with the screen off. Some phones stop it anyway to save battery. If playback stops by itself:` | `Dinle, Android\'in ekran kapalıyken de çalışır tuttuğu bir medya hizmeti olarak oynatır. Bazı telefonlar pil tasarrufu için onu yine de durdurur. Oynatma kendiliğinden duruyorsa:` |
| `settings_battery_xiaomi` | `Xiaomi / Poco / Redmi (HyperOS, MIUI): Settings › Apps › Dinle › Battery saver › No restrictions, and turn on Autostart.` | `Xiaomi / Poco / Redmi (HyperOS, MIUI): Ayarlar › Uygulamalar › Dinle › Pil tasarrufu › Kısıtlama yok; ayrıca Otomatik başlatma seçeneğini açın.` |
| `settings_battery_samsung` | `Samsung (One UI): Settings › Apps › Dinle › Battery › Unrestricted; remove Dinle from Sleeping apps.` | `Samsung (One UI): Ayarlar › Uygulamalar › Dinle › Pil › Kısıtlanmamış; Dinle\'yi Uyuyan uygulamalar listesinden çıkarın.` |
| `settings_battery_huawei` | `Huawei / Honor: Settings › Battery › App launch › Dinle › Manage manually, all switches on.` | `Huawei / Honor: Ayarlar › Pil › Uygulama başlatma › Dinle › Manuel olarak yönet; tüm anahtarları açın.` |
| `settings_battery_oneplus` | `OnePlus / Oppo / Realme: Settings › Battery › Dinle › Allow background activity.` | `OnePlus / Oppo / Realme: Ayarlar › Pil › Dinle › Arka plan etkinliğine izin ver.` |
| `settings_battery_other` | `Other phones: Settings › Apps › Dinle › Battery › Unrestricted (or “Don\'t optimise”).` | `Diğer telefonlar: Ayarlar › Uygulamalar › Dinle › Pil › Kısıtlanmamış (veya “Optimize etme”).` |
| `settings_battery_more` | `dontkillmyapp.com lists more vendors.` | `Diğer üreticiler için: dontkillmyapp.com` |
| `settings_licenses` | `Licenses` | `Lisanslar` |
| `settings_licenses_help` | `Dinle is free software (GPL-3.0-or-later)` | `Dinle özgür yazılımdır (GPL-3.0-or-later)` |
| `settings_version` | `Version %1$s` | `Sürüm %1$s` |
| `settings_offline` | `Works offline: no network access, no analytics, no accounts.` | `Çevrimdışı çalışır: ağ erişimi, analiz ve hesap yok.` |

### A.8 Voices

| Key | EN | TR |
|---|---|---|
| `voices_title` | `Voices` | `Sesler` |
| `voices_empty` | `No voices installed yet` | `Henüz yüklü ses yok` |
| `voices_intro_title` | `How to add a voice` | `Ses nasıl eklenir` |
| `voices_step_1` | `Download a Supertonic 3 or Piper voice package in your browser.` | `Tarayıcınızda bir Supertonic 3 veya Piper ses paketi indirin.` |
| `voices_step_2` | `Tap “Add voice” and choose the .tar.bz2 file or its unpacked folder.` | `“Ses ekle” düğmesine dokunun ve .tar.bz2 dosyasını ya da açılmış klasörünü seçin.` |
| `voices_step_3` | `Read its license, then choose a voice for each language in Settings.` | `Lisansını okuyun, ardından her dil için sesi Ayarlar bölümünden seçin.` |
| `voices_open_download` | `Open download page` | `İndirme sayfasını aç` |
| `voices_no_browser` | `No browser is installed to open the download page.` | `İndirme sayfasını açacak bir tarayıcı yüklü değil.` |
| `voices_add` | `Add voice` | `Ses ekle` |
| `voices_adding` | `Adding voice…` | `Ses ekleniyor…` |
| `voices_add_file` | `Voice package file` | `Ses paketi dosyası` |
| `voices_add_file_help` | `.tar.bz2 or .zip` | `.tar.bz2 veya .zip` |
| `voices_add_folder` | `Unpacked folder` | `Açılmış klasör` |
| `voices_add_folder_help` | `A folder that holds the model files` | `Model dosyalarını içeren bir klasör` |
| `voices_group_quality` | `Quality · Supertonic 3` | `Kalite · Supertonic 3` |
| `voices_group_eco` | `Eco · Piper` | `Eko · Piper` |
| `cd_remove_voice` | `Remove %1$s` | `%1$s sesini kaldır` |
| `voices_remove_body` | `This frees %1$s on this phone. You can add it again later from the same file.` | `Bu telefonda %1$s yer açılır. Daha sonra aynı dosyadan yeniden ekleyebilirsiniz.` |
| `voices_licence_title` | `License: %1$s` | `Lisans: %1$s` |
| `voices_not_added` | `Not added: %1$s` | `Eklenmedi: %1$s` |
| `voices_debug_title` NT | `Voice test (debug)` | — |
| `reject_missing_files` | `Missing model files: %1$s` | `Eksik model dosyaları: %1$s` |
| `reject_empty_files` | `Empty model files: %1$s` | `Boş model dosyaları: %1$s` |
| `reject_multiple_onnx` | `A Piper voice must contain exactly one .onnx file. Found: %1$s` | `Bir Piper sesi tam olarak bir .onnx dosyası içermelidir. Bulunanlar: %1$s` |
| `reject_unknown_language` | `Only English (en_*) and Turkish (tr_*) Piper voices are supported.` | `Yalnızca İngilizce (en_*) ve Türkçe (tr_*) Piper sesleri desteklenir.` |
| `reject_unrecognized` | `This is not a Supertonic 3 or Piper (sherpa-onnx) voice.` | `Bu bir Supertonic 3 veya Piper (sherpa-onnx) sesi değil.` |
| `reject_cannot_open` | `The file could not be opened.` | `Dosya açılamadı.` |
| `reject_not_archive` | `Not a .tar.bz2 or .zip archive.` | `.tar.bz2 veya .zip arşivi değil.` |
| `reject_unreadable` | `The voice package could not be read.` | `Ses paketi okunamadı.` |
| `reject_already_installed` | `“%1$s” is already installed. Remove it first to add it again.` | `“%1$s” zaten yüklü. Yeniden eklemek için önce kaldırın.` |
| `reject_cannot_move` | `The voice could not be saved.` | `Ses kaydedilemedi.` |

### A.9 Licenses

| Key | EN | TR |
|---|---|---|
| `licenses_title` | `Licenses` | `Lisanslar` |
| `licenses_intro` | `Dinle is free software under GPL-3.0-or-later. It is built on the projects, fonts and voices listed below.` | `Dinle, GPL-3.0-or-later lisanslı özgür yazılımdır. Aşağıda listelenen projeler, yazı tipleri ve sesler üzerine kuruludur.` |
| `licenses_english_note` | `License texts are shown in English, as published.` | `Lisans metinleri yayımlandıkları dilde, İngilizce olarak gösterilir.` |

### A.10 Plurals

| Key | EN `one` / `other` | TR `one` / `other` |
|---|---|---|
| `sleep_minutes` | `%1$d minute` / `%1$d minutes` | `%1$d dakika` / `%1$d dakika` |
| `voices_speakers` | `%1$d speaker` / `%1$d speakers` | `%1$d konuşmacı` / `%1$d konuşmacı` |

## Appendix B. Literata provenance and subset

**Source.**

- The npm package `@expo-google-fonts/literata` 0.4.3 (tarball SHA-256 `aae3f1db18107aaaa5ceee58456bf75b80fee594c31908dc652f794d05fa24b0`). It ships the Google Fonts static builds of Literata 3.103; the name table reads `Version 3.103;gftools[0.9.29]`. The upstream project is https://github.com/googlefonts/literata.
- The npm copy was used because GitHub raw downloads are blocked from the spec author's environment. The files are Google Fonts' own build, under the same OFL-1.1 licence. There is no Reserved Font Name, so the family name stays "Literata".

**Inputs and outputs.**

| Output (`res/font/`) | Input file | Input SHA-256 | Output SHA-256 | Output bytes |
|---|---|---|---|---|
| `literata_regular.ttf` | `400Regular/Literata_400Regular.ttf` | `7a3127b8aee7ac1f50419a45fd6c9dd19071060a7a6b31194a6b72446ff253b1` | `fe0b3156070cf0ca7b190b5add668c1c12c80e7c7ee0d3b462251aba781d4b46` | 149,408 |
| `literata_italic.ttf` | `400Regular_Italic/Literata_400Regular_Italic.ttf` | `e48dc9674564dc58936960e7a8000c8080155e6882c8d999cadb0854562b5f31` | `7c65dcae178674e7e9c82e4e21f0007199ce5c2e37e7033ada4c5f1fc66b33bd` | 147,268 |
| `literata_semibold.ttf` | `600SemiBold/Literata_600SemiBold.ttf` | `f63e5f1b010a93f397cbdafccef644ce1a4b289eec60a1aca0a3ed3fd7b55bac` | `583a8534a3efc5f0875936f2f1732e1b0091003624f8551a1e5e88b79c8c4116` | 149,620 |
| `literata_semibold_italic.ttf` | `600SemiBold_Italic/Literata_600SemiBold_Italic.ttf` | `48efac698a31d50703ef8986a2bed66e613f4827472c11c2c8ccaffb1ab34825` | `a7c0e763efb0b06d0b18249ee7e48664e963fd1c677f3801a5a1bee2acc44efe` | 147,596 |

Total: 593,892 bytes (about 580 KiB) for the four files.

**Coverage.**

- **Kept** (Unicode blocks):
  - Basic Latin; Latin-1 Supplement; Latin Extended-A, Extended-B and Additional;
  - IPA Extensions; Spacing Modifier Letters; Combining Diacritical Marks;
  - General Punctuation; super- and subscripts; currency symbols; letterlike symbols; number forms; arrows; mathematical operators; geometric shapes;
  - the `fi`/`fl`/`ff` ligature code points; U+FEFF.
- **Verified present in all four styles:**
  - Turkish: `Ç ç Ğ ğ İ ı Ö ö Ş ş Ü ü Â â Î î Û û`;
  - quotes and guillemets: `“ ” ‘ ’ « » ‹ ›`;
  - dashes and ellipsis: `— –` `…`;
  - other punctuation and symbols: `· × ↓`;
  - spaces: NBSP U+00A0, thin space U+2009.
- **Mapped** after subsetting, in every Unicode cmap subtable, onto existing glyphs:
  - U+2011 NON-BREAKING HYPHEN → the glyph of U+2010;
  - U+202F NARROW NO-BREAK SPACE → the glyph of U+2009.

  Literata has no glyph of its own for either. Both occur in typeset French- and Turkish-style punctuation.
- **Not in Literata at all** (so not in the subset):
  - ✓ U+2713: D10 replaces it with `ic_check`.
  - ❦ U+2766 and ※ U+203B: not used by the UI.
- **OpenType layout** is kept whole (`layout_features = *`, `layout_scripts = *`). The `latn/TRK` language system and its `locl` lookups survive.
  - HarfBuzz shaping of `fi` with language `tr` gives `f` + `i.loclTRK` (no ligature).
  - With `en` it gives the `fi` ligature.
  - That is why D9 forbids `liga 0`.
- **Hinting** is removed (`hinting = False`). Android renders unhinted TrueType well at phone densities, and this saves about 40% of the size.

**Rebuild** (only if the owner asks; the committed files are canonical): `pip install fonttools==4.69.1`, then `python -I subset_literata.py <unpacked npm package dir> <out dir>` with:

```python
"""Subset Literata 3.103 static TTFs for Dinle: Latin + Turkish + literary punctuation, all OpenType layout kept."""
import sys, os
from fontTools import subset
from fontTools.ttLib import TTFont
SRC = sys.argv[1]; OUT = sys.argv[2]
STYLES = {"literata_regular.ttf": "400Regular/Literata_400Regular.ttf",
          "literata_italic.ttf": "400Regular_Italic/Literata_400Regular_Italic.ttf",
          "literata_semibold.ttf": "600SemiBold/Literata_600SemiBold.ttf",
          "literata_semibold_italic.ttf": "600SemiBold_Italic/Literata_600SemiBold_Italic.ttf"}
RANGES = [(0x0020,0x007E),(0x00A0,0x00FF),(0x0100,0x017F),(0x0180,0x024F),(0x0250,0x02AF),(0x02B0,0x02FF),
          (0x0300,0x036F),(0x1E00,0x1EFF),(0x2000,0x206F),(0x2070,0x209F),(0x20A0,0x20CF),(0x2100,0x214F),
          (0x2150,0x218F),(0x2190,0x21FF),(0x2200,0x22FF),(0x25A0,0x25FF),(0xFB00,0xFB06),(0xFEFF,0xFEFF)]
UNICODES = [u for a,b in RANGES for u in range(a,b+1)]
# Characters Literata lacks but prose uses, mapped onto its own existing glyphs so text never falls back mid-line.
ALIASES = {0x2011: 0x2010,   # NON-BREAKING HYPHEN -> HYPHEN
           0x202F: 0x2009}   # NARROW NO-BREAK SPACE -> THIN SPACE
opts = subset.Options()
opts.layout_features = ["*"]; opts.layout_scripts = ["*"]
opts.name_IDs = ["*"]; opts.name_languages = ["*"]; opts.name_legacy = True
opts.hinting = False; opts.notdef_outline = True; opts.glyph_names = False
opts.drop_tables += ["DSIG"]
for out, src in STYLES.items():
    font = TTFont(os.path.join(SRC, src))
    s = subset.Subsetter(options=opts); s.populate(unicodes=UNICODES); s.subset(font)
    for table in font["cmap"].tables:
        if table.isUnicode():
            for new, existing in ALIASES.items():
                if new not in table.cmap and existing in table.cmap:
                    table.cmap[new] = table.cmap[existing]
    font.save(os.path.join(OUT, out))
    print(f"{out}: {os.path.getsize(os.path.join(OUT, out))//1024} KB, {len(font.getGlyphOrder())} glyphs, cmap {len(font.getBestCmap())}")
```
