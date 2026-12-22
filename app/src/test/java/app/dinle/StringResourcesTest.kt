package app.dinle

import app.dinle.core.model.BookLanguage
import app.dinle.ui.ALL_LOCALES
import app.dinle.ui.FontAdvances
import app.dinle.ui.common.STACK_RESERVED_WIDTH
import app.dinle.ui.common.segmentWords
import app.dinle.ui.stringsFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** D2: every shipped UI language has the same keys with the same placeholders. Languages are found by their `values-*` folder. */
class StringResourcesTest {
    private class Entry(val translatable: Boolean, val values: List<String>)

    private fun read(file: File): Map<String, Entry> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val out = linkedMapOf<String, Entry>()
        val root = doc.documentElement
        for (tag in listOf("string", "plurals")) {
            val nodes = root.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val e = nodes.item(i) as Element
                val values = if (tag == "string") {
                    listOf(e.textContent)
                } else {
                    val items = e.getElementsByTagName("item")
                    (0 until items.length).map { items.item(it).textContent }
                }
                out[e.getAttribute("name")] = Entry(e.getAttribute("translatable") != "false", values)
            }
        }
        return out
    }

    private val all = ALL_LOCALES.associateWith { read(stringsFile(it)) }
    private val en = all.getValue("en")
    private val tr = all.getValue("tr")
    private val translations = all - "en"

    /**
     * Words that would name the retired engine modes, per language, on top of the English names no language may borrow.
     * German "Standard" is the everyday word for "default", so only German may use it. A translation with words of its
     * own for these modes adds a line.
     */
    private val retiredModeWords = mapOf(
        "en" to "Quality|Standard",
        "tr" to "Kalite|Eko|Standart|Güç Tasarrufu",
        "es" to "Calidad|Estándar|Ahorro de energía",
        "de" to "Qualität|Öko|Stromsparmodus|Energiesparmodus",
        "fr" to "Qualité|Standard|Éco|Économie d’énergie",
        "it" to "Qualità|Risparmio energetico",
        "pt" to "Qualidade|Economia de energia",
        "ro" to "Calitate|Standard|Economisire energie",
        // "Standard" is the everyday Swedish and Danish word for "default", and "Standaard" the Dutch one.
        "sv" to "Kvalitet|Eko|Energisparläge|Strömsparläge",
        "da" to "Kvalitet|Øko|Strømbesparelse|Strømsparetilstand",
        "nl" to "Kwaliteit|Energiebesparing|Energiebesparingsmodus",
        "fi" to "Laatu|Eko|Virransäästö|Virransäästötila",
        "pl" to "Jakość|Eko|Oszczędzanie energii|Oszczędzanie baterii",
        "cs" to "Kvalita|Eko|Úspora energie|Spořič baterie",
        "hu" to "Minőség|Eko|Energiatakarékos|Energiatakarékosság",
        "hr" to "Kvaliteta|Eko|Štednja energije|Štednja baterije",
        "id" to "Kualitas|Standar|Eko|Hemat daya|Hemat baterai",
        "vi" to "Chất lượng|Tiêu chuẩn|Tiết kiệm pin|Tiết kiệm điện",
        "uk" to "Якість|Стандарт|Стандартний|Еко|Енергозбереження|Енергоощадний|Заощадження енергії",
        "ru" to "Качество|Стандарт|Стандартный|Эко|Энергосбережение|Экономия энергии|Экономия заряда",
        "hi" to "गुणवत्ता|क्वालिटी|मानक|स्टैंडर्ड|ईको|इको|पावर सेवर|ऊर्जा की बचत|बैटरी की बचत",
        "ar" to "الجودة|جودة|قياسي|القياسي|معياري|إيكو|اقتصادي|الاقتصادي|توفير الطاقة|توفير البطارية",
    )

    private fun placeholders(values: List<String>): Set<String> =
        values.flatMap { v -> Regex("%(\\d+)\\$[a-z]").findAll(v.replace("%%", "")).map { it.value } }.toSet()

    @Test fun translatableKeysMatch() {
        val keys = en.filterValues { it.translatable }.keys
        translations.forEach { (language, map) -> assertEquals(language, keys, map.keys) }
    }

    @Test fun placeholdersMatch() {
        translations.forEach { (language, map) ->
            map.forEach { (key, entry) ->
                // Every plural form on its own, so one "many" or "one" item cannot drop an argument.
                entry.values.forEach {
                    assertEquals("$language $key", placeholders(en.getValue(key).values), placeholders(listOf(it)))
                }
            }
        }
    }

    @Test fun noThreeDotEllipsis() {
        all.values.flatMap { it.values }.flatMap { it.values }.forEach { assertTrue(it, "..." !in it) }
    }

    @Test fun untranslatableKeysStayInEnglishOnly() {
        en.filterValues { !it.translatable }.keys.forEach { key ->
            translations.forEach { (language, map) -> assertTrue("$language $key", key !in map) }
        }
    }

    /** English writes "37%", Turkish "%37", Spanish, German, French, Swedish, Danish, Finnish, Czech, Croatian, Ukrainian and Russian "37 %" (with a no-break space); others one of the three. */
    @Test fun percentSignSidesFollowTheLanguage() {
        en.filterValues { e -> e.values.any { "%1\$d%%" in it } }.keys.forEach { key ->
            val trValues = tr.getValue(key).values
            assertTrue(key, trValues.all { "%%%1\$d" in it })
            assertTrue(key, trValues.none { "%1\$d%%" in it })
            listOf("es", "de", "fr", "sv", "da", "fi", "cs", "hr", "uk", "ru").forEach { assertTrue("$it $key", all.getValue(it).getValue(key).values.all { v -> "%1\$d\u00A0%%" in v }) }
            translations.forEach { (language, map) ->
                val sides = listOf("%%%1\$d", "%1\$d%%", "%1\$d\u00A0%%")
                assertTrue("$language $key", map.getValue(key).values.all { v -> sides.any { it in v } })
            }
        }
    }

    @Test fun theBookDefaultNarrationKeepsItsTurkishWords() {
        assertEquals(listOf("Varsayılan"), tr.getValue("cast_mode_default").values)
        assertTrue(tr.getValue("cast_mode_default_help").values.single().contains("Ayarlar")) // the help text is unchanged
    }

    /**
     * The labels of every segmented choice, measured by their longest word with real glyph widths: at 200% on a
     * 360 dp phone each word fits a full-width stacked option, so no language can break one mid-word. A long word may
     * cost the single row (`AdaptiveSegments` stacks), never its spelling. 64 dp is the deepest card and margin.
     */
    @Test fun segmentWordsFitTheirWidthBudgetInEveryLanguage() {
        val labels = listOf(
            "cast_mode_single", "cast_mode_multi", "cast_mode_default",
            "prosody_calm", "prosody_natural", "prosody_brisk",
            "contents_tab_chapters", "contents_tab_bookmarks", "contents_tab_quotes",
            "page_flip_vertical", "page_flip_horizontal",
            "quotes_export_plain", "quotes_export_markdown",
            "pron_tab_global", "pron_tab_books",
        )
        val subtitles = listOf("cast_mode_single_sub", "cast_mode_multi_sub")
        val roomDp = 360f - 64f - STACK_RESERVED_WIDTH.value
        all.forEach { (language, map) ->
            for ((keys, sizeSp) in listOf(labels to 14f, subtitles to 11f)) for (key in keys) {
                segmentWords(single(map, key)).forEach { word ->
                    val widthDp = FontAdvances.BOLD.widthSp(word, sizeSp) * 2.0f
                    assertTrue("$language $key: $word is $widthDp dp of $roomDp", widthDp <= roomDp)
                }
            }
        }
    }

    /** A book language is a format argument (its own name), so a new one needs no string in any translation. */
    @Test fun noStringIsSpecificToOneBookLanguage() {
        val suffix = Regex("_(${BookLanguage.entries.joinToString("|") { it.tag }})$")
        all.forEach { (language, map) -> assertEquals(language, emptyList<String>(), map.keys.filter { suffix.containsMatchIn(it) }) }
        listOf("pron_scope_global", "pron_pack_name", "reject_unknown_language").forEach { key ->
            assertEquals(key, setOf("%1\$s"), placeholders(en.getValue(key).values))
        }
    }

    private fun single(map: Map<String, Entry>, key: String): String = map.getValue(key).values.single()

    /** A4: Sona | Persona in every language, and the Rhythm presets in the spec's words. */
    @Test fun a4NarrationAndRhythmLabelsAreTheSpecsWords() {
        all.values.forEach { lang ->
            assertEquals("Sona", single(lang, "cast_mode_single"))
            assertEquals("Persona", single(lang, "cast_mode_multi"))
        }
        assertEquals(listOf("Calm", "Natural", "Brisk"), listOf("prosody_calm", "prosody_natural", "prosody_brisk").map { single(en, it) })
        assertEquals(listOf("Sakin", "Doğal", "Akıcı"), listOf("prosody_calm", "prosody_natural", "prosody_brisk").map { single(tr, it) })
    }

    /**
     * v1.7.1: the two engines are the main voice and a lighter one, never a mode to pick. Quality / Eco (A4) and
     * Standard / Power Saver (v1.7.0) are gone from every string, so no copy can name the retired choice.
     */
    @Test fun v171EnginesAreTheMainAndTheLighterVoice() {
        assertEquals("Main voice", single(en, "engine_quality"))
        assertEquals("Lighter voice", single(en, "engine_eco"))
        assertEquals("Ana ses", single(tr, "engine_quality"))
        assertEquals("Hafif ses", single(tr, "engine_eco"))
        listOf("engine_quality", "engine_eco").forEach { assertTrue(it, single(tr, it).length <= 10) }
        all.forEach { (language, map) ->
            // (?U): Java's \b is ASCII-only by default, so "Éco" or "Öko" after a space would never match.
            val retired = Regex("(?U)\\b(${listOfNotNull("Eco|Power Saver", retiredModeWords[language]).joinToString("|")})\\b")
            map.forEach { (key, e) -> e.values.forEach { assertTrue("$language $key: $it", !retired.containsMatchIn(it)) } }
        }
    }

    /** v1.7.1: engine and model names are for Manage voice packs (its groups, steps and import errors) alone. */
    @Test fun v171ModelNamesAppearOnlyInManageVoicePacks() {
        val technical = Regex("(?i)supertonic|piper|onnx|sherpa|vits")
        all.values.forEach { lang ->
            lang.forEach { (key, e) ->
                if (!key.startsWith("voices_") && !key.startsWith("reject_")) {
                    e.values.forEach { assertTrue("$key: $it", !technical.containsMatchIn(it)) }
                }
            }
        }
    }

    /** v1.7.1: the safety net's notices are calm and non-technical: no engine, mode or override is named. */
    @Test fun v171SafetyNetNoticesNameNoEngineAndOfferNoOverride() {
        assertEquals("Device is warm — using a lighter voice temporarily.", single(en, "autoeco_hot"))
        assertEquals("Keeping playback smooth with a lighter voice.", single(en, "autoeco_runway"))
        assertEquals("Cihaz ısındı — geçici olarak daha hafif bir ses kullanılıyor.", single(tr, "autoeco_hot"))
        assertEquals("Kesintisiz dinleme için geçici olarak daha hafif bir ses kullanılıyor.", single(tr, "autoeco_runway"))
        val banned = "piper|supertonic|\\beco\\b|\\beko\\b|power saver|güç tasarrufu|standart|thermal|termal|" +
            "térmic|thermisch|ahorro de energía|energiesparmodus|thermique|termic|économie d’énergie|risparmio energetico|" +
            "economia de energia|economisire|termisk|energisparläge|strömsparläge|strømspar|energiebesparing|virransäästö|" +
            "standaard|termiczn|termáln|termikus|termičk|hemat daya|standar|tiêu chuẩn|tiết kiệm|" +
            "термічн|термическ|стандарт|\\bеко\\b|\\bэко\\b|енергозбереж|енергоощад|энергосбереж|экономи[ия] (энергии|заряда)|" +
            "थर्मल|मानक|स्टैंडर्ड|ईको|इको|पावर सेवर|ऊर्जा की बचत|बैटरी की बचत|" +
            "حراري|قياسي|معياري|إيكو|اقتصادي|توفير (الطاقة|البطارية)"
        val notices = listOf("autoeco_", "listening_notice_", "listening_lowered_help", "narration_fallback_", "cd_engine", "settings_voices_help")
        all.forEach { (language, lang) ->
            // German "Standard" is plain speech; everywhere else it named the retired engine. Swedish, Danish and Dutch use
            // the word for "default" elsewhere, but never in these notices.
            val words = Regex("(?iU)$banned" + if (language == "de") "" else "|standard|estándar")
            lang.filterKeys { key -> notices.any { key.startsWith(it) } }.also { assertTrue(it.size >= 10) }.forEach { (key, e) ->
                e.values.forEach { assertTrue("$key: $it", !words.containsMatchIn(it)) }
            }
        }
    }

    /** v1.7.1: the retired engine row, Auto-Eco and Save-battery switches and the "Use Standard" action have no copy. */
    @Test fun v171RetiredEngineControlsHaveNoStrings() {
        listOf(
            "autoeco_use_quality", "listening_engine", "listening_quality_help", "listening_eco_help",
            "listening_notice_lowered_battery", "settings_default_engine", "settings_default_engine_help",
            "settings_auto_eco", "settings_auto_eco_help", "settings_save_battery", "settings_save_battery_help",
        ).forEach { key ->
            assertTrue(key, key !in en)
            translations.forEach { (language, map) -> assertTrue("$language $key", key !in map) }
        }
    }

    /** v1.7.1: Settings is four groups, named the same in both languages' structure. */
    @Test fun v171SettingsGroupsAreNamed() {
        assertEquals(
            listOf("Appearance & Reading", "Listening & Voices", "Data & Language", "About"),
            listOf("settings_section_appearance", "settings_listening", "settings_general", "settings_about").map { single(en, it) },
        )
        assertEquals(
            listOf("Görünüm & Okuma", "Dinleme & Sesler", "Veri & Dil", "Hakkında"),
            listOf("settings_section_appearance", "settings_listening", "settings_general", "settings_about").map { single(tr, it) },
        )
        assertEquals("Manage voice packs", single(en, "settings_manage_voices"))
        assertEquals("Ses paketlerini yönet", single(tr, "settings_manage_voices"))
    }

    /** A4: the State 3 note word for word as the spec locks it; v1.7.1's lighter-voice note in the new words. */
    @Test fun a4NarrationNotesAreTheSpecsWords() {
        assertEquals("No distinct character dialogue found in this book", single(en, "narration_no_cast"))
        assertEquals("Bu kitapta ayrı karakter diyaloğu bulunamadı", single(tr, "narration_no_cast"))
        assertEquals(
            "Uses a single voice while a lighter voice reads; your cast returns with the main voice",
            single(en, "narration_fallback_power_saver"),
        )
        assertEquals("Hafif ses okurken tek sesle çalınır; ana sesle kadro geri gelir", single(tr, "narration_fallback_power_saver"))
    }

    /** The brand stays untranslated, and the legacy Dinle backup names survive in every language. */
    @Test fun brandAndLegacyBackupNamesStayInEveryTranslation() {
        translations.forEach { (language, map) ->
            assertTrue(language, "app_name" !in map)
            assertTrue(language, single(map, "backup_restore_body").contains(".dinle.json, .dinle.zip"))
            assertTrue(language, single(map, "backup_error_not_backup").contains("Dinle"))
            assertTrue(language, single(map, "backup_error_not_backup").contains("Prosona"))
        }
    }

    /** A4 Turkish policy: the brand, the "Dinle" verb keys and the legacy .dinle backup copy stay as they are. */
    @Test fun a4TurkishPolicyKeysAreKept() {
        assertEquals("Prosona", single(en, "app_name"))
        assertEquals("Dinle", single(tr, "pron_preview_listen"))
        assertEquals("Buradan dinle", single(tr, "sentence_listen_from_here"))
        assertTrue(single(tr, "backup_restore_body").contains(".dinle.json, .dinle.zip"))
        assertTrue(single(tr, "backup_error_not_backup").contains("Dinle"))
    }

    @Test fun v15NarratorHintExistsInBothLanguages() {
        assertEquals(listOf("Not recommended for this language — tap to change"), en.getValue("cast_narrator_not_recommended").values)
        assertEquals(listOf("Bu dil için önerilmez — değiştirmek için dokunun"), tr.getValue("cast_narrator_not_recommended").values)
    }

    @Test fun v12KeysExistInBothLanguages() {
        listOf(
            "sentence_sheet_title", "contents_tab_bookmarks", "journal_quotes_title", "quotes_export", "pron_title",
            "pron_rule_count", "listening_pronunciation_count", "journal_quotes_count", "quotes_export_count",
        ).forEach { key ->
            all.forEach { (language, map) -> assertTrue("$language $key", key in map) }
        }
        listOf("quote_note_counter", "quotes_export_file_name", "pron_rule_arrow").forEach { key ->
            assertTrue(key, key in en)
            assertEquals(key, false, en.getValue(key).translatable)
            translations.forEach { (language, map) -> assertTrue("$language $key", key !in map) }
        }
    }
}
