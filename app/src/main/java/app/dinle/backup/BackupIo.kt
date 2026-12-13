package app.dinle.backup

import app.dinle.core.backup.BackupArchiveReader
import app.dinle.core.backup.BackupArchiveRules
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A plain .prosona.json over [BackupArchiveRules.MAX_MANIFEST_BYTES]: refused before it is parsed. */
class ManifestTooLargeException(limit: Long) : Exception("backup JSON over $limit bytes")

/**
 * What restore read from the chosen file, before it is decoded. [dir] is the staging dir a zip was unpacked into (its
 * EPUBs and fonts live there); null for a plain JSON file.
 */
class UnpackedBackup(val manifest: String, val epubs: Map<String, File>, val fonts: Map<String, File>, val dir: File?)

/** Small stream and time helpers for BackupRepository; pure JVM so they are unit-tested. */
object BackupIo {
    private val ISO_UTC: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)

    /** The envelope's exportedAt, e.g. "2026-12-09T12:57:00Z". */
    fun isoUtc(epochMs: Long): String = ISO_UTC.format(Instant.ofEpochMilli(epochMs))

    /**
     * Reads up to [n] bytes without consuming them: [input] must support mark/reset (a BufferedInputStream). Returns
     * the bytes actually read, which is fewer than [n] only for a shorter file.
     */
    fun peek(input: InputStream, n: Int): ByteArray {
        require(input.markSupported()) { "peek needs mark/reset" }
        input.mark(n)
        val buf = ByteArray(n)
        var read = 0
        try {
            while (read < n) {
                val r = input.read(buf, read, n - read)
                if (r < 0) break
                read += r
            }
        } finally {
            input.reset()
        }
        return buf.copyOf(read)
    }

    /**
     * Deletes every entry of the restore staging [root] whose name is not in [live] (the dirs of previews still
     * waiting for an answer). At app start nothing is live: a preview never outlives its process.
     */
    fun removeStagingExcept(root: File, live: Set<String>) {
        root.listFiles()?.filter { it.name !in live }?.forEach { it.deleteRecursively() }
    }

    /** UTF-8 text of [input], refusing more than [maxBytes] bytes as it reads (never trusts a declared size). */
    fun readTextCapped(input: InputStream, maxBytes: Long = BackupArchiveRules.MAX_MANIFEST_BYTES): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) throw ManifestTooLargeException(maxBytes)
            out.write(buf, 0, n)
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    /**
     * Reads a chosen backup by its header bytes, never by its name or MIME type: a `.prosona.json`/`.prosona.zip` and a
     * Dinle-era `.dinle.json`/`.dinle.zip` take the same path. [newStagingDir] is called only for a zip, before
     * anything is written, so the caller can clean it up if reading fails. [stream] must support mark/reset.
     */
    fun unpack(stream: InputStream, newStagingDir: () -> File): UnpackedBackup {
        val header = peek(stream, BackupSniff.HEADER_BYTES)
        if (!BackupSniff.isZip(header, header.size)) {
            return UnpackedBackup(readTextCapped(stream), emptyMap(), emptyMap(), dir = null)
        }
        val dir = newStagingDir()
        val archive = BackupArchiveReader.read(stream, dir)
        return UnpackedBackup(archive.manifestJson, archive.epubs, archive.fonts, dir)
    }
}
