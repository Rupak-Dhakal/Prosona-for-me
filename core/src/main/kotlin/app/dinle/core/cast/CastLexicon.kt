package app.dinle.core.cast

import app.dinle.core.model.BookLanguage

/**
 * v1.5.0 spec §2.3: the embedded word lists, all lowercase (folded with the book's locale before lookup). Kept as
 * space-separated strings, split once on first use: the whole file stays far below the 40 KB budget.
 */
internal object CastLexicon {
    private fun words(vararg parts: String): Set<String> =
        parts.flatMap { it.trim().split(Regex("\\s+")) }.filter { it.isNotEmpty() }.toHashSet()

    // ---- given names (common modern ones plus the classic and Shakespearean names books use) ----

    private val englishFemale: Set<String> by lazy {
        words(
            "abigail ada adela adelaide agatha agnes alice alicia amanda amelia amy anastasia andrea angela anita ann anna",
            "anne annie antonia arabella ariel audrey barbara beatrice becky bella bertha beth betsy betty bianca blanche",
            "bridget caroline carolyn catherine cecilia cecily celia charlotte chloe christina christine clara clarissa",
            "claudia constance cora cordelia cressida cynthia daisy deborah delia desdemona diana dinah dolly dora dorothea",
            "dorothy edith edna eleanor elinor eliza elizabeth ella ellen elsie emilia emily emma esther ethel eugenie eva",
            "eve evelyn fanny florence frances gertrude grace gwendolen hannah harriet helen helena henrietta hermia",
            "hermione hester hilda imogen irene isabel isabella isabelle ivy jane janet jean jemima jennifer jenny jessica",
            "jo joan josephine judith julia juliet june katharine katherine kate kathleen kitty laura lavinia leah lilian",
            "lily lizzie lois louisa louise lucia lucy lydia mabel madeline maggie margaret maria marian marianne marie",
            "marilla martha mary matilda maud meg mildred milly miranda molly nancy nell nellie nerissa nora octavia olive",
            "olivia ophelia pamela patience pauline peggy penelope perdita phoebe polly portia priscilla prudence rachel",
            "rebecca regan rosalind rosamond rose rosie ruth sally sarah sophia sophie stella susan susanna sybil sylvia",
            "tess theresa ursula victoria viola violet virginia winifred",
            "sibyl justine",
        )
    }

    private val englishMale: Set<String> by lazy {
        words(
            "aaron abraham adam adrian albert alexander alfred algernon allan ambrose andrew angelo anthony antonio",
            "archibald arthur augustus banquo barnaby bartholomew basil ben benedick benjamin benvolio bernard bernardo",
            "bertram bob brutus caesar cassio cassius cecil cedric charles charley christopher claudio claudius colin",
            "cornelius cyril daniel david denis dick donald duncan edgar edmund edward edwin elijah ernest eugene ezra",
            "fabian ferdinand fitzwilliam fortinbras francis francisco frank frederick gabriel george gerald gilbert",
            "gonzalo gregory guildenstern guy hal hamlet hans harold harry henry herbert horace horatio horatius hugh iago",
            "ian isaac jack jacob james jasper jeremiah jerry jim joe john jonathan joseph joshua julian julius kenneth",
            "laertes lancelot laurence lear leonard leonato leontes lewis lorenzo louis lucius luke lysander macbeth",
            "macduff malcolm malvolio marcellus mark martin matthew maurice mercutio michael montague nathan nathaniel",
            "ned nicholas noah oberon oliver orlando orsino osric oswald othello owen patrick paul percy peter philip pip",
            "polonius prospero ralph raymond reynaldo richard robert robin roderigo roger romeo ronald rosencrantz rupert",
            "samuel sebastian silas simon solomon stephen thomas timothy toby tom tony tybalt victor vincent walter",
            "wilfred william willoughby",
            "barnardo voltemand clerval walton campbell flask bildad daggoo tashtego fleece perth ishmael ahab starbuck",
            "stubb queequeg peleg",
        )
    }

