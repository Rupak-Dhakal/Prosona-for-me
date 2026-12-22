package app.dinle.core.text

import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BookLanguage
import java.text.Normalizer

/**
 * Cleans one block of *display* text (§3.2). Runs before segmentation, so every stored offset is post-clean.
 * NFC matters twice: decomposed "s"+U+0327 would be two display chars, and Supertonic cannot map the combining mark.
 */
object TextCleaner {
    private val invisible = Regex("[­​-‍⁠﻿]")
    // The same without the zero-width joiners, U+200C and U+200D, and a joiner that follows no Devanagari character.
    private val invisibleButJoiners = Regex("[\\u00AD\\u200B\\u2060\\uFEFF]")
    private val strayJoiner = Regex("(?<![\\u0900-\\u097F])[\\u200C\\u200D]")
    private val strayArabicJoiner = Regex("(?<![\\u0600-\\u06FF])[\\u200C\\u200D]")
    private val spaceLike = Regex("[  \t]")
    private val whitespaceRun = Regex("\\s+")

    /**
     * [language] is the book's, null when unknown. A Hindi book keeps ZWJ and ZWNJ after a Devanagari character, where
     * they choose between a half form and a conjunct, and an Arabic book after an Arabic one, where they choose a letter's
     * shape ("1445 هـ"). Every other book drops them as it always has, Devanagari quotations
     * included: its stored offsets were taken in that text (`TEXT_PIPELINE_VERSION`).
     */
    fun clean(raw: String, language: BookLanguage? = null): String {
        val nfc = Normalizer.normalize(raw, Normalizer.Form.NFC)
        val profile = language?.let(LanguageProfile::of)
        val visible = when {
            profile?.devanagari == true -> nfc.replace(invisibleButJoiners, "").replace(strayJoiner, "")
            profile?.arabicScript == true -> nfc.replace(invisibleButJoiners, "").replace(strayArabicJoiner, "")
            else -> nfc.replace(invisible, "")
        }
        return visible
            .replace(spaceLike, " ")
            .replace(whitespaceRun, " ")
            .trim()
    }
}
