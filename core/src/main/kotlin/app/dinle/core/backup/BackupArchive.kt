package app.dinle.core.backup

import app.dinle.core.format.BookFormat
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/*
 * The `.prosona.zip` container, laid out like a Dinle-era `.dinle.zip` (spec §7): manifest.json first, then
 * books/<contentHash>.epub (v1.6: or books/<contentHash>.pdf), then (v1.4 spec §7.2) fonts/<sha256>.<ext>. The reader
 * treats the file as hostile: a strict name whitelist (zip-slip), caps on bytes actually decompressed (zip bombs:
 * entry.size is the attacker's claim), and a streamed SHA-256 check of every book file and font against its name.
 * An archive without PDFs is laid out exactly as a v1.3–v1.5 one, so older archives and older readers still agree.
 */

object BackupArchiveRules {
    const val MAX_MANIFEST_BYTES: Long = 50L * 1024 * 1024
    const val MAX_EPUB_BYTES: Long = 200L * 1024 * 1024
    const val MAX_ENTRIES: Int = 2_000

    private val EPUB_NAME: Regex = Regex("^books/([0-9a-f]{64})\\.epub$")

    /** v1.6 spec §4.3: a text PDF book, under the same caps and checks as an EPUB. */
    private val PDF_NAME: Regex = Regex("^books/([0-9a-f]{64})\\.pdf$")

    /** v1.4: only these two extensions, lowercase; any other name under fonts/ is as unsafe as an unknown entry. */
    private val FONT_NAME: Regex = Regex("^fonts/([0-9a-f]{64})\\.(ttf|otf)$")

    fun epubEntryName(contentHash: String): String = "books/$contentHash.epub"

    fun pdfEntryName(contentHash: String): String = "books/$contentHash.pdf"

    /** v1.6: the entry name of a book file in [format] (EPUB for a file of unknown format, as before v1.6). */
    fun bookEntryName(contentHash: String, format: BookFormat?): String =
        if (format == BookFormat.PDF) pdfEntryName(contentHash) else epubEntryName(contentHash)

    fun fontEntryName(sha256: String, ext: String): String = "fonts/$sha256.$ext"

    /** Null: the name is not allowed. Exact matches only, so "..", absolute paths and backslashes never pass. */
    fun classify(name: String): ArchiveEntry? {
        if (name == BackupFormat.MANIFEST_ENTRY) return ArchiveEntry.Manifest
        EPUB_NAME.matchEntire(name)?.let { return ArchiveEntry.Epub(it.groupValues[1]) }
        PDF_NAME.matchEntire(name)?.let { return ArchiveEntry.Pdf(it.groupValues[1]) }
        FONT_NAME.matchEntire(name)?.let { return ArchiveEntry.Font(it.groupValues[1], it.groupValues[2]) }
        return null
    }
}

sealed interface ArchiveEntry {
    data object Manifest : ArchiveEntry
    data class Epub(val contentHash: String) : ArchiveEntry

    /** v1.6: a PDF book file, named by the SHA-256 of its bytes (its contentHash). */
    data class Pdf(val contentHash: String) : ArchiveEntry

    /** v1.4: a custom font file, named by the SHA-256 of its bytes; [ext] is `ttf` or `otf`. */
    data class Font(val sha256: String, val ext: String) : ArchiveEntry
}

/**
 * [HASH_MISMATCH] is a book file (EPUB or PDF) whose bytes do not hash to its name; [FONT_MISMATCH] is the same for a font, kept apart
 * so the screen can say which kind of file is damaged.
 */
enum class ArchiveRejection {
    UNSAFE_ENTRY, TOO_LARGE, TOO_MANY_ENTRIES, MANIFEST_MISSING, DUPLICATE_ENTRY, HASH_MISMATCH, FONT_MISMATCH, CORRUPT,
}

class BackupArchiveException(val reason: ArchiveRejection, message: String) : Exception(message)

/**
 * contentHash → staged book file, and (v1.4) font sha256 → staged font under `<stagingDir>/fonts/`. Every file lives
 * inside the staging dir, so deleting that dir releases all of them. [epubs] keeps its pre-1.6 name but holds every
 * book file: `<hash>.epub` or (v1.6) `<hash>.pdf`, routed by its bytes when it is linked.
 */
data class StagedArchive(
    val manifestJson: String,
    val epubs: Map<String, File>,
    val fonts: Map<String, File> = emptyMap(),
)

/** A custom font to archive as fonts/<sha256>.<ext>. [sha256] must be the SHA-256 of [file]'s bytes. */
data class ArchiveFontFile(val sha256: String, val ext: String, val file: File)

/** The reader's caps; tests shrink them so they need no 200 MB fixtures. */
internal data class ArchiveLimits(
    val maxManifestBytes: Long = BackupArchiveRules.MAX_MANIFEST_BYTES,
    val maxEpubBytes: Long = BackupArchiveRules.MAX_EPUB_BYTES,
    val maxFontBytes: Long = BackupFormat.FONT_MAX_BYTES,
    val maxEntries: Int = BackupArchiveRules.MAX_ENTRIES,
)

