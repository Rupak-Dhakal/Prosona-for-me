package app.dinle.backup

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import androidx.room.withTransaction
import app.dinle.core.backup.BackupArchiveException
import app.dinle.core.backup.BackupArchiveWriter
import app.dinle.core.backup.BackupCodec
import app.dinle.core.backup.BackupDecodeResult
import app.dinle.core.backup.BackupEnvelope
import app.dinle.core.backup.BackupFormat
import app.dinle.core.tts.PlaybackStatus
import app.dinle.core.tts.PlaybackController
import app.dinle.data.ContentHashBackfill
import app.dinle.data.PositionRepository
import app.dinle.data.SettingsRepository
import app.dinle.data.db.DinleDatabase
import app.dinle.fonts.CustomFontRepository
import app.dinle.importer.EpubImporter
import app.dinle.playback.endSessionFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.UUID

/**
 * v1.3 backup and restore (spec §5–§7). Export snapshots Room and Settings into a .prosona.json or .prosona.zip;
 * restore stages and validates first ([prepareRestore], changing nothing), then merges in one Room transaction and
 * links the staged book files ([applyRestore]). v1.6 (spec §4.3): a book file is an EPUB or a PDF; the archive names
 * each by its bytes and [EpubImporter.rehydrateFromFile] routes each staged one by its bytes, so nothing here asks. SAF only: every byte goes through [contentResolver] on the Uri the user
 * picked. One [mutex] serializes export, prepare, apply and discard. v1.4 (spec §7) adds the reader preferences and the
 * custom fonts of [fontRepository]: listed in every backup, their files carried in a .prosona.zip.
 */
