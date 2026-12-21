package app.dinle.core.language

import app.dinle.core.model.BookLanguage
import app.dinle.core.prosody.LanguageProsodyRules
import app.dinle.core.text.SentenceMarks

/** How a language writes speech, for the languages that share a style: its sentence marks and prosody go together. */
private enum class QuoteStyle(val marks: SentenceMarks, val prosody: LanguageProsodyRules) {
    /** `“…”` and `«…»`. */
    PLAIN(SentenceMarks.DEFAULT, LanguageProsodyRules.BASE),

    /** `« … »`, with spaces inside. */
    FRENCH(SentenceMarks.FRENCH, LanguageProsodyRules.BASE),

    /** `”…”` and `»…»`. */
    SAME_MARK(SentenceMarks.SAME_MARK, LanguageProsodyRules.SAME_MARK),

    /** `„…”`, `„…“` and `»…«`. */
    LOW_HIGH(SentenceMarks.LOW_HIGH, LanguageProsodyRules.LOW_HIGH),

    /** The same two, in languages that also write an ordinal with a dot ("3. října"). */
    SAME_MARK_ORDINALS(SentenceMarks.SAME_MARK_ORDINALS, LanguageProsodyRules.SAME_MARK),
    LOW_HIGH_ORDINALS(SentenceMarks.LOW_HIGH_ORDINALS, LanguageProsodyRules.LOW_HIGH),
}

/**
 * v1.8.0 Wave A: 14 languages in Latin script, at Tier 1. Supertonic 3 reads them all; no voice is cast automatically
 * before an ear audit, no comma breath is taken and no abbreviation is expanded.
 *
 * The abbreviation lists hold only tokens that hardly ever end a sentence, because a missing one costs a pause and a
 * wrong one glues two sentences together: French "vol." or "art.", Polish "im." (also "them") and every "etc." are left
 * out. A single capital ("M. Dupont") needs no entry. They decide segments, so a later change is a pipeline change.
 */
