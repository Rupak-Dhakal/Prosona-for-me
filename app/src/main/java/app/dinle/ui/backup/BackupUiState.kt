package app.dinle.ui.backup

import androidx.annotation.StringRes
import app.dinle.R
import app.dinle.backup.BackupError
import app.dinle.backup.ExportSummary
import app.dinle.backup.RestorePreview
import app.dinle.backup.RestoreSummary
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Where the export stands. A finished one stays on screen until the next export or until the page is left. */
sealed interface ExportPhase {
    data object Idle : ExportPhase
    data object Busy : ExportPhase
    data class Done(val summary: ExportSummary) : ExportPhase
    data class Failed(val error: BackupError) : ExportPhase
}

/** Spec §8.1: pick → read and validate → preview (nothing changed yet) → restore → summary. */
sealed interface RestorePhase {
    data object Idle : RestorePhase
    data object Reading : RestorePhase
    data class Preview(val preview: RestorePreview, val restorePrefs: Boolean = true) : RestorePhase
    data object Restoring : RestorePhase
    data class Result(val summary: RestoreSummary) : RestorePhase
    data class Failed(val error: BackupError) : RestorePhase
}

data class BackupUiState(
    val includeEpubs: Boolean = false,
    /** The EPUB files' total size, once estimated; null while unknown. */
    val epubBytes: Long? = null,
    val export: ExportPhase = ExportPhase.Idle,
    val restore: RestorePhase = RestorePhase.Idle,
) {
    /** An export or a restore is running; the other action waits, so the two never race on the database. */
    val working: Boolean
        get() = export == ExportPhase.Busy || restore == RestorePhase.Reading || restore == RestorePhase.Restoring

    val canExport: Boolean get() = !working

    /** A preview waits for an answer, so a second file cannot be picked over it. */
    val canPickRestore: Boolean get() = !working && restore !is RestorePhase.Preview
}

/** One string per [BackupError]; the screen never shows a raw reason. */
@StringRes
fun backupErrorText(error: BackupError): Int = when (error) {
    BackupError.NOT_A_BACKUP -> R.string.backup_error_not_backup
    BackupError.SCHEMA_TOO_NEW -> R.string.backup_error_schema_too_new
    BackupError.INTEGRITY_FAILED -> R.string.backup_error_integrity
    BackupError.MALFORMED -> R.string.backup_error_malformed
    BackupError.UNSAFE_ARCHIVE -> R.string.backup_error_unsafe_archive
    BackupError.TOO_LARGE -> R.string.backup_error_too_large
    BackupError.EPUB_MISMATCH -> R.string.backup_error_epub_mismatch
    BackupError.FONT_MISMATCH -> R.string.backup_error_font_mismatch
    BackupError.EXPORT_FAILED -> R.string.backup_error_export
    BackupError.RESTORE_FAILED -> R.string.backup_error_restore
}

/**
 * The supporting text under "Include EPUB files": the size estimate when known, then (v1.4) the reminder that the
 * archive also carries the custom fonts, so the user knows what the .prosona.zip choice adds beyond the books.
 */
fun includeEpubsDetail(sizeText: String?, fontsHint: String): String = listOfNotNull(sizeText, fontsHint).joinToString("\n")

/** The preview card's optional rows: each appears only when the backup has something of that kind. */
fun RestorePreview.showsEpubs(): Boolean = epubs > 0

fun RestorePreview.showsFonts(): Boolean = fonts > 0

/** The summary's custom-font row appears only when a font was actually added. */
fun RestoreSummary.showsFonts(): Boolean = fontsAdded > 0

/** The file name's date stamp: machine text, so Locale.ROOT (no locale digits or calendar leak in). */
fun backupFileDate(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("yyyyMMdd", Locale.ROOT))

/** The suggested file name's resource: the extension follows the format. */
@StringRes
fun backupFileNameRes(includeEpubs: Boolean): Int =
    if (includeEpubs) R.string.backup_file_name_zip else R.string.backup_file_name_json

/** SAF CreateDocument types: one launcher per format, since the contract fixes its MIME type when built. */
const val BACKUP_JSON_MIME: String = "application/json"
const val BACKUP_ZIP_MIME: String = "application/zip"

/** OpenDocument types: providers label .prosona.* and Dinle-era .dinle.* files inconsistently; restore sniffs bytes. */
val RESTORE_MIME_TYPES: Array<String> = arrayOf("application/json", "application/zip", "application/octet-stream", "*/*")
