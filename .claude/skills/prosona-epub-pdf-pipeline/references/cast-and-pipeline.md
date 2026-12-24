# Cast contract and pipeline-version checklist

## 1. The 3-state Persona contract

Room `v5` `books` already carries everything; no schema change is needed or allowed. `CastRepository.toCast` maps the
row to `BookCast`:

- `analyzed = castAnalyzerVersion >= BookCastAnalyzer.VERSION` (VERSION is 4 since v1.8.1);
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

## 3. Non-fiction guard: sparse quotes in study notes (v1.7.1)

Observed on a real device: a 39-page lecture-notes PDF (*Reading Skills I*) came back as a PROSE cast of `American`,
`Major` and `Trevor`, three lines each. The quotations were genuine speech-verb attributions lifted from the stories
the notes discuss, so the fix is structural, in three layers (`VERSION` 2 → 3 re-analyses every book):

1. **Names** (`ProseScanner.acceptsName`, `CastLexicon.isNonPersonName`): a name whose every core word is in
   `nonPersonWords` (demonyms, periods, religions, compass words; EN + TR) or `studyLabels` (`Source`, `Theme`, `Week`,
   `Özet`, `Soru`…) is refused. Given names are never listed (`Christian`, `Trevor`), and ranks stay names (`Major`).
   `DramaScanner.parseCue` refuses a cue made only of `studyLabels` (`SUMMARY:`, `ÖZET:`); demonym cues stay allowed.
2. **Citations** (`ProseScanner.isCitation`): titles, terms and cited phrases are not speech, so they are neither
   dialogue nor a line the paragraph's speaker can be given. Read in order: a citing word before (`titled`, `story`,
   `as`) or, in Turkish, after (`adlı`, `olarak`); else punctuation at the end, or a speech verb / subject pronoun next
   to it, makes it speech; else a title-cased run of 2+ words, or a short phrase inside a running sentence, is cited.
3. **Conversation gate** (`BookCastAnalyzer.hasConversation` over `ProseEvidence`): `attributed >= 3` (the old
   absolute floor), `exchanges >= 1` (adjacent paragraphs with different speakers, one opening with speech; an
   unattributed speech-opening line counts as another voice), and `turns * 10,000 >= 5 * words` (speech-opening
   paragraphs with a speaker: one per 2,000 words). The lecture-notes fixture: 9 attributions, 0 exchanges, 0 turns
   in 12,567 words. The sparse-novel fixture: 32 turns in 35,168 words (9.1 per 10,000).

Tests: `core/src/test/kotlin/app/dinle/core/cast/NonFictionCastTest.kt` (fixtures in `StudyNotesFixtures.kt`) and the
v2 → v3 re-analysis cases in `app/src/test/java/app/dinle/data/cast/CastAnalysisBackfillTest.kt`. When tuning, keep the
sparse novel, the Major-and-Trevor story and the plays green, and run the full `ProseAnalysisTest` and
`CastReconcilerTest`.

## 3b. Play markup (v1.8.1)

A Standard Ebooks play marks its speakers (`<td epub:type="z3998:persona">`) and stage directions instead of printing
cues in capitals. `BookIndexer.dramaMarkup` returns that as `DramaMarkup`, keyed by block index, **beside**
`ChapterText`. Display text and segments must not change for it: bookmarks are looked up by `sentenceIndex`, so even a
same-length edit that moves a sentence boundary needs a `TEXT_PIPELINE_VERSION` bump. A chapter without speaker cells
has no markup and is scanned by its text. Tests: `StandardEbooksDramaTest`.

## 4. Pipeline-version checklist (offset-moving changes)

- [ ] `TEXT_PIPELINE_VERSION` incremented; that is the only edit to `Contracts.kt` (`qa-gate --lock-file` will flag
      it, which is expected and must be called out in the report).
- [ ] Every affected golden file updated in the same commit, and the diff explained case by case.
- [ ] `EpubImporterRemapTest` / `OffsetRemapperTest` still pass. Positions, bookmarks and quotes land on the same
      sentence.
- [ ] PDF text cache (`PdfImporter` `textDir`) rebuilds on the version mismatch; no stale-cache read.
- [ ] Cast spans are re-derived: a re-index re-queues analysis, so no old-offset span survives.
- [ ] Backup restore of older offsets: `OlderPipelineRestoreTest` passes.