private const val BUFFER_BYTES: Int = 64 * 1024

object BackupArchiveWriter {

    /**
     * Writes manifest.json first (DEFLATED), then each book file STORED as books/<hash>.epub, or (v1.6) as
     * books/<hash>.pdf when its bytes say PDF, then each font STORED as
     * fonts/<sha256>.<ext>: EPUBs are already zips and fonts are mostly compressed tables, so deflating them again costs
     * time and saves little. STORED needs CRC32 and size up front, hence a first pass over each file. Finishes the zip
     * but does not close [out]. [onBytes] reports cumulative EPUB and font bytes written. A second font with the same
     * sha256 is left out: the reader refuses an archive that names one font twice.
     */
    fun write(
        out: OutputStream,
        manifestJson: String,
        epubs: List<Pair<String, File>>,
        fonts: List<ArchiveFontFile> = emptyList(),
        onBytes: (Long) -> Unit = {},
    ) {
        epubs.forEach { (hash, _) -> require(BackupFormat.CONTENT_HASH.matches(hash)) { "bad content hash: $hash" } }
        fonts.forEach { f ->
            require(BackupFormat.CONTENT_HASH.matches(f.sha256)) { "bad font hash: ${f.sha256}" }
            require(f.ext in BackupFormat.FONT_EXTENSIONS) { "bad font extension: ${f.ext}" }
        }
        val zip = ZipOutputStream(out)
        zip.setMethod(ZipOutputStream.DEFLATED)
        zip.putNextEntry(ZipEntry(BackupFormat.MANIFEST_ENTRY))
        zip.write(manifestJson.toByteArray(Charsets.UTF_8))
        zip.closeEntry()

        val buf = ByteArray(BUFFER_BYTES)
        var written = 0L
        val report: (Int) -> Unit = { n ->
            written += n
            onBytes(written)
        }
        for ((hash, file) in epubs) {
            writeStored(zip, BackupArchiveRules.bookEntryName(hash, BookFormat.sniff(file)), file, buf, report)
        }
        for (font in fonts.distinctBy { it.sha256 }) {
            writeStored(zip, BackupArchiveRules.fontEntryName(font.sha256, font.ext), font.file, buf, report)
        }
        zip.finish()
        out.flush()
    }

    private fun writeStored(zip: ZipOutputStream, name: String, file: File, buf: ByteArray, onChunk: (Int) -> Unit) {
        val crc = CRC32()
        var size = 0L
        FileInputStream(file).use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                crc.update(buf, 0, n)
                size += n
            }
        }
        val entry = ZipEntry(name).apply {
            method = ZipEntry.STORED
            this.size = size
            compressedSize = size
            this.crc = crc.value
        }
        zip.putNextEntry(entry)
        FileInputStream(file).use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                zip.write(buf, 0, n)
                onChunk(n)
            }
        }
        zip.closeEntry()
    }
}

object BackupArchiveReader {

    /**
     * Streams [input]; the first entry must be manifest.json; each EPUB goes to stagingDir/<hash>.epub and each font to
     * stagingDir/fonts/<sha256>.<ext>, hashed while streaming and verified. Throws [BackupArchiveException]. Never writes outside [stagingDir]. Does not close
     * [input]. The caller deletes [stagingDir] on failure.
     *
     * Input that is not a zip at all (no local file header) reads as zero entries, so it is reported as
     * MANIFEST_MISSING; a zip that breaks mid-stream is CORRUPT.
     */
    fun read(input: InputStream, stagingDir: File): StagedArchive = read(input, stagingDir, ArchiveLimits())

    internal fun read(input: InputStream, stagingDir: File, limits: ArchiveLimits): StagedArchive {
        try {
            return readEntries(ZipInputStream(input), stagingDir, limits)
        } catch (e: ZipException) {
            throw BackupArchiveException(ArchiveRejection.CORRUPT, "corrupt zip: ${e.message}")
        } catch (e: EOFException) {
            // ZipInputStream reports a truncated entry as EOFException ("Unexpected end of ZLIB input stream").
            throw BackupArchiveException(ArchiveRejection.CORRUPT, "truncated zip: ${e.message}")
        }
    }

