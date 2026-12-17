---
name: prosona-epub-pdf-pipeline
description: >-
  Playbook for how Prosona turns a book file into offsets, segments, speakText and a voice cast. Trigger on: editing
  or debugging EPUB/PDF import (EpubImporter, PdfImporter, PdfBoxDocumentReader, BookIndexer, XhtmlBlockExtractor,
  PdfTextCleaner, PdfChapterBuilder), TextCleaner, Segmenter, SpeechNormalizer, TEXT_PIPELINE_VERSION, re-index
  and offset remap, golden fixtures under core/src/test/resources/golden, SegmentContext construction,
  LanguageProsodyRules punctuation, Turkish circumflex preservation, BookCastAnalyzer and its scanners,
  CastRepository, CastAnalysisBackfill, the 3-state Persona availability, or books.voiceCastMode; symptoms such as
  shifted highlights after an upgrade, wrong sentence splits, a lost reading position, mangled Turkish letters, a cast
  found in a non-fiction PDF, or Persona offered or greyed out wrongly. Do NOT trigger on: audio synthesis, tempo,
  pauses in the sink, PlaybackEngine, AudioTrackSink or Auto-Eco (use prosona-tts-playback); Compose layout, strings
  or TalkBack (use prosona-compose-ui-l10n); release or CI (CLAUDE.md and scripts/qa-gate.sh).
---

# Prosona EPUB / PDF / Cast Pipeline

The pipeline is **file → blocks → display text → segments → speakText → cast**. Every downstream feature keys on
display offsets: positions, bookmarks, quotes, highlights, cast spans and prosody boundaries. The governing word is
**offset-stable**. A change that moves any character or segment boundary is a pipeline-version event, never a quiet
fix. `CLAUDE.md` already locks the contracts, `:core` purity and the golden-file rule. This skill explains how to
work inside them.

## Workflow

1. **Classify the change.** Ask whether it can move a display offset or a segment boundary for any existing book
   (cleaner, extractor, line-break handling, Segmenter, PDF block joining). Done when you can answer *offset-moving*
   or *offset-neutral*, and say why.
2. **If it moves offsets**, plan the version bump before writing code: increment `TEXT_PIPELINE_VERSION`, which is
   the one permitted edit to `Contracts.kt`, and update the golden files. Then confirm the re-index path
   (`EpubImporter.reindexIfStale` → `planRemap` / `applyRemap` → `BookRepository.upsert`) carries positions,
   bookmarks and quotes. Done when the plan names each fixture that changes. If the change also needs a different
   contract shape, stop and report it (`CLAUDE.md`).
3. **Write the test first.** Use a golden case for segmentation or normalization, a `:core` unit test for cleaner,
   extractor or cast work, and `PdfBoxDocumentReaderTest` for PdfBox-facing reads. Done when the new case fails on
   the unfixed code.
4. **Run** `./gradlew :core:test` after every `:core` edit. Done when it passes, including
   `CircumflexPreservationTest`, `SegmenterEnTest`, `SegmenterTrTest`, `SpeechNormalizerTest` and
   `ProsodyPlannerTest`.
5. **Check against `references/cast-and-pipeline.md`.** Do this for any cast, Persona or `voiceCastMode` change. Done
   when every rule in its checklist holds.
6. **Report** PDF rendering, real-device import and cast-quality checks as NEEDS-DEVICE, with the command.

## Invariant 1: module and library isolation

- `:core` (`core/src/main/kotlin/app/dinle/core/`) parses EPUB XHTML, cleans PDF text, builds chapters, segments,
  normalizes and analyzes casts. It has zero `android.*` imports and zero `com.tom_roush`; check 1.3 of
  `scripts/qa-gate.sh` enforces this.
- PdfBox-Android appears only in `app/src/main/java/app/dinle/importer/PdfBoxDocumentReader.kt`, behind the
  `PdfDocumentReader` interface, plus `PDFBoxResourceLoader.init` in `app/src/main/java/app/dinle/DinleApp.kt`
  (check 1.4). New PDF logic goes into `core/src/main/kotlin/app/dinle/core/pdf/` as pure functions of
  `PdfDocumentInput`.

## Invariant 2: offsets, pipeline version and orthography

- **Display text is `ChapterText.text`.** Blocks are joined by exactly one `\n`. A `TextSegment` is `[start, end)`
  into it, never crosses a block, and is identical for both engines (`MAX_SEGMENT_CHARS` 240, `MIN_SEGMENT_CHARS`
  12).
