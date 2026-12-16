package app.dinle.core.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** A4: the optional `preferences.prosodyPreset` and `preferences.defaultVoiceCastMode` keys, after v1.6.1's accent. */
class BackupJsonProsodyTest {
    @get:Rule
    val tmp: TemporaryFolder = TemporaryFolder()

    private val legacyPrefs: BackupPreferences = BackupPreferences(readerTheme = "AUTO", fontScale = 1.0, followAudio = true)

    private fun envelope(prefs: BackupPreferences?): BackupEnvelope = BackupEnvelope(
        appVersion = "1.7.0",
        exportedAt = "2026-12-16T09:00:00Z",
        exportedAtEpochMs = 1_765_875_600_000L,
        includesEpubs = false,
        data = BackupData(preferences = prefs),
    )

    private fun ok(text: String): BackupEnvelope {
        val result = BackupCodec.decode(text)
        assertTrue("expected Ok, got $result", result is BackupDecodeResult.Ok)
        return (result as BackupDecodeResult.Ok).envelope
    }

    /** An envelope around [data] with a correct hash over the data exactly as given (a hand-written or older file). */
    private fun handMade(data: JsonObject): String = BackupJson.write(
        JsonObject(
            mapOf(
                "format" to JsonString(BackupFormat.FORMAT),
                "schemaVersion" to BackupJson.number(1),
                "appVersion" to JsonString("1.6.2"),
                "dbSchemaVersion" to BackupJson.number(5),
                "exportedAt" to JsonString("2026-12-12T09:00:00Z"),
                "exportedAtEpochMs" to BackupJson.number(1L),
                "includesEpubs" to JsonBool(false),
                "payloadSha256" to JsonString(Sha256.hex(BackupJson.write(data))),
                "data" to data,
            ),
        ),
    )

    private fun prefsJson(vararg extra: Pair<String, JsonValue>): JsonObject =
        JsonObject(mapOf("readerTheme" to JsonString("PAPER"), "voices" to JsonObject(emptyMap())) + extra)