    private fun readEntries(zip: ZipInputStream, stagingDir: File, limits: ArchiveLimits): StagedArchive {
        stagingDir.mkdirs()
        val stagingRoot = stagingDir.canonicalFile
        val seen = HashSet<String>()
        var manifest: String? = null
        val epubs = LinkedHashMap<String, File>()
        val fonts = LinkedHashMap<String, File>()
        var count = 0
        while (true) {
            val entry = zip.nextEntry ?: break
            count++
            if (count > limits.maxEntries) {
                throw BackupArchiveException(ArchiveRejection.TOO_MANY_ENTRIES, "more than ${limits.maxEntries} entries")
            }
            val name = entry.name
            val kind = BackupArchiveRules.classify(name)
                ?: throw BackupArchiveException(ArchiveRejection.UNSAFE_ENTRY, "entry not allowed: $name")
            if (!seen.add(name)) throw BackupArchiveException(ArchiveRejection.DUPLICATE_ENTRY, "duplicate entry: $name")
            when (kind) {
                ArchiveEntry.Manifest -> {
                    if (count != 1) throw BackupArchiveException(ArchiveRejection.MANIFEST_MISSING, "manifest.json is not the first entry")
                    manifest = readManifest(zip, limits.maxManifestBytes)
                }
                is ArchiveEntry.Epub -> {
                    if (manifest == null) throw BackupArchiveException(ArchiveRejection.MANIFEST_MISSING, "manifest.json is not the first entry")
                    epubs[kind.contentHash] = stageBook(zip, stagingRoot, name, kind.contentHash, BookFormat.EPUB, epubs, limits)
                }
                is ArchiveEntry.Pdf -> {
                    if (manifest == null) throw BackupArchiveException(ArchiveRejection.MANIFEST_MISSING, "manifest.json is not the first entry")
                    epubs[kind.contentHash] = stageBook(zip, stagingRoot, name, kind.contentHash, BookFormat.PDF, epubs, limits)
                }
                is ArchiveEntry.Font -> {
                    if (manifest == null) throw BackupArchiveException(ArchiveRejection.MANIFEST_MISSING, "manifest.json is not the first entry")
                    // The same bytes under both extensions would be one font twice: refused like a repeated name.
                    if (kind.sha256 in fonts) throw BackupArchiveException(ArchiveRejection.DUPLICATE_ENTRY, "duplicate font: $name")
                    val fontsRoot = File(stagingRoot, FONTS_DIR).also { it.mkdirs() }.canonicalFile
                    val target = File(fontsRoot, "${kind.sha256}.${kind.ext}")
                    fonts[kind.sha256] = stageVerified(
                        zip, fontsRoot, target, name, kind.sha256, limits.maxFontBytes, ArchiveRejection.FONT_MISMATCH,
                    )
                }
            }
        }
        return StagedArchive(
            manifestJson = manifest ?: throw BackupArchiveException(ArchiveRejection.MANIFEST_MISSING, "no manifest.json"),
            epubs = epubs,
            fonts = fonts,
        )
    }

    /** One book file, staged as `<hash>.<ext>`. The same bytes under both names would be one book twice. */
    private fun stageBook(
        zip: ZipInputStream,
        stagingRoot: File,
        name: String,
        contentHash: String,
        format: BookFormat,
        staged: Map<String, File>,
        limits: ArchiveLimits,
    ): File {
        if (contentHash in staged) throw BackupArchiveException(ArchiveRejection.DUPLICATE_ENTRY, "duplicate book: $name")
        val target = File(stagingRoot, "$contentHash.${format.extension}")
        return stageVerified(zip, stagingRoot, target, name, contentHash, limits.maxEpubBytes, ArchiveRejection.HASH_MISMATCH)
    }

    private fun readManifest(zip: ZipInputStream, maxBytes: Long): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(BUFFER_BYTES)
        var total = 0L
        while (true) {
            val n = zip.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) throw BackupArchiveException(ArchiveRejection.TOO_LARGE, "manifest.json over $maxBytes bytes")
            out.write(buf, 0, n)
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    /**
     * Streams the current entry into [target] (a direct child of [parent]), refusing more than [maxBytes] as it reads
     * and checking that the bytes hash to [expectedHash]. A refused or broken entry leaves no file behind.
     */
    private fun stageVerified(
        zip: ZipInputStream,
        parent: File,
        target: File,
        name: String,
        expectedHash: String,
        maxBytes: Long,
        mismatch: ArchiveRejection,
    ): File {
        // classify() already pins the name to 64 hex chars; this re-check keeps the guarantee local to the write.
        check(target.canonicalFile.parentFile == parent) { "staging path escaped: $target" }
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(BUFFER_BYTES)
        var total = 0L
        var ok = false
        try {
            FileOutputStream(target).use { out ->
                while (true) {
                    val n = zip.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) throw BackupArchiveException(ArchiveRejection.TOO_LARGE, "$name over $maxBytes bytes")
                    digest.update(buf, 0, n)
                    out.write(buf, 0, n)
                }
            }
            val actual = Sha256.toHex(digest.digest())
            if (actual != expectedHash) throw BackupArchiveException(mismatch, "$name hashes to $actual")
            ok = true
            return target
        } finally {
            if (!ok) target.delete()
        }
    }

    /** Fonts are staged one level down, so a font can never take an EPUB's name in the staging dir. */
    private const val FONTS_DIR: String = "fonts"
}
