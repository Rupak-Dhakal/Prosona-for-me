package app.dinle.core.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.6.1: the optional `preferences.accentPalette` key, alongside v1.5.2's `appTheme`. */
class BackupJsonAccentPaletteTest {

    private val legacyPrefs: BackupPreferences = BackupPreferences(readerTheme = "AUTO", fontScale = 1.0, followAudio = true)

    private val accents = listOf(
        "TERRACOTTA", "SLATE_BLUE", "FOREST_GREEN", "CLARET_RED", "OCHRE_AMBER", "MUTED_TEAL", "DUSTY_PLUM", "GRAPHITE_INK",
    )

    private fun envelope(prefs: BackupPreferences?): BackupEnvelope = BackupEnvelope(
        appVersion = "1.6.1",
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
                "appVersion" to JsonString("1.6.0"),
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
    fun everyAccentNameRoundTrips() {
        accents.forEach { name ->
            val text = BackupCodec.encode(envelope(legacyPrefs.copy(appTheme = "NIGHT", accentPalette = name)))
            assertTrue(name, text.contains(""""accentPalette":"$name""""))
            assertEquals(name, ok(text).data.preferences?.accentPalette)
            assertEquals("NIGHT", ok(text).data.preferences?.appTheme)
        }
    }

    @Test
    fun anAccentWithoutAnAppThemeIsWrittenToo() {
        val text = BackupCodec.encode(envelope(legacyPrefs.copy(accentPalette = "MUTED_TEAL")))
        assertFalse(text.contains("appTheme"))
        assertEquals("MUTED_TEAL", ok(text).data.preferences?.accentPalette)
    }

    @Test
    fun aRoundTripKeepsEveryOtherPreference() {
        val prefs = legacyPrefs.copy(appTheme = "AMOLED", accentPalette = "DUSTY_PLUM", engine = "ECO", voices = mapOf("ECO" to mapOf("tr" to 1)))
        assertEquals(prefs, ok(BackupCodec.encode(envelope(prefs))).data.preferences)
    }

    @Test
    fun aNullAccentIsNotWritten() {
        val text = BackupCodec.encode(envelope(legacyPrefs.copy(appTheme = "PAPER")))
        assertFalse(text.contains("accentPalette"))
        assertNull(ok(text).data.preferences?.accentPalette)
    }

    /** v1.3–v1.5.1 and v1.5.2–v1.6.0 shaped files keep their exact bytes and payloadSha256. */
    @Test
    fun olderPreferencesHashAsBefore() {
        listOf(legacyPrefs, legacyPrefs.copy(appTheme = "AMOLED")).forEach { prefs ->
            val older = BackupData(preferences = prefs)
            assertFalse(BackupJson.write(BackupCodec.dataToJson(older)).contains("accentPalette"))
            val decoded = ok(BackupCodec.encode(envelope(prefs)))
            assertEquals(BackupCodec.payloadSha256(older), decoded.payloadSha256)
            assertEquals(BackupCodec.payloadSha256(older), BackupCodec.payloadSha256(decoded.data))
        }
    }

    @Test
    fun theAccentIsCoveredByThePayloadHash() {
        val blue = BackupData(preferences = legacyPrefs.copy(accentPalette = "SLATE_BLUE"))
        val green = BackupData(preferences = legacyPrefs.copy(accentPalette = "FOREST_GREEN"))
        assertFalse(BackupCodec.payloadSha256(blue) == BackupCodec.payloadSha256(green))
        assertFalse(BackupCodec.payloadSha256(blue) == BackupCodec.payloadSha256(BackupData(preferences = legacyPrefs)))
    }

    @Test
    fun aV160FileWithoutTheKeyDecodesToNull() {
        val decoded = ok(handMade(JsonObject(mapOf("preferences" to prefsJson("appTheme" to JsonString("NIGHT"))))))
        assertEquals("NIGHT", decoded.data.preferences?.appTheme)
        assertNull(decoded.data.preferences?.accentPalette)
    }

    @Test
    fun aJsonNullAccentDecodesToNull() {
        assertNull(ok(handMade(JsonObject(mapOf("preferences" to prefsJson("accentPalette" to JsonNull))))).data.preferences?.accentPalette)
    }

    /** The codec checks JSON types only; whether a name is a known accent is :app's call (PreferencesBackup). */
    @Test
    fun anUnknownNameIsKeptForTheAppToJudge() {
        val decoded = ok(handMade(JsonObject(mapOf("preferences" to prefsJson("accentPalette" to JsonString("NEON_PINK"))))))
        assertEquals("NEON_PINK", decoded.data.preferences?.accentPalette)
    }

    @Test
    fun aNonStringAccentIsMalformed() {
        val result = BackupCodec.decode(handMade(JsonObject(mapOf("preferences" to prefsJson("accentPalette" to BackupJson.number(3))))))
        assertTrue("expected Rejected, got $result", result is BackupDecodeResult.Rejected)
        assertEquals(BackupRejection.MALFORMED, (result as BackupDecodeResult.Rejected).reason)
    }
}
