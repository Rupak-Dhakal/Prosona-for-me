# Prosona v1.6.0 — Text-Based PDF Import

**Target Version:** `v1.6.0` (`versionCode = 13`)
**Branch:** `feat/v1-6-pdf-import` (from `main` at v1.5.5)
**Scope:** import text-based PDFs next to EPUBs, read and listen to them through the unchanged text pipeline, and carry
them in `.prosona.zip` backups.

---

## 1. Preserved Invariants

* **Room:** `DinleDatabase` stays at `version = 5`. A PDF book is a normal `BookEntity` row; its `filePath` points at
  `files/books/<bookId>.pdf`. No column says "PDF": the format is the stored file's extension, and a file that comes
  from outside (SAF pick, backup staging) is routed by its magic bytes (§2).
* **Text pipeline:** `TEXT_PIPELINE_VERSION = 1`. `Contracts.kt` / `TtsContracts.kt` are not edited. `TextCleaner`,
  `Segmenter`, `SpeechNormalizer`, `BookTextSearcher` and `BookCastAnalyzer` run on PDF chapters unchanged: PDF text
  enters as `RawBlock`s and goes through `BookIndexer.assemble`, exactly like an EPUB chapter.
* **Reader:** the protected block of `ReaderScreen.kt` (hash `eba9e317c7f9e0c6`) is not touched (the file is not
  edited at all).
* **Permissions & packaging:** no `INTERNET`, no `ACCESS_NETWORK_STATE`, no storage permission (SAF only);
  `dependenciesInfo` stays disabled; the 40 bundled fonts are byte-identical; no new `.so` (PdfBox-Android is pure
  Java), so 16 KB alignment is unaffected; `scripts/fdroid-*.sh` unchanged.
* **Dependency:** one new library, `com.tom-roush:pdfbox-android:2.0.27.0` (Apache-2.0, Maven Central, latest
  release). Its transitive dependencies are BouncyCastle `bcprov`/`bcpkix`/`bcutil` `jdk15to18:1.72` (MIT, pure
  Java), which PDFBox uses for encrypted documents.

## 2. Format Detection (`:core` `app.dinle.core.format.BookFormat`)

| Signature (first 1 KiB) | Format |
|---|---|
| `%PDF-` anywhere in the first 1024 bytes (the PDF spec tolerates leading junk) | `PDF` |
| `PK\u0003\u0004` at offset 0 | `EPUB` |
| anything else | unknown → handled as EPUB (pre-1.6 behaviour: the EPUB indexer reports the failure) |

`BookFormat.ofStoredFile(file)` trusts our own `.pdf` / `.epub` names and sniffs anything else.

## 3. `:core` `app.dinle.core.pdf`

### 3.1 Models

* `PdfPageText(pageIndex, text)`: raw text of one page; lines separated by `'\n'`, an empty line marks a paragraph
  break detected by the extractor.
* `PdfOutlineEntry(title, pageIndex, level)`: flattened outline (bookmarks) in document order; `pageIndex = -1` when
  the destination cannot be resolved.
* `PdfDocumentInput(title, author, languageTag, pageCount, pages, outline)`.
* `PdfRejection { ENCRYPTED, CORRUPTED, SCANNED_OR_EMPTY }` and `PdfRejectedException(reason)`.

### 3.2 `PdfTextCleaner`

Per document:

1. **Line normalisation:** NBSP/tab → space, Latin ligatures (`ﬁ ﬂ ﬀ ﬃ ﬄ ﬅ ﬆ`) expanded, trailing/leading spaces trimmed.
2. **Page numbers:** on the first/last two non-blank lines of a page ("edge lines"), a line that is only a number
   (arabic or roman, optionally `- 12 -`, `[12]`, `Page 12`, `Sayfa 12`, `12 / 300`, `12 of 300`) is removed when the
   number is the page's own (`pageIndex + 1`) or its offset `number - pageIndex` is shared by at least two pages
   (printed numbering that starts after the front matter).
3. **Running headers/footers:** an edge line's key is its whitespace-collapsed, lowercased text, without a leading or
   trailing page number (§2 offset rule). A key with letters that occurs at the edges of **≥ 3 pages** and either on
   **≥ 25 % of pages** or as a **chain with gaps ≤ 2 pages** (alternating left/right headers) is removed from every
   edge it occurs on. "Chapter 1", "Chapter 2"… never repeat exactly, so chapter headings survive.
