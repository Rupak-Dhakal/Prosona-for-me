# v1.1: tabs, shelves and a reading journal

Status: locked (2026-12-09). Its roadmap (v1.1 to v1.3) shipped in full and was removed. Builds on
[`ui-polish-v1.md`](ui-polish-v1.md) ("Paper, Ink, Ember"); everything there still holds unless this file says otherwise.

## 0. How the work is split

| Owner | Writes |
|---|---|
| Lead (integration) | `docs/ROADMAP.md`, this spec, `data/db/**`, `data/repository/**`, `data/BookRepository.kt`, `data/SettingsRepository.kt`, `domain/**`, `stats/**`, `ui/navigation/**`, `ui/nav/Navigator.kt`, `ui/common/{MiniPlayerBar,DailyGoalSheet,AppBarActions,Durations}.kt`, `MainActivity.kt`, `AppContainer.kt`, `DinleApp.kt`, `app/build.gradle.kts` (schema export only), `app/schemas/**`, data tests |
| L1 (resources) | `res/values/strings.xml`, `res/values-tr/strings.xml`, new `res/drawable/ic_*.xml`, `StringResourcesTest.kt` |
| M1 (Now) | `ui/now/**` |
| M2 (Library) | `ui/library/**` |
| M3 (Journal) | `ui/journal/**` |
| L2 (pure tests) | `app/src/test/java/app/dinle/domain/**` |

Frozen for everyone: `PlaybackEngine`, `ResourceGovernor`, `SynthesisPipeline`, `PcmFeeder`, `EngineManager`,
`AudioFocusController`, `WakeLockHolder`, `TtsPlayer`, `PlaybackService`, the `:core` module, and `ReaderScreen.kt`
from `RestoreEffect` to the end of the file (and `FIRST_BLOCK_ITEM = 1`). `resolvePlayStart`, follow mode, the 2 s
position debounce, `ReaderTextShaping` and `AppLocaleController` behave exactly as in v1.0.0.

## 1. Decisions (locked)

- **T1 Tabs.** `enum class MainTab { NOW, LIBRARY, JOURNAL }`; the app opens on `NOW`. The bottom bar shows only on
  the three tabs (not on Reader, Settings, Voices, Licenses). Voices and Settings stay as top-bar actions on every tab.
- **T2 Mini-player.** While a playback session exists (`PREPARING`, `PLAYING`, `BUFFERING` or `PAUSED`), a one-row bar
  sits directly above the bottom navigation on `LIBRARY` and `JOURNAL` only. Hidden on `NOW`, where the hero card
  already controls the book. Cover thumbnail, title (one line, ellipsis), a 48dp Play/Pause button; tapping the bar
  opens the reader on that book. Switching tabs keeps each tab's state and never touches playback.
- **T3 Flexible streak.** A day counts when it has at least 60 s of reading + listening, whatever the goal. The daily
  goal (5–180 min, default 20) only drives the ring and "goal reached".
- **T4 Spines.** Single tap opens the book in the reader. Long press, or the accessibility action "Options for …",
  opens a `DinleSheet`: shelves (multi-select), status (Up Next / Reading / Finished), language, remove.
- **T5 No new dependencies.** No chart library, no `appcompat`, no BOM change, no network library. Rings, heatmap,
  bars and spines are drawn with Compose (`Canvas`, `Box`, `drawBehind`). The only Gradle change is Room schema export.