class BackupRepository(
    private val contentResolver: ContentResolver,
    cacheDir: File,
    private val database: DinleDatabase,
    private val epubImporter: EpubImporter,
    private val contentHashBackfill: ContentHashBackfill,
    private val settingsRepository: SettingsRepository,
    private val fontRepository: CustomFontRepository,
    private val positionRepository: PositionRepository,
    private val playback: PlaybackController,
    private val appVersion: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val restoreTransaction: RestoreTransaction = RestoreTransaction(database),
) : BackupService {

    /**
     * A validated restore waiting for the user's confirmation. [dir] is null for a plain JSON file. Staged [fonts] live
     * in `dir/fonts/`, so releasing [dir] (and the app-start cleanup of the staging root) covers them too.
     */
    private class Staged(val envelope: BackupEnvelope, val epubs: Map<String, File>, val fonts: Map<String, File>, val dir: File?)

    private val stagingRoot = File(cacheDir, STAGING_DIR)
    private val mutex = Mutex()
    private val staged = HashMap<String, Staged>()

    override suspend fun estimateEpubBytes(): Long = withContext(Dispatchers.IO) {
        database.backupDao().presentBooks().sumOf { b ->
            b.filePath.takeIf { it.isNotEmpty() }?.let(::File)?.takeIf { it.isFile && it.canRead() }?.length() ?: 0L
        }
    }

    // ---- export ----

    override suspend fun export(target: Uri, includeEpubs: Boolean): ExportResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                exportLocked(target, includeEpubs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "export failed", e)
                ExportResult.Failed(BackupError.EXPORT_FAILED)
            }
        }
    }

    private suspend fun exportLocked(target: Uri, includeEpubs: Boolean): ExportResult {
        contentHashBackfill.run()
        // One read transaction: the rows are a consistent picture even if a position write lands meanwhile.
        val rows = database.withTransaction { database.backupDao().readRows() }
        val settings = settingsRepository.settings.first()
        val fonts = fontRepository.fontsSnapshot()
        val snapshot = BackupSnapshot.toBackupData(
            rows,
            PreferencesBackup.toBackup(settings),
            readerPreferences = PreferencesBackup.toReaderBackup(settings),
            // Listed in both formats: a .prosona.json restore can then at least name the font it cannot bring.
            customFonts = FontBackup.toBackup(fonts),
        )
        // Every present book file, EPUB or (v1.6) PDF: the writer names each entry by the file's bytes.
        val epubs: List<Pair<String, File>> = if (!includeEpubs) {
            emptyList()
        } else {
            rows.books.asSequence()
                .filter { it.contentHash != null && !it.epubMissing && it.filePath.isNotEmpty() }
                .map { it.contentHash!! to File(it.filePath) }
                .filter { (_, file) -> file.isFile && file.canRead() }
                // A duplicate entry would make the archive unreadable (DUPLICATE_ENTRY).
                .distinctBy { it.first }
                .toList()
        }
        val fontFiles = if (includeEpubs) FontBackup.archiveFiles(fonts, fontRepository::fileFor) else emptyList()
        val now = clock()
        val json = BackupCodec.encode(
            BackupEnvelope(
                appVersion = appVersion,
                exportedAt = BackupIo.isoUtc(now),
                exportedAtEpochMs = now,
                includesEpubs = includeEpubs,
                data = snapshot.data,
            ),
        )
        openOutput(target).use { out ->
            if (includeEpubs) BackupArchiveWriter.write(out, json, epubs, fontFiles) else out.write(json.toByteArray(Charsets.UTF_8))
            out.flush()
        }
        val data = snapshot.data
        return ExportResult.Done(
            ExportSummary(
                books = data.books.size,
                epubs = epubs.size,
                bookmarks = data.bookmarks.size,
                sessions = data.readingSessions.size,
                rules = data.pronunciationRules.size,
                skippedBooks = snapshot.skippedBooks,
                fonts = fontFiles.size,
            ),
        )
    }

    /** "wt" truncates an existing document; some providers only know "w". */
    private fun openOutput(target: Uri): OutputStream {
        val stream = try {
            contentResolver.openOutputStream(target, "wt")
        } catch (e: Exception) {
            if (e is SecurityException) throw e
            Log.w(TAG, "mode wt refused; falling back to w", e)
            contentResolver.openOutputStream(target, "w")
        }
        return stream ?: throw IOException("no output stream for the chosen document")
    }

    // ---- restore: prepare ----

    override suspend fun prepareRestore(source: Uri): PrepareResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            removeLeftoverStaging()
            var dir: File? = null
            var kept = false
            try {
                val result = prepareLocked(source) { File(stagingRoot, UUID.randomUUID().toString()).also { dir = it } }
                kept = result is PrepareResult.Ready
                result
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupArchiveException) {
                Log.w(TAG, "archive refused: ${e.reason}: ${e.message}")
                PrepareResult.Rejected(BackupErrors.from(e.reason))
            } catch (e: ManifestTooLargeException) {
                PrepareResult.Rejected(BackupError.TOO_LARGE)
            } catch (e: Exception) {
                Log.w(TAG, "cannot read the chosen file as a backup", e)
                PrepareResult.Rejected(BackupError.NOT_A_BACKUP)
            } finally {
                if (!kept) dir?.deleteRecursively()
            }
        }
    }

    private fun prepareLocked(source: Uri, newStagingDir: () -> File): PrepareResult {
        val input = contentResolver.openInputStream(source) ?: return PrepareResult.Rejected(BackupError.NOT_A_BACKUP)
        val unpacked = BufferedInputStream(input).use { stream -> BackupIo.unpack(stream, newStagingDir) }
        val epubs = unpacked.epubs
        val envelope = when (val decoded = BackupCodec.decode(unpacked.manifest)) {
            is BackupDecodeResult.Rejected -> {
                Log.w(TAG, "backup refused: ${decoded.reason}: ${decoded.detail}")
                return PrepareResult.Rejected(BackupErrors.from(decoded.reason))
            }
            is BackupDecodeResult.Ok -> decoded.envelope
        }
        // An EPUB the manifest does not name has no row to link to: drop it now.
        val known = envelope.data.books.mapTo(HashSet()) { it.contentHash }
        val kept = epubs.filter { (hash, file) -> (hash in known).also { if (!it) file.delete() } }

        val token = UUID.randomUUID().toString()
        // Every staged font is kept, listed or not: it is a verified file the user chose to restore, and adoption
        // validates it again before it is used (an unlisted one gets a fallback name).
        staged[token] = Staged(envelope, kept, unpacked.fonts, unpacked.dir)
        val data = envelope.data
        return PrepareResult.Ready(
            RestorePreview(
                token = token,
                exportedAtEpochMs = envelope.exportedAtEpochMs,
                appVersion = envelope.appVersion,
                books = data.books.distinctBy { it.contentHash }.size,
                epubs = kept.size,
                bookmarks = data.bookmarks.size,
                sessions = data.readingSessions.size,
                rules = data.pronunciationRules.size,
                hasPreferences = data.preferences != null || data.readerPreferences != null,
                fonts = unpacked.fonts.size,
            ),
        )
    }

    /** Staging dirs no live token owns: leftovers of a crash or a killed process. */
    private fun removeLeftoverStaging() {
        BackupIo.removeStagingExcept(stagingRoot, staged.values.mapNotNullTo(HashSet()) { it.dir?.name })
    }

    /**
     * App start (spec §7): a process killed while a preview waited never reached its finally block, so its staged
     * EPUBs (possibly gigabytes) would sit in the cache until the next restore. Under [mutex], so a restore the user
     * has already started keeps its own staging.
     */
    suspend fun cleanStaging() {
        mutex.withLock { withContext(Dispatchers.IO) { removeLeftoverStaging() } }
    }

    // ---- restore: apply ----

    override suspend fun applyRestore(token: String, restorePreferences: Boolean): RestoreResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            val s = staged.remove(token) ?: return@withContext RestoreResult.Failed(BackupError.RESTORE_FAILED)
            try {
                applyLocked(s, restorePreferences)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Thrown inside the transaction: Room rolled every table back.
                Log.e(TAG, "restore failed; nothing was changed", e)
                RestoreResult.Failed(BackupError.RESTORE_FAILED)
            } finally {
                s.dir?.deleteRecursively()
            }
        }
    }

    private suspend fun applyLocked(s: Staged, restorePreferences: Boolean): RestoreResult {
        // Spec §2: PlaybackEngine must not write a position mid-transaction. Only the public controller is used.
        pausePlayback()
        positionRepository.flush()
        contentHashBackfill.run()

        // v1.6.2: a backup from an older text pipeline is merged in this device's offsets for every book already
        // re-indexed here; otherwise its bookmarks would duplicate the remapped local ones (see BackupOffsetTranslator).
        val outcome = epubImporter.mergeWithLocalOffsets(s.envelope.data) { restoreTransaction.merge(it) }
        endReplacedSession(PlanApplier.replacedPlaces(outcome.plan))

        // After the commit: link each staged book file (EPUB or PDF) whose book is now pending. A failure leaves that
        // book pending.
        val pendingHashes = database.backupDao().books()
            .filter { it.epubMissing && it.contentHash != null }
            .mapTo(HashSet()) { it.contentHash!! }
        for ((hash, file) in s.epubs) {
            if (hash !in pendingHashes) continue
            try {
                if (!epubImporter.rehydrateFromFile(file, hash)) Log.w(TAG, "staged EPUB for ${BackupFormat.bookIdFor(hash)} not linked")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "linking the staged EPUB for ${BackupFormat.bookIdFor(hash)} failed; the book stays pending", e)
            }
        }

        // v1.4 spec §7.2: outside the Room transaction, after the commit, so a font never holds the database open.
        // Before the preferences, so a restored `custom:` font id finds its font.
        val fontsAdded = FontBackup.adopt(s.fonts, s.envelope.data.customFonts, fontRepository)

        val preferences = outcome.plan.preferences
        // MergePlan carries only the v1.3 preferences; the v1.4 reader ones come straight from the decoded data.
        val readerPreferences = s.envelope.data.readerPreferences
        if (restorePreferences && (preferences != null || readerPreferences != null)) {
            try {
                val customFontShas = if (readerPreferences != null) FontBackup.presentShas(fontRepository) else emptySet()
                settingsRepository.update { current ->
                    var next = current
                    if (preferences != null) next = PreferencesBackup.applyPreferences(next, preferences)
                    if (readerPreferences != null) next = PreferencesBackup.applyReaderPreferences(next, readerPreferences, customFontShas)
                    next
                }
            } catch (e: IOException) {
                // The merge is committed; the restore as a whole still succeeded.
                Log.w(TAG, "preferences not restored", e)
            }
        }

        val backupHashes = s.envelope.data.books.mapTo(HashSet()) { it.contentHash }
        val rows = database.backupDao().books().filter { it.contentHash in backupHashes }
        return RestoreResult.Done(
            RestoreSummary(
                booksLinked = rows.count { !it.epubMissing },
                booksPending = rows.count { it.epubMissing },
                bookmarksAdded = outcome.counts.bookmarksAdded,
                sessionsAdded = outcome.counts.sessionsAdded,
                rulesAdded = outcome.counts.rulesAdded,
                fontsAdded = fontsAdded,
            ),
        )
    }

    /** The actor lives on Main.immediate; pause there, then wait (bounded) until it has left the active states. */
    private suspend fun pausePlayback() {
        if (playback.state.value.status !in ACTIVE) return
        withContext(Dispatchers.Main) { playback.pause() }
        withTimeoutOrNull(PAUSE_WAIT_MS) { playback.state.first { it.status !in ACTIVE } }
    }

    /**
     * A session still loaded (paused, say) on a book whose saved place the merge just replaced would write its own,
     * older place back on Resume. End it, so the next Play starts from the restored place. Stopping writes no place:
     * the engine saves only on audible sentences, and the pause above already flushed the last one.
     */
    private suspend fun endReplacedSession(replacedHashes: Set<String>) {
        val loaded = playback.state.value.bookId ?: return
        if (replacedHashes.isEmpty()) return
        val hash = database.backupDao().books().firstOrNull { it.id == loaded.value }?.contentHash ?: return
        if (hash in replacedHashes) playback.endSessionFor(loaded)
    }

    // ---- discard ----

    override suspend fun discard(token: String) {
        mutex.withLock {
            val s = staged.remove(token) ?: return@withLock
            withContext(Dispatchers.IO) { s.dir?.deleteRecursively() }
        }
    }

    private companion object {
        const val TAG = "BackupRepository"
        const val STAGING_DIR = "restore_staging"
        const val PAUSE_WAIT_MS = 2_000L
        val ACTIVE: Set<PlaybackStatus> = setOf(PlaybackStatus.PREPARING, PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING)
    }
}