4. **Soft wraps → paragraphs:** lines are joined with one space. A new paragraph starts at an empty line, or when the
   previous line ends a sentence (`. ! ? … :` plus closing quotes/brackets) **and** is shorter than 75 % of the page's
   typical (90th percentile) line **and** the next line starts with an uppercase letter, digit, quote or dash.
5. **De-hyphenation:** `letter + '-'|'‐'|SOFT HYPHEN` at a line end followed by a lowercase letter is joined without
   the hyphen (`exam-`/`ple` → `example`, `kitap-`/`lık` → `kitaplık`; Turkish `ı ş ğ ç ö ü` count as lowercase). Before an
   uppercase letter or digit the hyphen stays and no space is added (`Türk-`/`Yunan` → `Türk-Yunan`). An em dash at
   a line end joins without a space. Known limit: a real compound broken at its own hyphen (`well-`/`known`) loses
   the hyphen; there is no dictionary.
6. **Short standalone lines** (no sentence punctuation, ≤ 60 chars, < 60 % of the typical line, the typical line
   floored at 40 chars so a one-line title page is not measured against itself, previous paragraph closed) stay their own paragraph (headings, verse, scene breaks). One that reads like a heading (`Chapter`, `Part`,
   `Book`, `Prologue`, `Epilogue`, `Bölüm`, `Kısım`, `Önsöz`, `Sonsöz`, `Giriş`, …, ≤ 8 words) becomes `HEADING`.
7. **Across pages (and PDFBox's own false breaks):** an unfinished paragraph (multi-line body text that does not end
   a sentence) continues into the next page's first paragraph; a paragraph that starts with a lowercase letter
   continues the one before. The hyphen rule applies at the join.
8. **Scanned / image-only detection:** after cleaning, a document with **< 32 letters** in total, or where **< 10 %
   of pages** have ≥ 16 letters, is rejected as `SCANNED_OR_EMPTY` (no OCR in v1.6).

Each paragraph finally goes through `TextCleaner.clean` (NFC, invisible chars, whitespace), like EPUB blocks.

### 3.3 `PdfChapterBuilder`

* **Outline first:** entries with a resolvable page and a non-empty title, levels 0–1 (parts and chapters), sorted by
  page; of several entries on one page the last (most specific) wins. Valid when ≥ 2 distinct start pages remain.
  Pages before the first entry become a leading `Pages 1–k` chapter. A chapter spanning more than 50 pages is split
  into 15-page parts titled `Title`, `Title (2)`, `Title (3)`… so no chapter text grows unbounded. When the first
  paragraph of an outline chapter equals its title it is marked `HEADING`.
* **Fallback:** fixed 15-page chunks: `Pages 1–15`, `Pages 16–30`, … (`Page 31` for a one-page tail). Turkish books:
  `Sayfa 1–15`.
* **Metadata:** `/Title` unless empty or a producer artefact (`Microsoft Word - …`, `*.docx`, `untitled`, …), else the
  picked file's display name, else `PDF`. `/Author` when non-empty. Language: catalog `/Lang` when EN/TR, else
  Turkish when `ı ğ ş İ Ğ Ş` make up ≥ 0.5 % of letters, else unknown (the importer defaults to EN, user-overridable).
* **Contract mapping:** each chapter is a `Chapter(index, href = "pdf:pages=a-b", title, charCount, startCharInBook)`
  whose `charCount` equals `BookIndexer.assemble(...)`'s text length (blocks joined by one `'\n'`). Empty chapters
  (image-only pages) are kept, as EPUB cover pages are; `ReadableChapters` already skips textless chapters.

### 3.4 `PdfTextStore` (derived text cache)

PDFBox is too slow to run per chapter load, and header/footer removal needs the whole document. At import the
cleaned blocks are written to `files/pdftext/<bookId>.txt` (a versioned, escaped line format: header
`prosona-pdf-text 1`, `pipeline <TEXT_PIPELINE_VERSION>`, `chapters <n>`, then `C` / `<KIND>\t<text>` lines). It is a
pure function of the PDF bytes, never backed up, and rebuilt from the PDF when it is missing or its pipeline version
differs. The last book's decoded blocks are also kept in memory, so cast analysis and whole-book search, which read
every chapter in turn, decode the file once. **Any future change to the cleaner or builder that can move offsets must bump `TEXT_PIPELINE_VERSION`**, so
`reindexIfStale` re-indexes PDF books (and their sidecars) like EPUBs.

