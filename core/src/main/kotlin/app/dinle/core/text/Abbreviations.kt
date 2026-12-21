package app.dinle.core.text

import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BookLanguage

/**
 * Per-language abbreviation data (§3.2).
 * [nonBreaking]: tokens (lowercased with the book locale, without the final dot) after which a "." never ends a sentence.
 * [expansions]: written form → spoken form, matched as whole tokens by [SpeechNormalizer].
 */
object Abbreviations {
    internal val enNonBreaking: Set<String> = setOf(
        "mr", "mrs", "ms", "dr", "prof", "jr", "sr", "st", "vs", "e.g", "i.e", "a.m", "p.m", "fig", "vol", "no", "mt",
    )

    internal val trNonBreaking: Set<String> = setOf(
        "dr", "prof", "doç", "av", "sn", "bkz", "vb", "vs", "örn", "m.ö", "m.s", "hz", "cad", "sok", "mah",
        "yrd", "op", "s", "sf", "no", "bl",
    )

    // Insertion order matters: longer keys that contain shorter ones come first.
    internal val trExpansions: Map<String, String> = linkedMapOf(
        "M.Ö." to "milattan önce",
        "M.S." to "milattan sonra",
        "Prof." to "Profesör",
        "Doç." to "Doçent",
        "Dr." to "Doktor",
        "Av." to "Avukat",
        "Sn." to "Sayın",
        "bkz." to "bakınız",
        "vb." to "ve benzeri",
        "vs." to "vesaire",
        "örn." to "örneğin",
        "Hz." to "Hazreti",
        "Cad." to "Caddesi",
        "Sok." to "Sokağı",
        "Mah." to "Mahallesi",
    )

    internal val enExpansions: Map<String, String> = linkedMapOf(
        "Mrs." to "Missus",
        "Mr." to "Mister",
        "Ms." to "Miz",
        "Dr." to "Doctor",
        "Prof." to "Professor",
        "e.g." to "for example",
        "i.e." to "that is",
        "etc." to "et cetera",
        "vs." to "versus",
        "Jr." to "Junior",
    )

    // "etc", "usw" and the Spanish word "no" are left out on purpose: they end sentences far more often than not.
    // Single lowercase letters cover the spaced forms ("p. ej.", "z. B.", "d. h.", "a. C."): each dot is its own token.
    internal val esNonBreaking: Set<String> = setOf(
        "sr", "sra", "srta", "sres", "sras", "dr", "dra", "prof", "lic", "ing", "ud", "uds", "vd", "vds", "dña",
        "pág", "págs", "núm", "art", "cap", "vol", "fig", "aprox", "av", "avda", "gral", "sto", "sta", "cía", "tel",
        "p", "ej", "ee", "uu", "a", "c", "d",
    )

    internal val deNonBreaking: Set<String> = setOf(
        "z", "b", "d", "h", "u", "a", "v", "n", "chr", "z.b", "d.h", "u.a", "bzw", "vgl", "ca", "nr", "dr", "prof",
        "hr", "fr", "str", "bd", "jh", "evtl", "ggf", "inkl", "sog", "geb", "gest", "abs", "bspw", "st", "mio", "mrd",
    )

    // Spoken forms only for abbreviations with one reading. "a. C." / "d. C." stay unexpanded: their capitalised
    // forms ("D. C.") are initials far more often.
    internal val esExpansions: Map<String, String> = linkedMapOf(
        "Srta." to "Señorita",
        "Sra." to "Señora",
        "Sr." to "Señor",
        "Dra." to "Doctora",
        "Dr." to "Doctor",
        "Prof." to "Profesor",
        "Uds." to "Ustedes",
        "Ud." to "Usted",
        "Vds." to "Ustedes",
        "Vd." to "Usted",
        "EE. UU." to "Estados Unidos",
        "p. ej." to "por ejemplo",
        "pág." to "página",
        "núm." to "número",
        "aprox." to "aproximadamente",
        "etc." to "etcétera",
    )

    internal val deExpansions: Map<String, String> = linkedMapOf(
        "z. B." to "zum Beispiel",
        "z.B." to "zum Beispiel",
        "d. h." to "das heißt",
        "d.h." to "das heißt",
        "u. a." to "unter anderem",
        "u.a." to "unter anderem",
        "v. Chr." to "vor Christus",
        "n. Chr." to "nach Christus",
        "bzw." to "beziehungsweise",
        "usw." to "und so weiter",
        "vgl." to "vergleiche",
        "ca." to "circa",
        "evtl." to "eventuell",
        "ggf." to "gegebenenfalls",
        "inkl." to "inklusive",
        "etc." to "et cetera",
        "Prof." to "Professor",
        "Dr." to "Doktor",
        "Nr." to "Nummer",
        "Hr." to "Herr",
        "Fr." to "Frau",
    )

    fun nonBreaking(language: BookLanguage): Set<String> = LanguageProfile.of(language).nonBreaking

    fun expansions(language: BookLanguage): Map<String, String> = LanguageProfile.of(language).expansions
}
