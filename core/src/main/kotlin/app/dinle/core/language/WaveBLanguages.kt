package app.dinle.core.language

import app.dinle.core.model.BookLanguage
import app.dinle.core.prosody.LanguageProsodyRules
import app.dinle.core.text.ArabicNumbers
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
 *
 * Hindi ends a sentence with a danda and has no capitals ([SentenceMarks.HINDI]). A dot is its abbreviation mark ("डॉ.")
 * and, in some modern books, a full stop, so the list holds the titles and the names of the Latin letters ("ए. पी. जे.").
 *
 * Arabic ([SentenceMarks.ARABIC]) has no capitals either and reads from right to left. Its titles are single letters
 * ("د. أحمد", "أ.د. سمير"), which the Segmenter knows as initials. Only the doctor's is written out for the voice: espeak
 * reads "د." as "الدكتور" but takes the dot for a sentence end, and the main voice reads a bare letter.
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
        LanguageProfile(
            BookLanguage.HI,
            endonym = "हिन्दी",
            readBySupertonic = true,
            devanagari = true,
            // Not the initial "आई": it is also "came", which ends many a sentence in a book that prints full stops.
            nonBreaking = words(
                "डॉ डा प्रो श्री पं कु स्व मु पृ सं क्र मो रु नं जि कं लि वि.सं ई.पू उ.प्र म.प्र " +
                    "ए बी सी डी ई एफ जी एच जे के एल एम एन ओ पी क्यू आर एस टी यू वी डब्ल्यू एक्स वाई",
            ),
            sentenceMarks = SentenceMarks.HINDI,
            pageWord = "पृष्ठ",
            pagesWord = "पृष्ठ",
            previewLine = "शाम शांत थी, और सड़क के किनारे दीये एक-एक करके जल उठे।",
            introduction = "नमस्ते, मैं %s हूँ।",
            // Conjuncts, nukta letters, an abbreviation, and a danda after a question.
            voiceTestLine = "“क्या डॉ. शर्मा ३ मई को आएँगे?” हाँ। वे ज़रूर पढ़ेंगे, क्योंकि ज्ञान ही सच्ची शक्ति है।",
        ),
        LanguageProfile(
            BookLanguage.AR,
            endonym = "العربية",
            readBySupertonic = true,
            isRtl = true,
            arabicScript = true,
            nonBreaking = words("صص مج تح"),
            expansions = linkedMapOf("أ.د." to "الأستاذ الدكتور", "أ. د." to "الأستاذ الدكتور", "د." to "الدكتور"),
            sentenceMarks = SentenceMarks.ARABIC,
            prosodyRules = LanguageProsodyRules.ARABIC,
            spellNumbers = ArabicNumbers::units,
            pageWord = "الصفحة",
            pagesWord = "الصفحات",
            previewLine = "كان المساء هادئًا، وعلى طول الشارع أضاءت المصابيح واحدًا تلو الآخر.",
            introduction = "مرحبًا، أنا %s.",
            // ض ظ ع غ ق, a hamza on each seat, harakat, a number, an abbreviation, and the Arabic ؟ ، ؛.
            voiceTestLine = "«هل يصل د. مؤنس في ٣ مايو؟» نعم؛ سيقرأ ضيوفُه القصّةَ بعد الظهر، ثم يسأل الأطفال عن آخر فصل!",
        ),
    )

    private fun words(list: String): Set<String> = list.split(' ').toSet()
}