## 4. `:app`

### 4.1 PdfBox-Android

* `PDFBoxResourceLoader.init(applicationContext)` in `DinleApp.onCreate`.
* `PdfBoxDocumentReader` (the only class that imports `com.tom_roush.*`):
  * `PDDocument.load(file)`; `InvalidPasswordException` → `ENCRYPTED`; any other failure (`IOException`,
    `RuntimeException`, `StackOverflowError`, `OutOfMemoryError`) → `CORRUPTED`.
  * An encrypted document that opens with the empty user password is accepted only if it allows content
    extraction or extraction for accessibility (TTS is exactly that), else `ENCRYPTED`.
  * `PDFTextStripper` per page (`setStartPage/EndPage`), `paragraphStart = "\n"` so PDFBox's paragraph detection
    shows up as empty lines.
  * Outline: depth-first over `PDDocumentOutline`, `findDestinationPage` → `pages.indexOf`; capped at 4096 items and
    16 levels and guarded against cyclic sibling links.
  * Cover: page 1 rendered with `PDFRenderer.renderImage(0, scale, RGB)` at ≤ 400 px on the long side, JPEG 85;
    any failure (including OOM) means no thumbnail.

### 4.2 Import (`EpubImporter` is the one import pipeline; `PdfImporter` is its PDF delegate)

* `EpubImporter` keeps the format-independent parts: SAF copy with streamed SHA-256, `contentHash` dedupe
  (`Duplicate`), pending-book rehydration, `reindexIfStale`, position remap, delete. It sniffs the copied file and
  stores it as `<id>.epub` or `<id>.pdf`.
* `PdfImporter` indexes a PDF (`PdfDocumentReader` → `PdfChapterBuilder` → sidecar + thumbnail) and serves
  `chapterText` from the sidecar. A rejection becomes `ImportResult.Rejected(PdfRejection)`; the copied file is
  deleted.
* `ChapterTextCache` routes by the stored file's format, so the reader, playback, search and cast analysis all read PDF
  chapters without knowing it.
* Pickers (Library, Now, pending-book link) accept `application/epub+zip`, `application/pdf` (and `*/*` where they
  did before; routing is by bytes, never by MIME type).
* `ReaderViewModel`: the EPUB contents tree and the EPUB cover candidates are read only for EPUB files; a PDF uses the
  flat chapter list and its page-1 thumbnail.

### 4.3 Backup & restore

* Archive entries: `books/<sha256>.epub` **or** `books/<sha256>.pdf` (strict regex; the same hash under both names is a
  `DUPLICATE_ENTRY`). The writer names each book file by its magic bytes. Caps, zip-slip and hash checks apply to PDFs
  exactly as to EPUBs.
* Backward compatibility: `.dinle.*` and v1.5.x `.prosona.zip` archives contain only `.epub` entries and restore as
  before. A v1.6 archive without PDFs is laid out exactly like a v1.5 one; one that contains PDFs is refused by v1.5.x
  (`UNSAFE_ENTRY`), as any newer format would be.
* Restore links each staged file through `rehydrateFromFile(file, hash)`, which routes by magic bytes.

### 4.4 Strings (EN/TR)

PDF errors (`library_pdf_encrypted`, `library_pdf_corrupted`, `library_pdf_scanned`), "EPUB or PDF" in the empty states
and import button, and "book files (EPUB & PDF)" in the backup and pending-book wording.

## 5. Verification

* `:core`: `PdfTextCleanerTest` (EN/TR de-hyphenation, soft wraps, paragraph breaks, headers/footers, page numbers,
  scanned rejection), `PdfChapterBuilderTest` (outline vs 15-page chunks, splitting, metadata, language, contract
  offsets), `PdfTextStoreTest`, `BookFormatTest`, `BackupArchiveTest` (mixed EPUB + PDF round trip, legacy archives).
* `:app`: `PdfImporterTest` (import, dedupe, rejections, sidecar rebuild, chapter text through `ChapterTextCache`,
  mixed backup rehydration routing).
* `./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleRelease`; release APK: no network
  permission, no new native library, 16 KB alignment, fonts verified by `scripts/verify_release_apk.py`.
* NEEDS-DEVICE: import a real text PDF, an encrypted PDF and a scanned PDF; read, listen, search; export and restore a
  `.prosona.zip` with both formats.