- **T6 Offline.** Permissions stay exactly `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `WAKE_LOCK`,
  `POST_NOTIFICATIONS`.

## 2. Audit of v1.0.0 (what this builds on)

- Room `DinleDatabase` version 1, `exportSchema = false` (now exported; v1 schema recovered as `app/schemas/…/1.json`).
- `BookId` is a 16-hex-char **String** (SHA-256 prefix), not a Long, so every `bookId` column below is `TEXT`.
- A book's length is already known: `Book.totalChars` = sum of chapter `charCount`.
- Navigation: hand-rolled `Navigator` with `Route.Library` as root (kept; root renamed `Route.Main`, §4).
- The Library's Continue card can pause/resume but not start playback: starting needs the reader's viewport
  (`resolvePlayStart`). Now's hero card follows the same rule: Play resumes a paused session, otherwise Open.

## 3. Data

### 3.1 Tables (DB version 2)

`reading_sessions`: `id INTEGER PK AUTOINCREMENT`, `bookId TEXT NULL` (FK → `books.id` **ON DELETE SET NULL**, so
removing a finished book keeps its minutes), `localDate TEXT` (ISO `yyyy-MM-dd`, indexed), `startedAtEpochMs`,
`durationSec INTEGER > 0`, `mode TEXT` (`LISTEN` | `READ`), `bookLanguage TEXT NULL` (`tr` | `en` | null).

`shelves`: `id INTEGER PK AUTOINCREMENT`, `name TEXT COLLATE NOCASE` (unique index; trimmed, non-blank; Turkish-aware
uniqueness is enforced by `ShelfRepository`, NOCASE is the ASCII backstop), `sortOrder`, `createdAtEpochMs`.

`book_shelf_cross_ref`: PK `(bookId, shelfId)`, FKs to `books` and `shelves` both **ON DELETE CASCADE**, index on
`shelfId`.

`books` gains `estimatedChars INTEGER NOT NULL DEFAULT 0`, `finishedAtEpochMs INTEGER NULL`,
`shelfStatus TEXT NOT NULL DEFAULT 'UNREAD'`.

### 3.2 Migration 1 → 2 (`data/db/Migrations.kt`)

Explicit `MIGRATION_1_2`, never `fallbackToDestructiveMigration`. Three `ALTER TABLE`s, then two backfills:
`estimatedChars` = sum of the book's chapter `charCount`; `shelfStatus = 'READING'` for books whose saved position is
past `(0, 0)`. Then the three new tables and their indices, with Room's own `CREATE` text. Tests:
`DinleMigrationsTest` (JVM: every statement matches `schemas/…/2.json`) and `MigrationTest` (device: real v1 rows
survive and Room's validation passes).

### 3.3 Repositories and settings

- `BookRepository.observeLibrary(memberships): Flow<List<LibraryBook>>`; `setStatus(id, status, atMillis)` (FINISHED
  stamps the time, any other status clears it); `status(id)`. `upsert` keeps status and finished time across a
  re-index and recomputes `estimatedChars`.
- `ShelfRepository`: `observeShelves()`, `observeMemberships()`, `create(name)`, `rename(id, name)` →
  `ShelfResult.{Ok, Blank, Duplicate}`, `delete(id)`, `setBookShelves(bookId, ids)`.
- `ReadingStatsRepository`: `observeDailyTotals()`, `observeStreak(today, goalFlow)`, `observeBreakdown(from, to)`,
  `observeAllTimeBreakdown()`, `record(sessions)` (tracker only).
- `Settings` (DataStore): `dailyGoalMinutes: Int` (default 20, always clamped to 5..180 on read and write),
  `libraryViewMode: LibraryViewMode` (`COVERS` default | `SPINES`).

### 3.4 Shelf status

`ShelfStatus { UNREAD ("Up Next"), READING, FINISHED }`, stored by name; unknown values read as `UNREAD`.
Automatic moves (`ReadingSessionTracker`): counted time on an `UNREAD` book → `READING`; the player reaching the book's
end (`ENDED`), or a saved position in the last 10% of the last chapter → `FINISHED`. The Library sheet can set any
status by hand. A finished book is never moved back automatically.

### 3.5 Pure domain helpers (`domain/stats`, `domain/library`)

No `android.*`. Exhaustively unit-tested by L2.

- `StreakCalculator.compute(dailySeconds: Map<LocalDate, Long>, today, dailyGoalMinutes): StreakSummary`
  (`currentStreakDays`, `longestStreakDays`, `todaySeconds`, `todayStreakQualified`, `todayGoalMet`, `goalProgress`).
  A day qualifies at ≥ 60 s. The current streak is still alive until today ends: if today has not qualified yet it is
  the run that ends yesterday. `clampGoal` keeps 5..180.
- `RemainingTimeEstimator`: 900 chars/min at 1.0×, speed clamped 0.5..2.5, minutes rounded up;
  `estimate(estimatedChars, charsRead, chapterCharsLeft, speed)` is null when `estimatedChars == 0`.
- `SpineMetrics.of(bookId, estimatedChars, title)`: width 36–64dp on a log scale (20k → 2M chars), unknown length →
  a hash-varied middle width; height factor 0.84–1.0 from a stable hash. The touch target is always ≥ 48dp wide.
- `ShelfFilter`: `fold` = NFC → Turkish lower-case → `ı`→`i` (so İ, I, i and ı all meet: "istanbul" finds
  "İSTANBUL", "index" still finds an English "INDEX"); `apply(items, ShelfQuery(text, status, shelfId), …)` keeps the
  input order and requires every query word in title or author, the status and the shelf.
- `SessionAccumulator`: start / interaction / tick / stop / drain. READ stops counting 60 s after the last
  interaction; every interval is split at local midnight; one gap is capped at 5 min (clock jumps); sub-second
  remainders carry to the next drain.

### 3.6 `ReadingSessionTracker` (`stats/`)

Observes `PlaybackController.state`, the reader route and the Activity's started state; never calls `PlaybackEngine`.
LISTEN while `PLAYING` a book; READ while the reader is on screen and nothing plays (touches reported by a pointer
observer around `ReaderScreen` in `MainActivity`, so `ReaderScreen.kt` is untouched). Writes on every change (pause,
stop, book switch, reader closed), every 45 s, at local midnight and from `MainActivity.onStop`.

## 4. Navigation shell and mini-player

- `Route.Main` replaces `Route.Library` as the root (saved string `main`; an old `library` entry decodes to it).
- `ui/navigation/MainShell.kt` hosts the three tabs in a `Scaffold` whose `bottomBar` is the mini-player (Library,
  Journal) stacked on a `NavigationBar`. The selected tab and a `SaveableStateHolder` live in `MainActivity` above the
  `NavHost`, so a trip to the reader and back keeps the tab and its scroll.
- Each tab screen owns its own `Scaffold` and top bar with `AppBarActions(onVoices, onSettings)`; the shell's padding is
  applied with `consumeWindowInsets`, so inner Scaffolds do not double the navigation-bar inset.
- Screen entry points (fixed): `NowScreen(container, navigator)`, `LibraryScreen(container, navigator)`,
  `JournalScreen(container, navigator)`.
- Shared composables (lead): `MiniPlayerBar(item, onOpen, onPlayPause)`, `DailyGoalSheet(minutes, onChange, onDismiss)`,
  `RowScope.AppBarActions(onVoices, onSettings)`, `durationText(seconds)` / `minutesText(minutes)`.

## 5. Screens

### 5.1 Now (`ui/now`, M1)

Hero card: the book in the player (playing or paused), else the most recently read one. Cover, title, chapter, progress
bar with percent, "Chapter: 12 min left · Book: 4 h 5 min left" at the current speed (hidden when unknown), Play/Pause
(resume only) and Open. Daily goal ring (`Canvas`, `todayMinutes / goal`) with the streak line; tapping opens
`DailyGoalSheet`. "On your desk": up to three books, READING ones by last position time, then UNREAD by newest import,
excluding the hero. Empty library: illustration, title, body and an "Import EPUB" button (same import flow and guard
as the Library). The no-voices banner as in the Library.

### 5.2 Library (`ui/library`, M2)

Keeps import, the concurrent-import guard, the FAB, the no-voices banner and the remove confirmation. Adds an
expandable search field in the top bar, one scrollable chip row (`All · Reading · Up Next · Finished`, then custom
shelves, then "New shelf"), a Covers/Spines toggle stored in `libraryViewMode`, the spine shelf (horizontal rows of
`SpineMetrics` spines resting on a thin shelf rule, cloth colours from `coverClothIndex`, title written along the
spine, readable at 200% font scale), the book options sheet (T4) and a shelf manager sheet (create, rename, delete with
confirmation). The Continue card moves to Now.

### 5.3 Journal (`ui/journal`, M3)

Header: current streak, longest streak, total listening and reading time, the daily goal (tap → `DailyGoalSheet`).
Month heatmap (7 columns, Monday first in Turkish and by locale otherwise, 4 intensity tiers from the palette,
previous/next month, one summary `contentDescription` per month plus a description per day). Listen-vs-Read and
TR-vs-EN bars for the shown month. "Finished this year": a horizontal row of small covers, warm empty text. Sections
are separate `item`s in one `LazyColumn` so v1.2 can insert "Bookmarks & Quotes" right after the header.

### 5.4 Accessibility and style (all screens)

`LocalPalette`, `CardShape`, `SheetShape`, `screenMargin()`, `DinleSheet`, cloth colours; no Material purple, no neon.
No literal UI text except the existing `"Aa"`, no literal `contentDescription`, no `FontWeight.Bold`, resources read
with `LocalResources.current` or `stringResource`. Every control ≥ 48dp, with `Role`, `contentDescription` and
`stateDescription` where they apply. Nothing clips or overlaps at 200% font scale: text wraps or ellipsises, rows grow.

## Appendix A. Strings (EN | TR)

`%%` before the number in Turkish (`%%%1$d`), after it in English. Plurals: Turkish `one` = `other`.

| Key | English | Türkçe |
|---|---|---|
| `tab_now` | Now | Şimdi |
| `tab_library` | Library | Kitaplık |
| `tab_journal` | Journal | Günlük |
| `cd_mini_player` | Now playing: %1$s | Çalan kitap: %1$s |
| `state_playing` | Playing | Çalıyor |
| `action_open` | Open | Aç |
| `action_open_book` | Open book | Kitabı aç |
| `action_save` | Save | Kaydet |
| `action_create` | Create | Oluştur |
| `duration_min` | %1$d min | %1$d dk |
| `duration_h` | %1$d h | %1$d sa |
| `duration_h_min` | %1$d h %2$d min | %1$d sa %2$d dk |
| `goal_title` | Daily goal | Günlük hedef |
| `goal_label` | Minutes a day | Günlük dakika |
| `goal_help` | Any day with at least one minute of reading or listening keeps your streak going. | En az bir dakika okuduğunuz ya da dinlediğiniz her gün seriniz sürer. |
| `goal_edit` | Change daily goal | Günlük hedefi değiştir |
| `cd_goal_less` | Shorter goal | Daha kısa hedef |
| `cd_goal_more` | Longer goal | Daha uzun hedef |
| `now_continue_listening` | Continue listening | Dinlemeye devam edin |
| `now_continue_reading` | Continue reading | Okumaya devam edin |
| `now_left_chapter` | Chapter: %1$s left | Bölüm: %1$s kaldı |
| `now_left_book` | Book: %1$s left | Kitap: %1$s kaldı |
| `now_today` | Today | Bugün |
| `now_goal_progress` | %1$d / %2$d min | %1$d / %2$d dk |
| `cd_goal_ring` (plurals on the goal) | Today: %1$d of %2$d minute(s) | Bugün: %1$d / %2$d dakika |
| `now_goal_met` | Goal reached | Hedefe ulaşıldı |
| `now_streak_none` | Read or listen for a minute to start a streak | Seri başlatmak için bir dakika okuyun ya da dinleyin |
| `now_streak_kept` | Today counts toward your streak | Bugün serinize sayıldı |
| `now_streak_pending` | One minute today keeps it going | Bugün bir dakika seriyi sürdürür |
| `now_on_desk` | On your desk | Masanızda |
| `now_empty_title` | Nothing on your desk yet | Masanız henüz boş |
| `now_empty_body` | Import an EPUB from your phone to start reading and listening. | Okumaya ve dinlemeye başlamak için telefonunuzdan bir EPUB içe aktarın. |
| `now_import` | Import EPUB | EPUB içe aktar |
| `library_search` | Search | Ara |
| `library_search_hint` | Title or author | Başlık ya da yazar |
| `cd_search_close` | Close search | Aramayı kapat |
| `cd_search_clear` | Clear search | Aramayı temizle |
| `filter_all` | All | Tümü |
| `status_unread` | Up Next | Sırada |
| `status_reading` | Reading | Okunuyor |
| `status_finished` | Finished | Bitti |
| `library_new_shelf` | New shelf | Yeni raf |
| `library_show_spines` | Show as spines | Sırt görünümü |
| `library_show_covers` | Show as covers | Kapak görünümü |
| `library_no_results` | No books match | Eşleşen kitap yok |
| `library_no_results_body` | Try another word or filter. | Başka bir sözcük ya da filtre deneyin. |
| `library_status` | Status | Durum |
| `library_shelves` | Shelves | Raflar |
| `library_no_shelves` | No shelves yet. Create one to group your books. | Henüz raf yok. Kitaplarınızı gruplamak için bir raf oluşturun. |
| `library_manage_shelves` | Manage shelves | Rafları düzenle |
| `shelf_name` | Shelf name | Raf adı |
| `shelf_delete_body` | The books on it stay in your library. | Raftaki kitaplar kitaplığınızda kalır. |
| `shelf_error_blank` | Enter a name. | Bir ad girin. |
| `shelf_error_duplicate` | A shelf with this name already exists. | Bu adla bir raf zaten var. |
| `cd_rename_shelf` | Rename %1$s | %1$s: yeniden adlandır |
| `cd_delete_shelf` | Delete %1$s | %1$s: sil |
| `journal_streak_current` | Current streak | Şu anki seri |
| `journal_streak_longest` | Longest streak | En uzun seri |
| `journal_listening` | Listening | Dinleme |
| `journal_reading` | Reading | Okuma |
| `journal_activity` | Activity | Etkinlik |
| `journal_month_previous` | Previous month | Önceki ay |
| `journal_month_next` | Next month | Sonraki ay |
| `journal_day_none` | No reading | Okuma yok |
| `journal_day_cd` | %1$s: %2$s | %1$s: %2$s |
| `journal_mode_title` | Listening and reading | Dinleme ve okuma |
| `journal_language_title` | Languages | Diller |
| `journal_language_other` | Other | Diğer |
| `journal_share_cd` | %1$s: %2$s, %3$s | %1$s: %2$s, %3$s |
| `journal_breakdown_empty` | No time recorded this month yet. | Bu ay henüz süre kaydedilmedi. |
| `journal_finished_title` | Finished this year | Bu yıl bitenler |
| `journal_finished_empty` | Books you finish this year will rest here. | Bu yıl bitirdiğiniz kitaplar burada durur. |

Plurals:

| Key | English one / other | Türkçe |
|---|---|---|
| `goal_minutes_per_day` | %1$d minute a day / %1$d minutes a day | Günde %1$d dakika |
| `streak_days` | %1$d-day streak / %1$d-day streak | %1$d günlük seri |
| `days_count` | %1$d day / %1$d days | %1$d gün |
| `shelf_book_count` | %1$d book / %1$d books | %1$d kitap |
| `journal_active_days` | %1$d active day in %2$s / %1$d active days in %2$s | %2$s: %1$d etkin gün |

## Appendix B. Icons

24dp, viewport 24, one path, `#FF000000`, Material Icons geometry (Apache-2.0; already credited in `licenses.md`).