    @Test
    fun everyPresetAndCastDefaultRoundTrips() {
        for (preset in listOf("CALM", "NATURAL", "BRISK")) {
            for (mode in listOf("SINGLE_VOICE", "MULTI_VOICE")) {
                val prefs = legacyPrefs.copy(accentPalette = "SLATE_BLUE", prosodyPreset = preset, defaultVoiceCastMode = mode)
                val text = BackupCodec.encode(envelope(prefs))
                assertTrue(text.contains(""""prosodyPreset":"$preset""""))
                assertTrue(text.contains(""""defaultVoiceCastMode":"$mode""""))
                assertEquals(prefs, ok(text).data.preferences)
            }
        }
    }

    @Test
    fun eachKeyIsWrittenOnItsOwn() {
        val presetOnly = BackupCodec.encode(envelope(legacyPrefs.copy(prosodyPreset = "BRISK")))
        assertFalse(presetOnly.contains("defaultVoiceCastMode"))
        assertEquals("BRISK", ok(presetOnly).data.preferences?.prosodyPreset)
        val modeOnly = BackupCodec.encode(envelope(legacyPrefs.copy(defaultVoiceCastMode = "MULTI_VOICE")))
        assertFalse(modeOnly.contains("prosodyPreset"))
        assertEquals("MULTI_VOICE", ok(modeOnly).data.preferences?.defaultVoiceCastMode)
    }

    /** v1.3–v1.6.2 shaped files keep their exact bytes and payloadSha256: null keys are absent, not JSON null. */
    @Test
    fun olderPreferencesHashAsBefore() {
        listOf(legacyPrefs, legacyPrefs.copy(appTheme = "AMOLED"), legacyPrefs.copy(appTheme = "NIGHT", accentPalette = "MUTED_TEAL")).forEach { prefs ->
            val older = BackupData(preferences = prefs)
            val json = BackupJson.write(BackupCodec.dataToJson(older))
            assertFalse(json.contains("prosodyPreset"))
            assertFalse(json.contains("defaultVoiceCastMode"))
            val decoded = ok(BackupCodec.encode(envelope(prefs)))
            assertEquals(BackupCodec.payloadSha256(older), decoded.payloadSha256)
            assertEquals(BackupCodec.payloadSha256(older), BackupCodec.payloadSha256(decoded.data))
        }
    }

    @Test
    fun bothKeysAreCoveredByThePayloadHash() {
        val calm = BackupData(preferences = legacyPrefs.copy(prosodyPreset = "CALM"))
        val brisk = BackupData(preferences = legacyPrefs.copy(prosodyPreset = "BRISK"))
        val persona = BackupData(preferences = legacyPrefs.copy(defaultVoiceCastMode = "MULTI_VOICE"))
        val sona = BackupData(preferences = legacyPrefs.copy(defaultVoiceCastMode = "SINGLE_VOICE"))
        assertFalse(BackupCodec.payloadSha256(calm) == BackupCodec.payloadSha256(brisk))
        assertFalse(BackupCodec.payloadSha256(persona) == BackupCodec.payloadSha256(sona))
        assertFalse(BackupCodec.payloadSha256(calm) == BackupCodec.payloadSha256(BackupData(preferences = legacyPrefs)))
    }

    @Test
    fun aV162FileWithoutTheKeysDecodesToNull() {
        val v162 = prefsJson("appTheme" to JsonString("NIGHT"), "accentPalette" to JsonString("FOREST_GREEN"))
        val decoded = ok(handMade(JsonObject(mapOf("preferences" to v162))))
        assertEquals("FOREST_GREEN", decoded.data.preferences?.accentPalette)
        assertNull(decoded.data.preferences?.prosodyPreset)
        assertNull(decoded.data.preferences?.defaultVoiceCastMode)
    }

    @Test
    fun jsonNullKeysDecodeToNull() {
        val prefs = prefsJson("prosodyPreset" to JsonNull, "defaultVoiceCastMode" to JsonNull)
        val decoded = ok(handMade(JsonObject(mapOf("preferences" to prefs)))).data.preferences
        assertNull(decoded?.prosodyPreset)
        assertNull(decoded?.defaultVoiceCastMode)
    }

    /** The codec checks JSON types only; whether a name is known is :app's call (PreferencesBackup). */
    @Test
    fun unknownNamesAreKeptForTheAppToJudge() {
        val prefs = prefsJson("prosodyPreset" to JsonString("FUTURE_MODE"), "defaultVoiceCastMode" to JsonString("CHORUS"))
        val decoded = ok(handMade(JsonObject(mapOf("preferences" to prefs)))).data.preferences
        assertEquals("FUTURE_MODE", decoded?.prosodyPreset)
        assertEquals("CHORUS", decoded?.defaultVoiceCastMode)
    }

    @Test
    fun nonStringValuesAreMalformed() {
        for (key in listOf("prosodyPreset", "defaultVoiceCastMode")) {
            val result = BackupCodec.decode(handMade(JsonObject(mapOf("preferences" to prefsJson(key to BackupJson.number(2))))))
            assertTrue("$key: expected Rejected, got $result", result is BackupDecodeResult.Rejected)
            assertEquals(key, BackupRejection.MALFORMED, (result as BackupDecodeResult.Rejected).reason)
        }
    }

    /** A .prosona.zip carries the same JSON as its manifest; the keys survive the archive unchanged. */
    @Test
    fun aZipRoundTripKeepsBothKeys() {
        val prefs = legacyPrefs.copy(prosodyPreset = "NATURAL", defaultVoiceCastMode = "MULTI_VOICE")
        val manifest = BackupCodec.encode(envelope(prefs))
        val zip = tmp.newFile("backup" + BackupFormat.ZIP_EXTENSION)
        zip.outputStream().use { BackupArchiveWriter.write(it, manifest, emptyList()) }
        val staged = zip.inputStream().use { BackupArchiveReader.read(it, File(tmp.root, "staging")) }
        assertEquals(prefs, ok(staged.manifestJson).data.preferences)
    }
}
