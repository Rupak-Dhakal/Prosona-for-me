package app.dinle.core.language

import app.dinle.core.model.BookLanguage
import app.dinle.core.prosody.LanguageProsodyRules
import app.dinle.core.text.SentenceMarks

/**
 * v1.8.0 Wave B: languages beyond the Latin script, at Tier 1 like [WaveALanguages]: both engines read them, no voice is
 * cast automatically before an ear audit, no comma breath is taken and no abbreviation is expanded.
 *
 * Ukrainian and Russian quote with `«…»`, nest `„…“` inside and open a line of dialogue with an em dash, all covered by
 * the low-high marks. Neither writes an ordinal with a dot ("3 мая", "3-й"), so a number and a dot end the sentence.
 *
 * As in Wave A the abbreviations are only those that hardly ever end a sentence. Left out on purpose: "г.", "м." and "ст."
 * (year, metre or century as often as city or article), Russian "им." (also "them"), "рис." (also "rice"), and "д." and
 * "п.", which end "и т. д." and "и т. п.". They decide segments, so a later change is a pipeline change.
 */
internal object WaveBLanguages {
    val rows: List<LanguageProfile> = listOf(
        LanguageProfile(
            BookLanguage.UK,
            endonym = "Українська",
            readBySupertonic = true,
            nonBreaking = words("проф акад доц інж ім св о гр тов вул просп пл пров бул наб буд кв корп обл оз стор с т гл табл напр т.зв т.ч зам зав"),
            sentenceMarks = SentenceMarks.LOW_HIGH,
            prosodyRules = LanguageProsodyRules.EAST_SLAVIC,
            pageWord = "Сторінка",
            pagesWord = "Сторінки",
            previewLine = "Вечір був тихий, і вздовж вулиці один за одним засвічувалися ліхтарі.",
            introduction = "Привіт, я %s.",
            // і ї є ґ, the apostrophe, щ, and an abbreviation.
            voiceTestLine = "«Чи приїде проф. Ґалаґан 3 травня?» — Так, і його п’ятеро онуків їстимуть борщ із галушками!",
        ),
        LanguageProfile(
            BookLanguage.RU,
            endonym = "Русский",
            readBySupertonic = true,
            nonBreaking = words("проф акад доц инж св о гр тов ул просп пл пер бул наб кв корп обл оз стр с т гл табл напр т.е т.к т.н зам зав"),
            sentenceMarks = SentenceMarks.LOW_HIGH,
            prosodyRules = LanguageProsodyRules.EAST_SLAVIC,
            pageWord = "Страница",
            pagesWord = "Страницы",
            previewLine = "Вечер был тихим, и вдоль улицы один за другим зажигались фонари.",
            introduction = "Привет, я %s.",
            // ё ы щ ъ, a word-final soft sign, and an abbreviation.
            voiceTestLine = "«Приедет ли проф. Щёголев 3 мая?» — Да, и вся его семья съест ещё тёплый хлеб с сыром!",
        ),
    )

    private fun words(list: String): Set<String> = list.split(' ').toSet()
}
