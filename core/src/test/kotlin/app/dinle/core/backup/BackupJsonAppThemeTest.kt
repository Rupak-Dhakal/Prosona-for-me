package app.dinle.core.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5.2 §2.6: the optional `preferences.appTheme` key in .dinle.json / a .dinle.zip manifest. */
class BackupJsonAppThemeTest {

    private val legacyPrefs: BackupPreferences = BackupPreferences(readerTheme = "AUTO", fontScale = 1.0, followAudio = true)

    private fun envelope(prefs: BackupPreferences?): BackupEnvelope = BackupEnvelope(
        appVersion = "1.5.2",
        exportedAt = "2026-12-13T09:00:00Z",
        exportedAtEpochMs = 1_765_616_400_000L,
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
                "appVersion" to JsonString("1.5.1"),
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
    fun everyThemeNameRoundTrips() {
        listOf("SYSTEM", "PAPER", "NIGHT", "AMOLED").forEach { name ->
            val text = BackupCodec.encode(envelope(legacyPrefs.copy(appTheme = name)))
            assertTrue(name, text.contains(""""appTheme":"$name""""))
            assertEquals(name, ok(text).data.preferences?.appTheme)
        }
    }

    @Test
    fun aRoundTripKeepsEveryOtherPreference() {
        val prefs = legacyPrefs.copy(appTheme = "AMOLED", engine = "ECO", voices = mapOf("ECO" to mapOf("tr" to 1)))
        assertEquals(prefs, ok(BackupCodec.encode(envelope(prefs))).data.preferences)
    }

    @Test
    fun aNullAppThemeIsNotWritten() {
        val text = BackupCodec.encode(envelope(legacyPrefs))
        assertFalse(text.contains("appTheme"))
        assertNull(ok(text).data.preferences?.appTheme)
    }

    /** A v1.3–v1.5.1 file keeps its exact bytes and payloadSha256 through decode and re-encode. */
    @Test
    fun legacyPreferencesHashAsBefore() {
        val legacy = BackupData(preferences = legacyPrefs)
        val legacyBytes = BackupJson.write(BackupCodec.dataToJson(legacy))
        assertFalse(legacyBytes.contains("appTheme"))
        val decoded = ok(BackupCodec.encode(envelope(legacyPrefs)))
        assertEquals(BackupCodec.payloadSha256(legacy), decoded.payloadSha256)
        assertEquals(BackupCodec.payloadSha256(legacy), BackupCodec.payloadSha256(decoded.data))
    }

    @Test
    fun theThemeIsCoveredByThePayloadHash() {
        val night = BackupData(preferences = legacyPrefs.copy(appTheme = "NIGHT"))
        val amoled = BackupData(preferences = legacyPrefs.copy(appTheme = "AMOLED"))
        assertFalse(BackupCodec.payloadSha256(night) == BackupCodec.payloadSha256(amoled))
        assertFalse(BackupCodec.payloadSha256(night) == BackupCodec.payloadSha256(BackupData(preferences = legacyPrefs)))
    }

    @Test
    fun anOlderFileWithoutTheKeyDecodesToNull() {
        val decoded = ok(handMade(JsonObject(mapOf("preferences" to prefsJson()))))
        assertEquals("PAPER", decoded.data.preferences?.readerTheme)
        assertNull(decoded.data.preferences?.appTheme)
    }

    @Test
    fun aJsonNullAppThemeDecodesToNull() {
        val decoded = ok(handMade(JsonObject(mapOf("preferences" to prefsJson("appTheme" to JsonNull)))))
        assertNull(decoded.data.preferences?.appTheme)
    }

    /** The codec checks JSON types only; whether a name is a known theme is :app's call (PreferencesBackup). */
    @Test
    fun anUnknownNameIsKeptForTheAppToJudge() {
        val decoded = ok(handMade(JsonObject(mapOf("preferences" to prefsJson("appTheme" to JsonString("SOLARIZED"))))))
        assertEquals("SOLARIZED", decoded.data.preferences?.appTheme)
    }

    @Test
    fun aNonStringAppThemeIsMalformed() {
        val result = BackupCodec.decode(handMade(JsonObject(mapOf("preferences" to prefsJson("appTheme" to BackupJson.number(2))))))
        assertTrue("expected Rejected, got $result", result is BackupDecodeResult.Rejected)
        assertEquals(BackupRejection.MALFORMED, (result as BackupDecodeResult.Rejected).reason)
    }

    @Test
    fun aFileWithoutPreferencesStillDecodes() {
        assertNull(ok(BackupCodec.encode(envelope(null))).data.preferences)
    }
}
