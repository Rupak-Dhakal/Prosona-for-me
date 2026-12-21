package app.dinle.backup

import app.dinle.core.backup.BackupArchiveWriter
import app.dinle.core.backup.BackupCodec
import app.dinle.core.backup.BackupData
import app.dinle.core.backup.BackupDecodeResult
import app.dinle.core.backup.BackupEnvelope
import app.dinle.core.backup.BackupFormat
import app.dinle.core.backup.Sha256
import app.dinle.ui.ALL_LOCALES
import app.dinle.ui.stringsFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedInputStream
import java.io.File

/**
 * v1.5.4 rebrand: export suggests `.prosona.*` names, and restore reads a Dinle-era `.dinle.json` / `.dinle.zip` through
 * the very same path as a new `.prosona.*` file ([BackupIo.unpack] is what BackupRepository.prepareRestore runs).
 */
class BackupFileNamesTest {
    @get:Rule
    val tmp: TemporaryFolder = TemporaryFolder()

    private val legacyAndNew: List<String> = listOf(BackupFormat.LEGACY_JSON_EXTENSION, BackupFormat.JSON_EXTENSION)
    private val legacyAndNewZip: List<String> = listOf(BackupFormat.LEGACY_ZIP_EXTENSION, BackupFormat.ZIP_EXTENSION)

    private fun envelope(includesEpubs: Boolean): BackupEnvelope = BackupEnvelope(
        appVersion = "1.5.3",
        exportedAt = "2026-12-13T09:00:00Z",
        exportedAtEpochMs = 1_765_616_400_000L,
        includesEpubs = includesEpubs,
        data = BackupData(),
    )

    private fun unpack(file: File, staging: File): UnpackedBackup =
        BufferedInputStream(file.inputStream()).use { BackupIo.unpack(it) { staging } }

    @Test
    fun jsonBackupsRestoreUnderEitherName() {
        val text = BackupCodec.encode(envelope(includesEpubs = false))
        legacyAndNew.forEach { ext ->
            val file = File(tmp.root, "backup-20261213$ext").apply { writeText(text) }
            val unpacked = unpack(file, File(tmp.root, "never-used$ext"))
            assertEquals(ext, text, unpacked.manifest)
            assertNull("$ext: a JSON file needs no staging dir", unpacked.dir)
            assertTrue(ext, unpacked.epubs.isEmpty() && unpacked.fonts.isEmpty())
            assertTrue(ext, BackupCodec.decode(unpacked.manifest) is BackupDecodeResult.Ok)
        }
    }

    @Test
    fun zipBackupsRestoreUnderEitherName() {
        val hash = Sha256.hex("book")
        val epub = File(tmp.root, "book.epub").apply { writeText("book") }
        val manifest = BackupCodec.encode(envelope(includesEpubs = true))
        legacyAndNewZip.forEach { ext ->
            val file = File(tmp.root, "backup-20261213$ext")
            file.outputStream().use { BackupArchiveWriter.write(it, manifest, listOf(hash to epub)) }
            val staging = File(tmp.root, "staging$ext")
            val unpacked = unpack(file, staging)
            assertEquals(ext, manifest, unpacked.manifest)
            assertEquals(ext, staging, unpacked.dir)
            assertEquals(ext, "book", unpacked.epubs.getValue(hash).readText())
            assertTrue(ext, BackupCodec.decode(unpacked.manifest) is BackupDecodeResult.Ok)
        }
    }

    /** The name is never consulted: a zip saved as .json (or the reverse) still restores by its header bytes. */
    @Test
    fun aMisnamedFileIsReadByItsContent() {
        val manifest = BackupCodec.encode(envelope(includesEpubs = true))
        val zipAsJson = File(tmp.root, "backup${BackupFormat.LEGACY_JSON_EXTENSION}")
        zipAsJson.outputStream().use { BackupArchiveWriter.write(it, manifest, emptyList()) }
        val unpacked = unpack(zipAsJson, File(tmp.root, "staging"))
        assertNotNull(unpacked.dir)
        assertEquals(manifest, unpacked.manifest)
    }

    /** The SAF "save as" suggestion (every locale) ends in the export extension of its format. */
    @Test
    fun suggestedFileNamesUseTheProsonaExtensions() {
        ALL_LOCALES.forEach { dir ->
            val strings = stringsFile(dir).readText()
            val json = stringResource(strings, "backup_file_name_json")
            val zip = stringResource(strings, "backup_file_name_zip")
            assertTrue("$dir: $json", json.startsWith("prosona-") && json.endsWith(BackupFormat.JSON_EXTENSION))
            assertTrue("$dir: $zip", zip.startsWith("prosona-") && zip.endsWith(BackupFormat.ZIP_EXTENSION))
            assertTrue("$dir: $json", "%1\$s" in json && "%1\$s" in zip)
        }
    }

    private fun stringResource(xml: String, name: String): String =
        Regex("""<string name="$name"[^>]*>([^<]*)</string>""").find(xml)?.groupValues?.get(1)
            ?: error("no string $name")
}