    private val turkishFemale: Set<String> by lazy {
        words(
            "ayla aylin ayşe aysel aysun ayten bahar banu berna betül burcu canan cemile ceren cennet derya deniz dilek",
            "döndü dudu ebru elif emel emine esra eda feride fatma fatoş figen filiz fikriye gamze gonca gül gülay güler",
            "gülizar gülsüm gülten hacer hale halide hanife hatice havva hayriye hülya ipek kadriye kamile kevser leman",
            "leyla lale makbule meliha melek meltem meral merve mihriban mukaddes müzeyyen nazan nazlı necla nermin neriman",
            "nesrin nevin nezihe nihal nilüfer nur nuran nurhan pakize pembe perihan rabia rana rukiye sabiha safiye",
            "saliha selma semra sevda sevgi sevim seyhan sibel songül suna şükran şule tülay tülin türkan ümran yasemin",
            "yıldız zehra zekiye zeliha zerrin zeynep zübeyde züleyha",
            "muazzez şahinde bihter firdevs füsun seniha münevver nalan peyker günseli nurten nurdan gülden",
        )
    }

    private val turkishMale: Set<String> by lazy {
        words(
            "abdullah adem ahmet ali arif aslan bayram bekir burak cafer can celal cemal cengiz cevdet cevat davut",
            "doğan ekrem emin emre enver erdem erol ertuğrul eşref faruk ferhat fikret fuat gökhan güven halil haluk",
            "hamdi hasan haydar hayri hikmet hilmi hüseyin hüsnü ibrahim ilhan ilyas ismail ismet kadir kâmil kamil kemal",
            "kenan kerem kerim lütfi mahmut mehmet memduh mesut metin murat musa mustafa naci nazım necati necip nihat",
            "nuri oğuz orhan osman ömer ramazan rasim recep refik remzi reşat rıfat rıza sabri sadık salih selahattin",
            "selim sermet şevket şükrü süleyman tahsin talat tarık tayfun tevfik turgut ufuk ümit vedat veli yahya",
            "yakup yaşar yavuz yunus yusuf zafer zeki ziya",
            "şakir raif behlül adnan olric memed",
        )
    }

    private val spanishFemale: Set<String> by lazy {
        words(
            "adela adriana alba alejandra alicia amalia amparo ana andrea ángela angustias antonia aurora beatriz blanca",
            "carmen carolina catalina cecilia clara concepción consuelo cristina dolores elena elisa elvira emilia",
            "encarnación esperanza estela eugenia eva fernanda gloria graciela inés isabel josefa juana julia laura",
            "leonor lucía luisa lola manuela margarita maría marta mercedes milagros natalia nuria paloma paula pilar",
            "raquel rocío rosa rosario sara silvia sofía soledad susana teresa trinidad valentina verónica victoria",
        )
    }

    private val spanishMale: Set<String> by lazy {
        words(
            "adolfo agustín alberto alejandro alfonso álvaro andrés ángel antonio arturo baltasar bernardo carlos",
            "cristóbal daniel diego eduardo emilio enrique ernesto esteban felipe fernando francisco gabriel gonzalo",
            "gregorio guillermo gustavo ignacio jaime javier jesús joaquín jorge josé juan julián julio leandro lorenzo",
            "luis manuel marcos mario martín mateo miguel nicolás óscar pablo paco pedro pepe rafael ramón ricardo",
            "roberto rodrigo salvador santiago sebastián sergio tomás vicente víctor",
        )
    }

    private val germanFemale: Set<String> by lazy {
        words(
            "agathe agnes anke anna annette anneliese barbara berta birgit brigitte charlotte christa clara dora",
            "doris effi elfriede elisabeth elke elsa else emma erika frieda gabriele gertrud greta gretchen hanna hannah",
            "hedwig heike helene helga hildegard ilse ingrid irmgard johanna julia jutta karin katharina käthe klara",
            "lena liesel lotte luise margarete maria marie marlene martha monika petra renate rosa ruth sabine sophie",
            "susanne ursula ute waltraud",
        )
    }