| File | pathData |
|---|---|
| `ic_tab_now` | `M21,5c-1.11,-0.35 -2.33,-0.5 -3.5,-0.5 -1.95,0 -4.05,0.4 -5.5,1.5 -1.45,-1.1 -3.55,-1.5 -5.5,-1.5S2.45,4.9 1,6v14.65c0,0.25 0.25,0.5 0.5,0.5 0.1,0 0.15,-0.05 0.25,-0.05C3.1,20.45 5.05,20 6.5,20c1.95,0 4.05,0.4 5.5,1.5 1.35,-0.85 3.8,-1.5 5.5,-1.5 1.65,0 3.35,0.3 4.75,1.05 0.1,0.05 0.15,0.05 0.25,0.05 0.25,0 0.5,-0.25 0.5,-0.5V6c-0.6,-0.45 -1.25,-0.75 -2,-1zM21,18.5c-1.1,-0.35 -2.3,-0.5 -3.5,-0.5 -1.7,0 -4.15,0.65 -5.5,1.5V8c1.35,-0.85 3.8,-1.5 5.5,-1.5 1.2,0 2.4,0.15 3.5,0.5v11.5z` |
| `ic_tab_library` | `M4,6H2v14c0,1.1 0.9,2 2,2h14v-2H4V6zM20,2H8c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2V4c0,-1.1 -0.9,-2 -2,-2zM19,11H9V9h10v2zM15,15H9v-2h6v2zM19,7H9V5h10v2z` |
| `ic_tab_journal` | `M20,3h-1V1h-2v2H7V1H5v2H4c-1.1,0 -2,0.9 -2,2v16c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V5c0,-1.1 -0.9,-2 -2,-2zM20,21H4V8h16v13z` |
| `ic_search` | `M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5zM9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z` |
| `ic_close` | `M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 19,17.59 13.41,12z` |
| `ic_chevron_left` (autoMirrored) | `M15.41,7.41L14,6l-6,6 6,6 1.41,-1.41L10.83,12z` |
| `ic_edit` | `M3,17.25V21h3.75L17.81,9.94l-3.75,-3.75L3,17.25zM20.71,7.04c0.39,-0.39 0.39,-1.02 0,-1.41l-2.34,-2.34c-0.39,-0.39 -1.02,-0.39 -1.41,0l-1.83,1.83 3.75,3.75 1.83,-1.83z` |
| `ic_view_covers` | `M4,11h5V5H4v6zM4,18h5v-6H4v6zM10,18h5v-6h-5v6zM16,18h5v-6h-5v6zM10,11h5V5h-5v6zM16,5v6h5V5h-5z` |
| `ic_view_spines` | `M6,5H3c-0.55,0 -1,0.45 -1,1v12c0,0.55 0.45,1 1,1h3c0.55,0 1,-0.45 1,-1V6c0,-0.55 -0.45,-1 -1,-1zM20,5h-3c-0.55,0 -1,0.45 -1,1v12c0,0.55 0.45,1 1,1h3c0.55,0 1,-0.45 1,-1V6c0,-0.55 -0.45,-1 -1,-1zM13,5h-3c-0.55,0 -1,0.45 -1,1v12c0,0.55 0.45,1 1,1h3c0.55,0 1,-0.45 1,-1V6c0,-0.55 -0.45,-1 -1,-1z` |

## Verification

`./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease`, then the release
APK checks of ui-polish-v1 (permissions, `zipalign -c -P 16 -v 4`, the four Literata files, the Media3 small icon) and
the source greps (no literal `Text("…")` but `"Aa"`, no literal `contentDescription`, no `FontWeight.Bold`, no
`LocalContext.current.getString`). Device checks are listed as NEEDS-DEVICE in the phase report, first of all
installing v1.1 over the signed v1.0.0 APK to run the real migration.
