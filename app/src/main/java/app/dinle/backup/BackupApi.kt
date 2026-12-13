package app.dinle.backup

import android.net.Uri

/*
 * v1.3 Wave 2 contract between the backup repository (implements [BackupService]) and the Backup screen (calls it).
 * Spec §8.1. Every call is main-safe: implementations switch to Dispatchers.IO themselves.
 */

/** Why an export or a restore stopped. The screen maps each to one string (backup_error_*). */
enum class BackupError {
    /** Not JSON/ZIP we understand, or `format` is not app.dinle.backup. */
    NOT_A_BACKUP,

    /** schemaVersion is newer than this app reads. */
    SCHEMA_TOO_NEW,

    /** payloadSha256 does not match the data. */
    INTEGRITY_FAILED,

    /** Valid JSON, but a required field is missing or has the wrong type. */
    MALFORMED,

    /** Zip-slip, an unknown entry, a directory, or a duplicate entry. */
    UNSAFE_ARCHIVE,

    /** Over 50 MB of manifest, 200 MB for one EPUB, or 2,000 entries. */
    TOO_LARGE,

    /** An archived EPUB's SHA-256 differs from its entry name. */
    EPUB_MISMATCH,

    /** v1.4: an archived custom font's SHA-256 differs from its entry name. */
    FONT_MISMATCH,

    /** The output could not be written (export). */
    EXPORT_FAILED,

    /** Anything else during restore; the transaction rolled back and nothing changed. */
    RESTORE_FAILED,
}

/** What an export wrote. */
data class ExportSummary(
    val books: Int,
    val epubs: Int,
    val bookmarks: Int,
    val sessions: Int,
    val rules: Int,
    /** Books skipped because their EPUB could not be read for hashing (v1.0–v1.2 rows with a missing file). */
    val skippedBooks: Int,
    /** v1.4: custom font files written into a .prosona.zip; always 0 for a .prosona.json (it carries metadata only). */
    val fonts: Int = 0,
)

sealed interface ExportResult {
    data class Done(val summary: ExportSummary) : ExportResult
    data class Failed(val error: BackupError) : ExportResult
}

/**
 * The pre-confirmation card's numbers. [token] names the staged restore (parsed envelope plus any staged EPUBs) that
 * the repository holds until [BackupService.applyRestore] or [BackupService.discard].
 */
data class RestorePreview(
    val token: String,
    val exportedAtEpochMs: Long,
    val appVersion: String,
    val books: Int,
    val epubs: Int,
    /** Bookmarks and quotes together. */
    val bookmarks: Int,
    val sessions: Int,
    val rules: Int,
    /** Preferences, reader preferences (v1.4) or both: what "Also restore preferences" would write. */
    val hasPreferences: Boolean,
    /** v1.4: custom font files staged from a .prosona.zip; 0 for a .prosona.json, which never carries font files. */
    val fonts: Int = 0,
)

sealed interface PrepareResult {
    data class Ready(val preview: RestorePreview) : PrepareResult
    data class Rejected(val error: BackupError) : PrepareResult
}

/** Spec §8.1 result summary. */
data class RestoreSummary(
    /** Backup books now readable on this phone: matched a present book, or rehydrated from the archive. */
    val booksLinked: Int,
    /** Backup books that are now, or still, waiting for their EPUB. */
    val booksPending: Int,
    val bookmarksAdded: Int,
    val sessionsAdded: Int,
    val rulesAdded: Int,
    /** v1.4: staged fonts adopted as new custom fonts (already present or refused ones are not counted). */
    val fontsAdded: Int = 0,
)

sealed interface RestoreResult {
    data class Done(val summary: RestoreSummary) : RestoreResult
    data class Failed(val error: BackupError) : RestoreResult
}

interface BackupService {
    /** The sum of the present EPUB files' sizes: the estimate shown beside "Include EPUB files". */
    suspend fun estimateEpubBytes(): Long

    /** Writes a .prosona.json ([includeEpubs] false) or a .prosona.zip to the SAF document [target]. */
    suspend fun export(target: Uri, includeEpubs: Boolean): ExportResult

    /** Reads, validates and stages [source] (JSON or ZIP, detected by its header bytes), changing nothing. */
    suspend fun prepareRestore(source: Uri): PrepareResult

    /**
     * Pauses playback and flushes the saved place, merges in one Room transaction, then links the staged EPUBs and
     * adopts the staged fonts. Writes preferences only if [restorePreferences]. Always releases the staging, success
     * or not.
     */
    suspend fun applyRestore(token: String, restorePreferences: Boolean): RestoreResult

    /** Drops a staged restore the user cancelled. Safe to call twice. */
    suspend fun discard(token: String)
}