    private val germanMale: Set<String> by lazy {
        words(
            "albrecht alfred andreas anton arnold august bernhard bruno christian christoph dieter dietrich eberhard",
            "egon emil erich ernst felix franz friedrich fritz georg gerhard gottfried günter gustav hans hansi heinrich",
            "heinz helmut herbert hermann horst jakob joachim johann johannes josef jürgen karl klaus konrad kurt",
            "ludwig manfred martin matthias max moritz otto paul peter rainer reinhard rudolf siegfried stefan thomas",
            "ulrich uwe walter werner wilhelm wolfgang",
        )
    }

    private fun nameLists(language: BookLanguage): Pair<Set<String>, Set<String>> = when (language) {
        BookLanguage.EN -> englishFemale to englishMale
        BookLanguage.TR -> turkishFemale to turkishMale
        BookLanguage.ES -> spanishFemale to spanishMale
        BookLanguage.DE -> germanFemale to germanMale
    }

    /**
     * The given-name gender, or null. The other language's list is the fallback (Ophelia in a Turkish play); Spanish
     * and German books fall back to the English list, then the Turkish one.
     */
    fun givenNameGender(token: String, language: BookLanguage): VoiceGender? {
        val fallbacks = when (language) {
            BookLanguage.EN -> listOf(BookLanguage.TR)
            BookLanguage.TR -> listOf(BookLanguage.EN)
            BookLanguage.ES, BookLanguage.DE -> listOf(BookLanguage.EN, BookLanguage.TR)
        }
        for (lists in (listOf(language) + fallbacks).map(::nameLists)) {
            if (token in lists.first) return VoiceGender.FEMALE
            if (token in lists.second) return VoiceGender.MALE
        }
        return null
    }

    // ---- titles and kinship words (§2.3): both languages' lists apply to every book ----

    val maleTitles: Set<String> by lazy {
        words(
            "mr mister sir lord king prince duke earl count baron emperor father uncle brother son grandfather husband",
            "master monsieur signor señor herr captain colonel general major sergeant friar monk abbot bishop",
            "gentleman man boy lad",
            "bey efendi ağa paşa baba amca dayı dede ağabey abi oğul oğlan bay hoca usta hacı molla şeyh",
            "kaymakam müdür muhtar komiser kaptan çavuş onbaşı yüzbaşı imam kadı reis",
        )
    }

    val femaleTitles: Set<String> by lazy {
        words(
            "mrs miss ms madam madame mistress lady queen princess duchess countess baroness empress mother aunt sister",
            "daughter grandmother wife nurse maid nun abbess dame mademoiselle signora señora frau woman girl lass",
            "hanım hanımefendi anne teyze hala abla nine kız bayan hatun kadın",
        )
    }

    /** Titles that stand next to a name and are part of it ("Mr. Darcy", "Ali Bey"). */
    val nameTitles: Set<String> by lazy {
        words(
            "mr mrs miss ms dr sir lady lord king queen prince princess duke duchess captain colonel uncle aunt father",
            "mother master mistress madam madame saint st m",
            "bey hanım efendi ağa paşa hoca usta hacı dede nine teyze amca dayı abla ağabey",
        )
    }

    /** Titles written after the name in Turkish ("Ali Bey"). */
    val postNameTitles: Set<String> by lazy { words("bey hanım efendi hanımefendi ağa paşa hoca usta dede nine") }

    val youngWords: Set<String> by lazy {
        words(
            "boy girl child young youth lad lass kid little baby infant page prince princess",
            "çocuk genç delikanlı küçük bebek oğlan kız",
        )
    }

    val matureWords: Set<String> by lazy {
        words(
            "old elder elderly aged ancient grandfather grandmother grandsire king queen ghost widow",
            "ihtiyar yaşlı dede nine büyükbaba büyükanne kocakarı ihtiyarı",
        )
    }

