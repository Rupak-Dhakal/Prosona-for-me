# Cast contract and pipeline-version checklist

## 1. The 3-state Persona contract

Room `v5` `books` already carries everything; no schema change is needed or allowed. `CastRepository.toCast` maps the
row to `BookCast`:

- `analyzed = castAnalyzerVersion >= BookCastAnalyzer.VERSION` (VERSION is 2);
- `style = castStyle` (`DRAMA` / `PROSE` / null);
- `analyzedAt = castAnalyzedAt`.

`personaAvailability(cast)` (`app/src/main/java/app/dinle/ui/cast/VoiceCastViewModel.kt`) is the **single
classifier**. The Listening sheet, Voice cast and `VoiceCastViewModel.setMode` all read it.

| State | Condition (in this order) | `PersonaAvailability` | UI behaviour |
|---|---|---|---|
| 1. Not analysed / stale | `cast == null \|\| !cast.analyzed` | `NOT_ANALYZED` | Persona tappable; `setMode(MULTI_VOICE)` saves it, then calls `analyze(bookId)` ahead of the backfill queue |
| 2. Cast found | `cast.style != null` | `CAST_AVAILABLE` | Instant Sona ↔ Persona |
| 3. No distinct cast | `cast.style == null && cast.analyzedAt != null` | `NO_DISTINCT_CAST` | Persona disabled, with note `narration_no_cast`; `setMode(MULTI_VOICE)` is a no-op |
| (guard) | analysed, `style == null`, `analyzedAt == null` | `NOT_ANALYZED` | A stamp-less "analysed" row is not a finished "nothing found" |

Rules:

- **Never infer State 3 from `characters.isEmpty()` or any count.** `CastRepository.writeAnalysis` keeps
  user-locked characters through `CastReconciler` even when the new analysis is `BookCastAnalysis.EMPTY`. A State 3
  book can therefore still list characters.
- `CastRepository.markForReanalysis` sets the version to 0 and keeps style, timestamp and locks. The book drops back
  to State 1 until the backfill runs.
- `CastRepository.reset` clears choices, locks and analysis.

## 2. `books.voiceCastMode` provenance

`VoiceCastMode` is `INHERIT` / `MULTI_VOICE` / `SINGLE_VOICE`. The column defaults to `INHERIT` (`Entities.kt`,
migration `ALTER TABLE ... DEFAULT 'INHERIT'`).

- Only these write it:
  - an **explicit user pick** (`VoiceCastViewModel.setMode` → `CastRepository.setMode`);
  - reset to `INHERIT` (`CastDao` reset path);
  - a restore filling a local `INHERIT`.
- New imports stay `INHERIT`, and so do re-indexed books: `BookRepository.upsert` copies `previous.voiceCastMode`,
  so a re-index keeps the user's value and never invents one. The analysis itself never writes the mode.
- The global default (`Settings.defaultVoiceCastMode`, DataStore `default_voice_cast_mode`) is never `INHERIT`. Its
  one-time move to `SINGLE_VOICE` is `SonaDefaultMigration` (`sona_default_migrated_v1`) and touches DataStore only,
  never Room.

Checklist for any cast or Persona change:

- [ ] No code path writes `MULTI_VOICE` / `SINGLE_VOICE` to Room except a user action.
- [ ] State 3 is detected from `style == null && analyzedAt != null`.
- [ ] `BookCastAnalyzer.VERSION` is bumped only when detection output changes for existing books; a bump re-queues
      every book through `CastRepository.booksNeedingAnalysis`.
- [ ] Locks survive: a test re-analyses a book with a lock and asserts the lock's name and voice.

## 3. Known false-positive pattern: sparse quotes in non-fiction PDFs

Observed on a real device and reported by the maintainer (not yet guarded in code). A 39-page lecture-notes PDF with
three literary quotations came back as a PROSE cast: `American`, `Major` and `Trevor` were each taken as speakers.

Why the current gates let it through:

- The PROSE decision in `BookCastAnalyzer.finish()` is an **absolute** count: `prose.attributed >=
  MIN_PROSE_ATTRIBUTIONS` (3), then each character needs `MIN_PROSE_UTTERANCES` (2). There is no book-level
  dialogue-density gate like the one `isDrama()` applies through `MIN_DRAMA_CUE_PERCENT` against paragraph count.
- `ProseScanner.acceptsName` accepts any token that is a known given name **or** has appeared capitalized
  mid-sentence (`midSentenceCaps`). Nationalities, ranks and titles in expository prose pass that test.

Levers when tuning (keep each change test-first in `ProseAnalysisTest`, with a fixture shaped like the lecture notes):

1. A PROSE density gate: attributed quotes per paragraph (or per 1,000 words) across the book, alongside the absolute
   floor. This mirrors the DRAMA percentage gate.
2. Name filtering: reject demonyms, ranks and common nouns in `acceptsName` through a `CastLexicon` set. Turkish
   needs its own forms and must stay case-folded with the book locale.
3. Bump `BookCastAnalyzer.VERSION` only if existing books should be re-analysed. Users' locks survive either way.

Watch that novels with light dialogue (few attributions per chapter) stay detected. Run the full
`ProseAnalysisTest` and `CastReconcilerTest`.

## 4. Pipeline-version checklist (offset-moving changes)

- [ ] `TEXT_PIPELINE_VERSION` incremented; that is the only edit to `Contracts.kt` (`qa-gate --lock-file` will flag
      it, which is expected and must be called out in the report).
- [ ] Every affected golden file updated in the same commit, and the diff explained case by case.
- [ ] `EpubImporterRemapTest` / `OffsetRemapperTest` still pass. Positions, bookmarks and quotes land on the same
      sentence.
- [ ] PDF text cache (`PdfImporter` `textDir`) rebuilds on the version mismatch; no stale-cache read.
- [ ] Cast spans are re-derived: a re-index re-queues analysis, so no old-offset span survives.
- [ ] Backup restore of older offsets: `OlderPipelineRestoreTest` passes.