internal object WaveALanguages {
    val rows: List<LanguageProfile> = listOf(
        row(
            BookLanguage.FR, "Français", QuoteStyle.FRENCH, page = "Page", pages = "Pages",
            abbreviations = "mm mme mlle dr pr st ste av bd p pp chap fig cf env éd ex n",
            preview = "La soirée était calme, et les réverbères s'allumaient un à un le long de la rue.",
            introduction = "Bonjour, je suis %s.",
            test = "« Où est M. Lefèvre ? » Là-bas, ça brûle : l'œuvre du garçon, le 14 août !",
        ),
        row(
            BookLanguage.PT, "Português", QuoteStyle.PLAIN, page = "Página", pages = "Páginas",
            espeakVoice = "pt-br", // most Piper voices are Brazilian; a pt_PT model names its own voice
            abbreviations = "sr sra srs sras srta dr dra drs prof profa eng av pág págs núm vol cap fig sto sta ex p v cf séc tel exmo exma",
            preview = "A noite estava calma, e os candeeiros acendiam-se um a um ao longo da rua.",
            introduction = "Olá, eu sou %s.",
            test = "O Sr. João não vem amanhã? Três irmãs trouxeram maçãs, pães e limões à avó.",
        ),
        row(
            BookLanguage.ID, "Bahasa Indonesia", QuoteStyle.PLAIN, page = "Halaman", pages = "Halaman",
            abbreviations = "dr drs prof ir h hj kh tn ny sdr yth no hlm jl bpk pt st",
            preview = "Malam itu tenang, dan lampu-lampu dinyalakan satu per satu di sepanjang jalan.",
            introduction = "Halo, saya %s.",
            test = "Apakah Dr. Siti sudah datang? Belum, ia masih menunggu 3 orang temannya di Jl. Merdeka!",
        ),
        row(
            BookLanguage.VI, "Tiếng Việt", QuoteStyle.PLAIN, page = "Trang", pages = "Trang",
            abbreviations = "ts ths gs pgs bs ks tp tr nxb",
            preview = "Buổi tối yên tĩnh, và những ngọn đèn lần lượt được thắp lên dọc theo con phố.",
            introduction = "Xin chào, tôi là %s.",
            test = "Anh có đến TP. Hồ Chí Minh không? Có chứ, tôi sẽ ở đó 3 ngày với bà ngoại và cả nhà!",
        ),
        row(
            BookLanguage.SV, "Svenska", QuoteStyle.SAME_MARK, page = "Sida", pages = "Sidor",
            abbreviations = "dr prof hr fr bl.a t.ex d.v.s s.k f.d t ex bl a dvs ca nr kap kl resp",
            preview = "Kvällen var stilla, och lyktorna tändes en efter en längs gatan.",
            introduction = "Hej, jag heter %s.",
            test = "”Kommer dr. Åkesson i morgon?” Ja, kl. 5, och sju sjösjuka sjömän äter räkor på ön!",
        ),
        row(
            BookLanguage.DA, "Dansk", QuoteStyle.LOW_HIGH_ORDINALS, page = "Side", pages = "Sider",
            abbreviations = "dr prof hr fr bl.a f.eks d.v.s bl a f eks dvs ca nr kap kl s jf skt evt inkl",
            preview = "Aftenen var stille, og lygterne blev tændt en efter en langs gaden.",
            introduction = "Hej, jeg hedder %s.",
            test = "»Kommer hr. Sørensen den 3. maj?« Ja, og han spiser rødgrød med fløde på åen!",
        ),
        row(
            BookLanguage.FI, "Suomi", QuoteStyle.SAME_MARK_ORDINALS, page = "Sivu", pages = "Sivut",
            abbreviations = "esim ks ts nk prof tri toht hra rva nti mm n s klo nro vrt ent synt kuol os",
            preview = "Ilta oli hiljainen, ja lyhdyt syttyivät yksi kerrallaan kadun varrella.",
            introduction = "Hei, minä olen %s.",
            test = "”Tuleeko tri Mäkinen 3. toukokuuta?” Kyllä, ja hän syö mökillä hyvää kalakeittoa!",
        ),
        row(
            BookLanguage.IT, "Italiano", QuoteStyle.PLAIN, page = "Pagina", pages = "Pagine",
            abbreviations = "sig sigg sig.ra sig.na dott dott.ssa prof prof.ssa avv ing arch on mons geom rag pag pagg p pp " +
                "cap fig vol es cfr ca s n nr art",
            preview = "La sera era tranquilla, e i lampioni si accendevano uno a uno lungo la strada.",
            introduction = "Ciao, sono %s.",
            test = "«Perché il sig. Rossi non c'è?» È già partito: gli gnocchi, però, li ha mangiati così!",
        ),
        row(
            BookLanguage.NL, "Nederlands", QuoteStyle.LOW_HIGH, page = "Pagina", pages = "Pagina's",
            abbreviations = "dhr mevr mw mej dr drs prof ir ing mr jhr ds st bijv nr blz p pag ca d.w.z m.a.w o.a t.a.v i.p.v " +
                "vgl resp evt incl excl zgn",
            preview = "De avond was stil, en langs de straat gingen de lantaarns één voor één aan.",
            introduction = "Hallo, ik ben %s.",
            test = "‘Komt dhr. De Vries vandaag?’ Nee, maar zijn zus eet ’s avonds graag geitenkaas en uiensoep!",
        ),
        row(
            BookLanguage.PL, "Polski", QuoteStyle.LOW_HIGH_ORDINALS, page = "Strona", pages = "Strony",
            abbreviations = "prof p św ul al pl inż hab doc ks o gen płk kpt por tzw tzn np m.in m in ok str s rozdz t red wyd " +
                "zob ur zm godz",
            preview = "Wieczór był cichy, a latarnie zapalały się jedna po drugiej wzdłuż ulicy.",
            introduction = "Dzień dobry, nazywam się %s.",
            test = "„Czy prof. Żółkiewska przyjdzie 3. dnia?” Tak, a źrebię i gęś są już w szczęśliwej wsi!",
        ),
        row(
            BookLanguage.CS, "Čeština", QuoteStyle.LOW_HIGH_ORDINALS, page = "Strana", pages = "Strany",
            abbreviations = "p pí sl dr ing mgr mudr judr phdr prof doc bc sv tzv tj např popř resp cca č str s kap ul nám gen " +
                "plk kpt mj r",
            preview = "Večer byl tichý a lucerny se podél ulice rozsvěcely jedna po druhé.",
            introduction = "Dobrý den, jmenuji se %s.",
            test = "„Přijde p. Dvořák 3. října?“ Ano, a jeho dcera říká, že kůň běží příliš rychle!",
        ),
        row(
            BookLanguage.HU, "Magyar", QuoteStyle.LOW_HIGH_ORDINALS, page = "Oldal", pages = "Oldal",
            abbreviations = "dr prof ifj id özv gr br st kb ill pl ún vö ld",
            preview = "Csendes volt az este, és az utca mentén sorra gyúltak ki a lámpák.",
            introduction = "Jó napot, %s vagyok.",
            test = "„Eljön dr. Kovács május 3. napján?” Igen, és a hűvös erdőben gyönyörű őzeket látunk!",
        ),
        row(
            BookLanguage.HR, "Hrvatski", QuoteStyle.LOW_HIGH_ORDINALS, page = "Stranica", pages = "Stranice",
            hasPiperVoices = false,
            abbreviations = "g gđa gđica dr prof mr ing sv npr tj tzv br str ul gl red čl usp odn",
            preview = "Večer je bila tiha, a svjetiljke su se palile jedna po jedna duž ulice.",
            introduction = "Bok, ja sam %s.",
            test = "„Dolazi li dr. Šarić 3. svibnja?” Da, a njezina kći čuva ždrijebe i đake u Đakovu!",
        ),
        row(
            BookLanguage.RO, "Română", QuoteStyle.LOW_HIGH, page = "Pagina", pages = "Paginile",
            abbreviations = "dl d-l dna d-na dra dr prof ing av str bd jud nr pag p cap vol fig art sf ex lt cca ed",
            preview = "Seara era liniștită, iar felinarele se aprindeau unul câte unul de-a lungul străzii.",
            introduction = "Bună, eu sunt %s.",
            test = "„Vine dl. Țurcanu mâine?” Da, și fetița lui își dorește o pâine caldă în Piața Mare!",
        ),
    )

    private fun row(
        language: BookLanguage,
        endonym: String,
        quotes: QuoteStyle,
        page: String,
        pages: String,
        abbreviations: String,
        preview: String,
        introduction: String,
        test: String,
        espeakVoice: String = language.tag,
        hasPiperVoices: Boolean = true,
    ): LanguageProfile = LanguageProfile(
        language,
        endonym = endonym,
        readBySupertonic = true,
        hasPiperVoices = hasPiperVoices,
        espeakVoice = espeakVoice,
        nonBreaking = abbreviations.split(' ').toSet(),
        sentenceMarks = quotes.marks,
        prosodyRules = quotes.prosody,
        pageWord = page,
        pagesWord = pages,
        previewLine = preview,
        introduction = introduction,
        voiceTestLine = test,
    )
}