    /** Classic characters the books themselves make old (the King's counsellor, Lear, the Pequod's captains). */
    val matureNames: Set<String> by lazy { words("polonius lear gonzalo capulet egeus priam nestor ahab bildad peleg") }

    /** English pronouns that vote in a play's mentions (DramaScanner); Turkish has no gendered pronoun. */
    val malePronouns: Set<String> by lazy { words("he him his himself") }
    val femalePronouns: Set<String> by lazy { words("she her hers herself") }

    // ---- speech verbs (§2.2), in the forms novels use ----

    val englishSpeechVerbs: Set<String> by lazy {
        words(
            "said says say asked asks replied replies answered answers whispered whispers shouted shouts murmured",
            "murmurs cried cries exclaimed exclaims added adds called calls continued muttered sighed snapped",
            "retorted remarked interrupted protested demanded inquired enquired observed returned laughed",
        )
    }

    val turkishSpeechVerbs: Set<String> by lazy {
        words(
            "dedi diyor der derdi demiş sordu soruyor sormuş yanıtladı yanıtlıyor cevapladı cevaplıyor fısıldadı",
            "fısıldıyor bağırdı bağırıyor haykırdı mırıldandı mırıldanıyor ekledi söyledi söylüyor söylemiş",
            "seslendi",
        )
    }

    val spanishSpeechVerbs: Set<String> by lazy {
        words(
            "dijo dice decía preguntó pregunta preguntaba respondió responde contestó contesta susurró susurra gritó",
            "grita murmuró murmura exclamó exclama añadió añade llamó continuó suspiró replicó repuso insistió",
            "interrumpió protestó exigió observó explicó admitió advirtió",
        )
    }

    val germanSpeechVerbs: Set<String> by lazy {
        words(
            "sagte sagt fragte fragt antwortete antwortet erwiderte erwidert flüsterte flüstert rief ruft schrie",
            "schreit murmelte murmelt meinte meint fügte entgegnete seufzte fuhr bemerkte unterbrach protestierte",
            "verlangte erklärte gab",
        )
    }

    fun speechVerbs(language: BookLanguage): Set<String> = when (language) {
        BookLanguage.EN -> englishSpeechVerbs
        BookLanguage.TR -> turkishSpeechVerbs
        BookLanguage.ES -> spanishSpeechVerbs
        BookLanguage.DE -> germanSpeechVerbs
    }

    /** Capitalised words that are never a speaker's name. */
    val notNames: Set<String> by lazy {
        words(
            "i i'm i'll i've i'd you he she it we they me him her us them my your his its our their the a an and but or",
            "so then there here this that these those what who whom whose when where why how yes no not oh ah well",
            "now yet still if though although because while after before as at by for from in into of on to with",
            "mr mrs miss ms dr sir lady lord said says asked replied one two all some none every each god heaven",
            "chapter part book act scene",
            "ben sen o biz siz onlar bu şu bunlar şunlar ve ama fakat ancak çünkü eğer evet hayır ne neden niçin nasıl",
            "kim kimi nerede şimdi sonra önce bir iki her hiç belki ya da de ki diye dedi sordu allah tanrı bölüm",
        )
    }

    /**
     * v1.7.1 device fix (lecture notes): nationalities, languages, periods and movements, religions and compass words.
     * Expository prose capitalises them mid-sentence ("the first American man of letters"), which is how ProseScanner
     * otherwise learns a name, so on their own they never name a speaker. Given names are deliberately absent
     * ("Christian" is Bunyan's pilgrim): a name is only refused when every word of it is in this list or
     * [studyLabels], so "Roman Polanski" still stands. Turkish words are lowercase in the Turkish locale.
     */
    val nonPersonWords: Set<String> by lazy {
        words(
            "american british english french german spanish russian italian dutch irish scottish welsh turkish roman greek",
            "european african asian victorian edwardian georgian elizabethan romantic modernist creole cajun catholic",
            "protestant gothic modern western eastern northern southern",
            "amerikan amerikalı ingiliz fransız alman ispanyol rus italyan hollandalı türk osmanlı yunan roma romalı",
            "avrupalı modern",
        )
    }

