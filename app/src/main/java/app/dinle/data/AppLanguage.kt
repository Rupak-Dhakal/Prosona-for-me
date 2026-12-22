package app.dinle.data

/**
 * The UI language picked in Settings: one entry per shipped `values-*` translation, plus SYSTEM, which follows the phone.
 * Independent of the languages the app can *read* (`BookLanguage`): neither list implies the other.
 *
 * [endonym] is the language's own name, never translated; null for SYSTEM, which has a translated label instead.
 */
enum class AppLanguage(val tag: String?, val endonym: String?) {
    SYSTEM(null, null),
    EN("en", "English"),
    TR("tr", "Türkçe"),
    ES("es", "Español"),
    DE("de", "Deutsch"),
    FR("fr", "Français"),
    IT("it", "Italiano"),
    PT("pt", "Português"),
    RO("ro", "Română"),
    SV("sv", "Svenska"),
    DA("da", "Dansk"),
    NL("nl", "Nederlands"),
    FI("fi", "Suomi"),
    PL("pl", "Polski"),
    CS("cs", "Čeština"),
    HU("hu", "Magyar"),
    HR("hr", "Hrvatski"),
    // The resource folder is values-in: Android keeps the old ISO 639 code there. The tag stays BCP 47 "id".
    ID("id", "Bahasa Indonesia"),
    VI("vi", "Tiếng Việt"),
    UK("uk", "Українська"),
    RU("ru", "Русский"),
    HI("hi", "हिन्दी"),
    AR("ar", "العربية"),
    ;

    companion object {
        /**
         * The first language in a BCP 47 list ("tr-TR,en" from `LocaleList.toLanguageTags()`, or a single tag).
         * Empty, null or a language the app has no strings for reads as SYSTEM.
         */
        fun fromLanguageTags(tags: String?): AppLanguage {
            // lowercase() is locale-invariant, so "TR" never becomes "tr" with a dotless ı on a Turkish phone.
            val first = tags?.substringBefore(',')?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_')
            // Java and Android before 34 may still name Indonesian by its old code.
            val current = if (first == "in") "id" else first
            return entries.firstOrNull { it.tag != null && it.tag == current } ?: SYSTEM
        }
    }
}
