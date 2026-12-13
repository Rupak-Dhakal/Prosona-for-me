package app.dinle.core.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * v1.5.4 rebrand: Prosona writes `.prosona.json` / `.prosona.zip`, and a Dinle-era `.dinle.json` / `.dinle.zip` must
 * still restore. Both families share one envelope, so the name never decides anything; these tests pin that down.
 */
class BackupFileNamesTest {
    @get:Rule
    val tmp: TemporaryFolder = TemporaryFolder()

    @Test
    fun exportNamesAreProsonaAndLegacyNamesAreDinle() {
        assertEquals(".prosona.json", BackupFormat.JSON_EXTENSION)
        assertEquals(".prosona.zip", BackupFormat.ZIP_EXTENSION)
        assertEquals(".dinle.json", BackupFormat.LEGACY_JSON_EXTENSION)
        assertEquals(".dinle.zip", BackupFormat.LEGACY_ZIP_EXTENSION)
    }

    /** Renaming the envelope id would turn every existing .dinle.* file into "not a backup". */
    @Test
    fun envelopeFormatIdIsSharedWithDinleBackups() {
        assertEquals("app.dinle.backup", BackupFormat.FORMAT)
    }

    @Test
    fun aDinleJsonAndAProsonaJsonDecodeTheSame() {
        val text = BackupCodec.encode(envelope())
        val decoded = listOf(BackupFormat.LEGACY_JSON_EXTENSION, BackupFormat.JSON_EXTENSION).map { ext ->
            val file = File(tmp.root, "backup-20261213$ext").apply { writeText(text) }
            val result = BackupCodec.decode(file.readText())
            assertTrue("$ext: expected Ok, got $result", result is BackupDecodeResult.Ok)
            (result as BackupDecodeResult.Ok).envelope
        }
        assertEquals(decoded[0], decoded[1])
        assertEquals("1.5.3", decoded[0].appVersion)
    }

    @Test
    fun aDinleZipAndAProsonaZipReadTheSame() {
        val hash = Sha256.hex("book")
        val epub = File(tmp.root, "book.epub").apply { writeText("book") }
        val manifest = BackupCodec.encode(envelope(includesEpubs = true))
        val staged = listOf(BackupFormat.LEGACY_ZIP_EXTENSION, BackupFormat.ZIP_EXTENSION).map { ext ->
            val zip = File(tmp.root, "backup-20261213$ext")
            zip.outputStream().use { BackupArchiveWriter.write(it, manifest, listOf(hash to epub)) }
            zip.inputStream().use { BackupArchiveReader.read(it, File(tmp.root, "staging$ext")) }
        }
        staged.forEach { s ->
            assertEquals(manifest, s.manifestJson)
            assertEquals(setOf(hash), s.epubs.keys)
            assertEquals("book", s.epubs.getValue(hash).readText())
            assertTrue(BackupCodec.decode(s.manifestJson) is BackupDecodeResult.Ok)
        }
    }

    private fun envelope(includesEpubs: Boolean = false): BackupEnvelope = BackupEnvelope(
        appVersion = "1.5.3",
        exportedAt = "2026-12-13T09:00:00Z",
        exportedAtEpochMs = 1_765_616_400_000L,
        includesEpubs = includesEpubs,
        data = BackupData(),
    )
}