- **`TEXT_PIPELINE_VERSION` is `2`.** It is stored per book as `Book.textVersion`. A mismatch triggers
  `reindexIfStale`, which stamps the new version only after every saved offset has moved and the position is on
  disk. A failed remap therefore retries from the old offsets on next open.
- **Order of operations** (`BookIndexer.assemble`): the cleaned block text is appended to display text. Then
  `LineBreaks.asSpaces` produces the spoken form (same length), `Segmenter.split` finds the sentences, and
  `SpeechNormalizer.normalize` writes `speakText` for each segment. `SpeechNormalizer` writes `speakText` only: it
  folds quotes, turns `—`/`–` into `", "`, and turns `…` into `...`. Display text and offsets stay untouched.
- **The prosody planner must read display text.** `speakText` has lost ellipses and dashes, so it cannot tell an
  interruption from a sentence end. `SegmentContext.of(chapter, segmentIndex)` takes `displayText` and
  `nextDisplayText` from `chapter.text.substring(...)`. It uses `chapter.blocks.getOrNull(segment.blockIndex)`, so a
  stale index or empty block list reads as body text, never a crash. Keep both properties when building a context
  anywhere else.
- **Turkish circumflexes survive `:core`.** `TextCleaner.clean` NFC-composes text, so a decomposed `a` + U+0302
  becomes one `â` and one display char. `â î û Â Î Û` must then reach display text and `speakText` unchanged
  (`CircumflexPreservationTest`). The Supertonic-only fold lives in `SherpaSupertonicEngine.kt`; see
  prosona-tts-playback. Never add it to `TextCleaner` or `SpeechNormalizer`.
- **Turkish-I**: case-fold book text with `lowercase(book.language.locale)` or the locale-invariant forms, as
  `CLAUDE.md` says. Cast name keys go through `CastNames`.
- **Punctuation rules** (`LanguageProsodyRules`) run on display text:
  - Turkish also treats a trailing `?..` / `!..` as an ellipsis (TDK style).
  - A trailing dash closes an aside only when an odd number of dashes **of the same kind** precede it.
  - A digit-flanked en dash (`1990–1995`) is a range, never an aside mark. So `1990–1995—` still ends on a pause
    dash.
  - A leading dialogue dash opens the line, not an aside.

## Invariant 3: cast analysis and the 3-state Persona contract

- `BookCastAnalyzer` (`core/src/main/kotlin/app/dinle/core/cast/BookCastAnalyzer.kt`) runs DRAMA and PROSE scanners
  over the indexer's own segments. Every span therefore lies inside one stored segment.
  - `finish()` returns DRAMA, else PROSE when `hasConversation` holds, else `BookCastAnalysis.EMPTY` (`style = null`).
  - `VERSION` is `3`. A book analysed by an older version is re-queued by `CastAnalysisBackfill`.
- `CastRepository.writeAnalysis` reconciles the analysis with user locks (`CastReconciler`) and writes the result
  whole. User-locked characters survive **every** re-analysis, including one that finds no cast.
- **Persona availability** comes from `personaAvailability(cast)` in
  `app/src/main/java/app/dinle/ui/cast/VoiceCastViewModel.kt`. It reads `analyzed`, `style` and `analyzedAt` only,
  never a character count. The state table and the `voiceCastMode` provenance rule are in
  `references/cast-and-pipeline.md`. Read it before touching either.

## Key file map

