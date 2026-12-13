package app.dinle.backup

import android.util.Log
import app.dinle.core.backup.ArchiveFontFile
import app.dinle.core.backup.BackupCustomFont
import app.dinle.fonts.CustomFont
import app.dinle.fonts.CustomFontRepository
import app.dinle.fonts.FontImportResult
import kotlinx.coroutines.CancellationException
import java.io.File

/**
 * v1.4 spec §7: custom fonts in a backup, composed from [CustomFontRepository]'s public API only (the repository owns
 * `filesDir/fonts/` and its index; this file never writes there itself).
 */
object FontBackup {
    private const val TAG = "FontBackup"

    /** The backup's font list: metadata only, without the device-local addedAt. One row per sha256. */
    fun toBackup(fonts: List<CustomFont>): List<BackupCustomFont> =
        fonts.distinctBy { it.sha256 }.map { BackupCustomFont(it.sha256, it.displayName, it.ext, it.byteSize) }

    /**
     * The font files a .prosona.zip carries. A font whose file has gone missing is left out of the archive (and stays
     * in the JSON list, so its name and a `custom:` font id still travel) rather than failing the whole export.
     */
    fun archiveFiles(fonts: List<CustomFont>, fileFor: (CustomFont) -> File): List<ArchiveFontFile> =
        fonts.distinctBy { it.sha256 }.mapNotNull { font ->
            val file = fileFor(font)
            if (file.isFile && file.canRead()) {
                ArchiveFontFile(font.sha256, font.ext, file)
            } else {
                Log.w(TAG, "font ${font.sha256.take(8)} has no readable file; left out of the archive")
                null
            }
        }

    /** The backup's name for [sha256], or "Font <sha8>" for a staged file the manifest does not list. */
    fun displayNameFor(sha256: String, listed: List<BackupCustomFont>): String =
        listed.firstOrNull { it.sha256 == sha256 }?.displayName ?: "Font ${sha256.take(8)}"

    /**
     * Restore (spec §7.2): hands every staged font to [CustomFontRepository.adoptVerified], which runs the full
     * validator and dedupes by SHA-256. Returns how many were newly added. A refused or failing font is skipped and
     * logged, never fatal: by now the Room merge is committed and the restore as a whole has succeeded. The staged
     * files are left in place for the staging release to delete.
     */
    suspend fun adopt(staged: Map<String, File>, listed: List<BackupCustomFont>, repository: CustomFontRepository): Int {
        var added = 0
        for ((sha, file) in staged) {
            val result = try {
                repository.adoptVerified(file, displayNameFor(sha, listed))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "font ${sha.take(8)} not restored", e)
                continue
            }
            when (result) {
                is FontImportResult.Added -> added++
                is FontImportResult.AlreadyPresent -> Unit
                is FontImportResult.Rejected -> Log.w(TAG, "font ${sha.take(8)} refused: ${result.reason}")
            }
        }
        return added
    }

    /** The sha256 of every custom font usable on this device now: listed in the index and its file present. */
    fun presentShas(repository: CustomFontRepository): Set<String> =
        repository.fontsSnapshot().filter { repository.fileFor(it).isFile }.mapTo(HashSet()) { it.sha256 }
}