    /**
     * Section labels of study notes and textbooks ("Source:", "Theme:", "Not:", "Örnek:"). Neither a speaker in prose
     * nor a cue in a play: a capitals line "SUMMARY:" or "ÖZET:" is a heading, not "Summary" talking.
     */
    val studyLabels: Set<String> by lazy {
        words(
            "chapter week section unit lecture source summary theme writer author mode world reader review note notes",
            "example definition question questions answer introduction overview plot setting irony symbol symbolism tone",
            "conclusion glossary exercise key terms",
            "bölüm hafta ünite kaynak özet tema yazar not notlar örnek tanım soru sorular cevap yanıt giriş sonuç konu",
            "açıklama alıştırma",
        )
    }

    /** True when every word of [tokens] is a nationality, period or study label: no speaker is called that alone. */
    fun isNonPersonName(tokens: List<String>): Boolean =
        tokens.isNotEmpty() && tokens.all { it in nonPersonWords || it in studyLabels || it in notNames || it in numberWords }

    /**
     * Words that never stand in a speaker cue: a capitals line holding one is a shouted sentence, not a name
     * ("BEN DE GELDİM:", "AND SO TO BED:"). "of" and "the" are left to DramaScanner (they may sit inside a title).
     */
    val cueFunctionWords: Set<String> by lazy {
        words(
            "and or but nor so is are was were be been am do does did have has had will would shall should can could may",
            "might must not no yes to in on at by for from with into as if then than that this these those it its i you",
            "he she we they me him us them my your his her our their what why how when where who which there here",
            "said says say go goes went come came see saw know knew think tell told let get got make made",
            "ve veya ile ama fakat ki de da mi mı mu mü ne bu şu o ben sen biz siz onlar beni seni bana sana için gibi",
            "kadar daha çok pek hiç her bir var yok değil diye ise eğer şimdi sonra önce artık nasıl neden niye",
        )
    }

    /**
     * v1.5.0 device fix (Kuyucaklı Yusuf): Turkish words a novel capitalises at a sentence start next to a speech verb
     * ("Genç dedi", "Sonra sordu"). Prose only: a play may still cue "GENÇ KIZ:".
     */
    val turkishProseStopWords: Set<String> by lazy {
        words(
            "genç sıra sesi sözü yüzü gözleri ellerini artık hemen birden yine gene bütün herkes kimse hepsi öbürü öteki",
            "bunu şunu onu bana sana ona bize size buna şuna oraya burada orada nereye dışarı içeri galiba herhalde acaba",
            "demek peki tamam haydi hadi elbette tabii zaten bile asıl gerçekten yalnız sadece oysa halbuki üstelik",
            "sonra şimdi nihayet fakat ancak çünkü bunun onun öyle böyle şöyle belki sanki tıpkı",
        )
    }

    /** First words of play structure lines ("ACT I", "Perde II"); never a speaker. */
    val structuralWords: Set<String> by lazy {
        words(
            "act scene prologue epilogue chapter part book induction dramatis personae persons interlude finis",
            "contents preface introduction appendix notes footnotes",
            "perde sahne bölüm kısım kitap önsöz sonsöz giriş kişiler oyun son içindekiler dekor",
        )
    }

    /** Spelled-out numbers after a structural word ("Act One", "Birinci Perde" is caught by the first word). */
    val numberWords: Set<String> by lazy {
        words(
            "one two three four five six seven eight nine ten first second third fourth fifth sixth seventh last",
            "bir iki üç dört beş altı yedi sekiz dokuz on birinci ikinci üçüncü dördüncü beşinci son",
        )
    }

    /** Stage directions that start a line ("Enter Ghost.", "Girer."). */
    val stageDirectionStarts: Set<String> by lazy {
        words("enter enters exit exits exeunt re-enter reenter manet manent flourish alarum sennet", "girer girerler çıkar çıkarlar")
    }
}