| Concern | File |
|---|---|
| Frozen contracts, `TEXT_PIPELINE_VERSION` | `core/src/main/kotlin/app/dinle/core/model/Contracts.kt` |
| Block cleaning (NFC, invisibles, whitespace) | `core/src/main/kotlin/app/dinle/core/text/TextCleaner.kt` |
| Sentence splitting | `core/src/main/kotlin/app/dinle/core/text/Segmenter.kt` |
| `speakText` | `core/src/main/kotlin/app/dinle/core/text/SpeechNormalizer.kt` |
| Old→new offset mapping | `core/src/main/kotlin/app/dinle/core/text/OffsetRemapper.kt` |
| EPUB chapter assembly | `core/src/main/kotlin/app/dinle/core/epub/BookIndexer.kt` |
| XHTML → blocks | `core/src/main/kotlin/app/dinle/core/epub/XhtmlBlockExtractor.kt` |
| PDF text cleanup and chaptering | `core/src/main/kotlin/app/dinle/core/pdf/PdfTextCleaner.kt`, `core/src/main/kotlin/app/dinle/core/pdf/PdfChapterBuilder.kt` |
| `SegmentContext` | `core/src/main/kotlin/app/dinle/core/prosody/ProsodyModels.kt` |
| Punctuation reading | `core/src/main/kotlin/app/dinle/core/prosody/LanguageProsodyRules.kt` |
| Cast detection | `core/src/main/kotlin/app/dinle/core/cast/BookCastAnalyzer.kt`, `core/src/main/kotlin/app/dinle/core/cast/ProseScanner.kt`, `core/src/main/kotlin/app/dinle/core/cast/DramaScanner.kt` |
| Import, re-index, remap | `app/src/main/java/app/dinle/importer/EpubImporter.kt`, `app/src/main/java/app/dinle/importer/PdfImporter.kt` |
| The only PdfBox class | `app/src/main/java/app/dinle/importer/PdfBoxDocumentReader.kt` |
| Cast store | `app/src/main/java/app/dinle/data/cast/CastRepository.kt` |
| Background and on-demand analysis | `app/src/main/java/app/dinle/data/cast/CastAnalysisBackfill.kt` |
| Persona availability, `setMode` | `app/src/main/java/app/dinle/ui/cast/VoiceCastViewModel.kt` |
| Re-index keeps user cast choices | `app/src/main/java/app/dinle/data/BookRepository.kt` |

## Test map

| Behaviour | Test |
|---|---|
| Segment goldens (EN/TR) | `core/src/test/kotlin/app/dinle/core/text/SegmenterEnTest.kt`, `core/src/test/kotlin/app/dinle/core/text/SegmenterTrTest.kt` + `core/src/test/resources/golden/segmenter_en.txt`, `core/src/test/resources/golden/segmenter_tr.txt` |
| Normalizer golden | `core/src/test/kotlin/app/dinle/core/text/SpeechNormalizerTest.kt` + `core/src/test/resources/golden/normalizer.txt` |
| Turkish numbers golden | `core/src/test/kotlin/app/dinle/core/text/TurkishNumbersTest.kt` + `core/src/test/resources/golden/turkish_numbers.txt` |
| Circumflex preservation | `core/src/test/kotlin/app/dinle/core/prosody/CircumflexPreservationTest.kt` |
| `SegmentContext`, dash and ellipsis rules | `core/src/test/kotlin/app/dinle/core/prosody/ProsodyPlannerTest.kt` |
| Offset remap | `core/src/test/kotlin/app/dinle/core/text/OffsetRemapperTest.kt`, `app/src/test/java/app/dinle/importer/EpubImporterRemapTest.kt` |
| PDF cleanup and chapters | `core/src/test/kotlin/app/dinle/core/pdf/PdfTextCleanerTest.kt`, `core/src/test/kotlin/app/dinle/core/pdf/PdfChapterBuilderTest.kt`, `app/src/test/java/app/dinle/importer/PdfImporterTest.kt` |
| PdfBox reads (instrumented) | `app/src/androidTest/java/app/dinle/importer/PdfBoxDocumentReaderTest.kt` |
| Cast detection | `core/src/test/kotlin/app/dinle/core/cast/ProseAnalysisTest.kt`, `core/src/test/kotlin/app/dinle/core/cast/DramaAnalysisTest.kt` |
| Cast store and Persona states | `app/src/test/java/app/dinle/data/cast/CastRepositoryTest.kt`, `app/src/test/java/app/dinle/ui/cast/VoiceCastViewModelTest.kt` |

## Verification

```bash
./gradlew :core:test
```

```bash
./gradlew :app:testDebugUnitTest --tests 'app.dinle.importer.*' --tests 'app.dinle.data.cast.*' --tests 'app.dinle.ui.cast.*'
```

`PdfBoxDocumentReaderTest` is an instrumented test: run `./gradlew :app:connectedDebugAndroidTest` on a device or
emulator (CI's Android Integration workflow runs it), or list it as NEEDS-DEVICE.

## References

- `references/cast-and-pipeline.md`: the Persona state table, the `voiceCastMode` provenance rule, the v1.7.1
  non-fiction guard (name, citation and conversation layers), and the pipeline-version checklist.
