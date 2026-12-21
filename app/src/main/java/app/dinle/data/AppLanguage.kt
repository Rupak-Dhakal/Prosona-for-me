package app.dinle.data

/** The UI language picked in Settings. SYSTEM follows the phone; the app ships English, Turkish, Spanish and German strings. */
enum class AppLanguage(val tag: String?) {
    SYSTEM(null),
    EN("en"),
    TR("tr"),
    ES("es"),
    DE("de"),
    ;

    companion object {
        /**
         * The first language in a BCP 47 list ("tr-TR,en" from `LocaleList.toLanguageTags()`, or a single tag).
         * Empty, null or a language the app has no strings for reads as SYSTEM.
         */
        fun fromLanguageTags(tags: String?): AppLanguage {
            // lowercase() is locale-invariant, so "TR" never becomes "tr" with a dotless ı on a Turkish phone.
            val first = tags?.substringBefore(',')?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_')
            return entries.firstOrNull { it.tag != null && it.tag == first } ?: SYSTEM
        }
    }
}
