package app.dinle.core.cast

import app.dinle.core.cast.CastFixtures.chapter
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.ChapterText

/**
 * v1.7.1 device fix fixtures. The lecture notes are shaped like the PDF that came back as a PROSE cast of "American",
 * "Major" and "Trevor": 14 weekly sections of labelled lines (Source, Writer, Mode, Theme), analytical paragraphs,
 * quoted story titles and terms, review questions, and a few speech-verb quotations lifted from the stories. As
 * PdfChapterBuilder makes them, "Week N" lines are plain paragraphs and the chapters are page chunks, not weeks.
 */
internal object StudyNotesFixtures {
    private data class Story(val author: String, val title: String, val year: Int, val mode: String, val theme: String)

    private val stories = listOf(
        Story("Washington Irving", "Rip Van Winkle", 1819, "Romanticism", "time and national change"),
        Story("Edgar Allan Poe", "The Tell-Tale Heart", 1843, "Gothic", "guilt and the unreliable mind"),
        Story("Nathaniel Hawthorne", "Young Goodman Brown", 1835, "Romanticism", "faith and hidden sin"),
        Story("Kate Chopin", "The Story of an Hour", 1894, "Realism", "freedom inside marriage"),
        Story("Charlotte Perkins Gilman", "The Yellow Wallpaper", 1892, "Realism", "confinement and the rest cure"),
        Story("O. Henry", "The Gift of the Magi", 1905, "Realism", "sacrifice and irony"),
        Story("James Joyce", "Araby", 1914, "Modernism", "desire and disillusion"),
        Story("Ernest Hemingway", "Hills Like White Elephants", 1927, "Modernism", "silence and pressure"),
        Story("Ernest Hemingway", "In Another Country", 1927, "Modernism", "loss and discipline"),
        Story("William Faulkner", "A Rose for Emily", 1930, "Southern Gothic", "decay and the past"),
        Story("Shirley Jackson", "The Lottery", 1948, "Modern fiction", "tradition and violence"),
        Story("Graham Greene", "The Destructors", 1954, "Modern fiction", "destruction and post-war youth"),
    )

    /** Twenty analytical sentences, each about twenty words; {T} is the story title, {A} its author. */
    private val analysis = listOf(
        "The opening paragraph of {T} establishes the setting quickly, and the reader is asked to notice what the narrator leaves out.",
        "Many critics read {A} as a writer who trusts the reader to infer motive from gesture rather than from explanation.",
        "The American short story of this period favours compression, so every detail in the first page usually returns later with weight.",
        "Students should mark each change in point of view, because the shift often signals a change in the reader's sympathy.",
        "A British reader of the time would have recognised the social codes that the story both relies on and quietly criticises.",
        "The central symbol is introduced early, repeated in the middle section, and transformed in the final scene of the story.",
        "Irony in {T} works on two levels: the characters misread their situation, and the reader sees the gap between word and act.",
        "The tone stays controlled even when the events become violent, and that restraint is one source of the story's lasting effect.",
        "Compare the ending with the first paragraph and decide whether the protagonist has changed or has only been revealed.",
        "The Victorian novel explained its characters at length, whereas this Modern story withholds explanation and leaves interpretation open.",
        "Pay attention to verbs of seeing and hearing, since perception is the main way the narrator guides our judgement here.",
        "The setting is not decoration: weather, light and architecture all mirror the inner state of the main character.",
        "{A} revised the manuscript several times, cutting explanatory passages so that the dialogue would carry more of the meaning.",
        "When you summarise the plot, keep the summary in the present tense and separate what happens from what it means.",
        "The minor characters function as a chorus, voicing the community's values against which the protagonist is measured.",
        "Notice how the title of {T} changes meaning once the reader reaches the last page and rereads the opening.",
        "European readers received the story differently from American readers, and the reviews of the period show that contrast clearly.",
        "The narrative voice is close to the protagonist but never identical with it, which creates a subtle distance throughout.",
        "In your essay, quote briefly and analyse at length; a long quotation without commentary does not count as evidence.",
        "The conflict is both external and internal, and the climax resolves one while leaving the other deliberately unresolved.",
    )

    private val questions = listOf(
        "Question 1: How does the setting shape the reader's expectations in the first page?",
        "Answer: It establishes the mood and hints at the conflict before any character speaks.",
        "Question 2: Identify one symbol and trace how its meaning changes across the story.",
        "Answer: Trace the first mention, the repetition in the middle, and the change in the ending.",
        "Question 3: Is the narrator reliable? Support your view with two short references to the text.",
        "Answer: Consider what the narrator omits as well as what the narrator states directly.",
    )

    /** Week-specific notes: sparse quotations, some with a speech verb, inside analytical paragraphs. */
    private fun specialNotes(story: Story): List<String> = when (story.title) {
        "Rip Van Winkle" -> listOf(
            "Washington Irving is often called the “first American man of letters”, and this story shows why his sketches were read on both sides of the Atlantic.",
        )
        "The Story of an Hour" -> listOf(
            "Louise Mallard's reaction to the news is described as a “monstrous joy”, a phrase that tells us how the narrator wants us to judge her relief.",
        )
        "The Yellow Wallpaper" -> listOf(
            "The narrator is confined by the “rest cure” that her physician husband prescribes, and the wallpaper becomes the record of her mind.",
        )
        "Hills Like White Elephants" -> listOf(
            "The couple wait at a station in the Ebro valley and talk around a decision that is never named. At one point “It's really an awfully simple operation, Jig,” said the American, and the girl does not answer him.",
            "Hemingway's iceberg method keeps the pressure under the surface of the dialogue. Later in the scene “I don't want you to do anything that you don't want to do,” the American says, though his repetition shows the opposite.",
            "The closing exchange shows how little has been resolved between them. Near the end “I'll go with you and I'll stay with you all the time,” said the American again, while the train is about to arrive.",
        )
        "In Another Country" -> listOf(
            "The hospital in Milan gathers wounded officers who sit in the machines every afternoon. During the therapy “Speak grammatically!” said the Major, insisting that discipline still matters after everything is lost.",
            "The Major has lost his wife, and his grief breaks the formal manner the narrator admired. In that scene “A man must not marry,” the Major said angrily, and then he walked to the window.",
            "The ending turns on photographs of hands that were made whole again. At the last session “I am utterly unable to resign myself,” said the Major quietly, looking out at the street below.",
        )
        "The Destructors" -> listOf(
            "Greene sets the story in a bombed London street where the Wormsley Common gang meets in a car park. When the boys argue “We'll pull it down,” Trevor said, and the gang slowly accepts his plan.",
            "Trevor is the son of an architect, and his calm manner makes the gang's violence feel almost professional. Asked about hate “All this hate and love is soft, it's hooey,” Trevor said, refusing to explain himself.",
            "The final image of the lorry driver laughing is the story's last irony. Before that moment “There'd be nothing left,” said Trevor to the others, as they stood in the wrecked house.",
        )
        "A Clean, Well-Lighted Place", "Araby" -> listOf(
            "Joyce ends the story with the boy alone in the dark bazaar, and the word “vanity” sums up the epiphany that the title “Araby” promised.",
        )
        else -> emptyList()
    }

    private fun fill(sentence: String, story: Story): String = sentence.replace("{T}", "“${story.title}”").replace("{A}", story.author)

    private fun englishWeek(week: Int): List<String> {
        val story = stories[(week - 2).coerceIn(0, stories.lastIndex)]
        val lines = ArrayList<String>()
        lines += if (week == 1) "Week 1: Introduction to Reading Skills" else if (week == 14) "Week 14: Review" else "Week $week: ${story.title}"
        lines += "Source: ${story.author}, “${story.title}” (${story.year})."
        lines += "Writer: ${story.author}, an American or British writer of the period."
        lines += "Mode: ${story.mode}"
        lines += "Theme: ${story.theme}"
        lines += "Summary"
        for (p in 0 until 6) {
            lines += (0 until 6).joinToString(" ") { s -> fill(analysis[(week * 7 + p * 6 + s) % analysis.size], story) }
        }
        if (week in 2..13) lines += specialNotes(story)
        lines += "Key terms: irony, symbol, tone, setting and point of view; see the glossary for each Definition."
        lines += "Table ${week}. Element | Example from “${story.title}” | Effect on the reader"
        lines += "Review Questions"
        lines += questions
        return lines
    }

    /** The EN lecture notes, in page chunks of four weeks (as PdfChapterBuilder would cut a 39-page PDF). */
    fun englishLectureNotes(): List<ChapterText> = (1..14).chunked(4).mapIndexed { index, weeks ->
        val lines = ArrayList<String>()
        if (index == 0) lines += "# Reading Skills I — Weekly Lecture Notes"
        weeks.forEach { lines += englishWeek(it) }
        chapter(index, BookLanguage.EN, *lines.toTypedArray())
    }

    // ---- Turkish ders notları ----

    private val turkishAnalysis = listOf(
        "Romanın ilk bölümü mekânı hızla kurar ve okurdan anlatıcının söylemediği ayrıntıları fark etmesi beklenir.",
        "Türk edebiyatı bu dönemde Batı romanını örnek alır, ancak yerli konuları ve köy hayatını öne çıkarır.",
        "Osmanlı İmparatorluğu'nun son yıllarında yazılan eserler, toplumsal değişimi bireyin iç dünyası üzerinden anlatır.",
        "Öğrenciler bakış açısındaki her değişikliği işaretlemeli, çünkü bu değişiklik okurun yakınlığını da değiştirir.",
        "Fransız natüralizminin etkisi, betimlemelerin ayrıntılı ve gözleme dayalı olmasında açıkça görülür.",
        "Merkezdeki simge eserin başında verilir, ortasında tekrarlanır ve son sahnede anlamı tamamen dönüşür.",
        "İroni iki düzeyde işler: kişiler durumlarını yanlış okur, okur ise söz ile eylem arasındaki boşluğu görür.",
        "Anlatımın tonu olaylar şiddetlendiğinde bile ölçülü kalır ve bu ölçülülük eserin kalıcı etkisini artırır.",
        "Sonu ilk paragrafla karşılaştırın ve kahramanın gerçekten değişip değişmediğine kendiniz karar verin.",
        "Mekân yalnızca bir süs değildir; hava, ışık ve mimari ana kişinin iç durumunu yansıtır.",
        "Özet yazarken olay örgüsünü şimdiki zamanla anlatın ve olanı, ne anlama geldiğinden ayırın.",
        "Yan kişiler bir koro gibi çalışır ve kahramanın ölçüldüğü toplumsal değerleri dile getirir.",
    )

    private val turkishWorks = listOf(
        "Kuyucaklı Yusuf" to "Sabahattin Ali", "İnce Memed" to "Yaşar Kemal", "Çalıkuşu" to "Reşat Nuri Güntekin",
        "Sinekli Bakkal" to "Halide Edib Adıvar", "Yaban" to "Yakup Kadri Karaosmanoğlu", "Aşk-ı Memnu" to "Halit Ziya Uşaklıgil",
    )

    private fun turkishSpecial(week: Int): List<String> = when (week) {
        3 -> listOf(
            "Roman, imparatorluğun çöküş yıllarını bir paşa konağında anlatır ve eski düzenin sesi sık sık duyulur. Bir sahnede «Bu topraklar elden gitmez,» dedi Osmanlı, ama konaktaki kimse ona inanmaz.",
            "Paşanın sözleri romanın ikinci yarısında yeniden karşımıza çıkar ve bu kez daha zayıf bir yankı bırakır. Sonra «Devlet bizimle ayakta durur,» dedi Osmanlı, sesi titreyerek.",
            "Son bölümde konak satılır ve eski düzenin temsilcisi yalnız kalır. Gitmeden önce «Hepiniz pişman olacaksınız,» dedi Osmanlı sessizce.",
        )
        6 -> listOf(
            "Yazar, İstanbul'a gelen yabancı bir ressamın gözünden şehri betimler ve bu bakış eserin ironisini besler. Bir akşam «Bu şehir hiç uyumuyor mu?» diye sordu Fransız, köprünün üstünde durarak.",
            "Ressamın şaşkınlığı, yerli kişilerin alışkanlıklarını yeni bir ışık altında gösterir. Ertesi gün «Burada herkes misafir gibi,» dedi Fransız, kahvesini bitirirken.",
            "Romanın sonunda ressam şehirden ayrılır ve gözlemleri bir mektupta toplanır. Vedalaşırken «Bir gün mutlaka döneceğim,» dedi Fransız yavaşça.",
        )
        9 -> listOf(
            "Köy romanının kahramanı, kasabaya inen yaşlı bir çiftçidir ve kasabalılar onu hep dışarıdan görür. Çarşıda «Ben bu toprağın çocuğuyum,» dedi Türk, kimseye bakmadan.",
            "Kasabadaki çatışma, toprak sahibi ile köylüler arasındaki gerginliği büyütür. Mahkemede «Hakkımı isterim,» dedi Türk, sesini yükselterek.",
            "Romanın sonunda çiftçi köyüne döner ve tarlasına yeniden sahip çıkar. Yolda «Bu dağlar beni bekler,» dedi Türk usulca.",
        )
        else -> emptyList()
    }

    private fun turkishWeek(week: Int): List<String> {
        val (work, author) = turkishWorks[week % turkishWorks.size]
        val lines = ArrayList<String>()
        lines += "Hafta $week: $work"
        lines += "Kaynak: $author, «$work» adlı roman."
        lines += "Tanım: Bu dersin konusu olan eser, «Türk romanının dönüm noktası» olarak anılır."
        lines += "Not: Okuma ödevini derse gelmeden önce tamamlayın."
        lines += "Özet"
        for (p in 0 until 5) {
            lines += (0 until 6).joinToString(" ") { s -> turkishAnalysis[(week * 5 + p * 6 + s) % turkishAnalysis.size] }
        }
        lines += turkishSpecial(week)
        lines += "Örnek: «$work» romanında mekân, kişinin ruh hâlini yansıtır."
        lines += "Soru 1: Mekân okurun beklentisini nasıl biçimlendirir?"
        lines += "Cevap: Atmosferi kurar ve çatışmayı daha kimse konuşmadan sezdirir."
        lines += "Soru 2: Bir simge seçin ve anlamının nasıl değiştiğini gösterin."
        lines += "Cevap: İlk geçtiği yeri, ortadaki tekrarını ve sondaki dönüşümünü izleyin."
        return lines
    }

    fun turkishLectureNotes(): List<ChapterText> = (1..14).chunked(4).mapIndexed { index, weeks ->
        val lines = ArrayList<String>()
        if (index == 0) lines += "# Okuma Becerileri I — Haftalık Ders Notları"
        weeks.forEach { lines += turkishWeek(it) }
        chapter(index, BookLanguage.TR, *lines.toTypedArray())
    }

    // ---- real fiction ----

    private val narration = listOf(
        "The house stood at the end of the lane, and the rain had darkened its bricks until they looked almost black.",
        "Nobody in the street remembered who had planted the chestnut tree, but everyone complained about its leaves in autumn.",
        "The kitchen smelled of coal and wet wool, and the clock above the dresser had been ten minutes slow for years.",
        "He had spent the morning walking along the river, past the warehouses and the empty boatyard, without meeting anyone.",
        "The light in the afternoon came in low across the fields and turned the hedges gold for a few minutes.",
        "She kept the letters in a biscuit tin under the bed and read them only when the house was quiet.",
        "In winter the trams ran late and the station was cold, so the passengers stood close together under the clock.",
        "The town had grown around the mill, and when the mill closed the town seemed to forget what it was for.",
    )

    private fun narrative(seed: Int, sentences: Int = 7): String =
        (0 until sentences).joinToString(" ") { narration[(seed + it * 3) % narration.size] }

    /** About 2,300 words: a story whose Major and Trevor genuinely talk to each other, scene after scene. */
    fun majorAndTrevorStory(): ChapterText {
        val scenes = listOf(
            listOf(
                "“You're late again,” said the Major, folding his newspaper.",
                "“The bus was full,” Trevor said.",
                "“It is always full on a Tuesday.”",
                "“Then I'll walk tomorrow.”",
                "“See that you do,” said the Major.",
            ),
            listOf(
                "“Have you finished the accounts?” asked the Major.",
                "“Nearly,” said Trevor. “There's a page missing from March.”",
                "“There is always a page missing from March,” the Major replied.",
                "“Then who takes it?” asked Trevor.",
            ),
            listOf(
                "“Sit down, boy,” said Major Brown.",
                "“I'd rather stand,” Trevor said quietly.",
                "“Suit yourself. The house is going to be sold.”",
                "“Sold? To whom?”",
                "“To people who will knock it down,” said the Major.",
            ),
            listOf(
                "“I won't let them,” said Trevor.",
                "“You have no say in it,” the Major answered.",
                "“Then I'll find one,” Trevor said, and went out into the rain.",
            ),
        )
        val lines = ArrayList<String>()
        lines += "# The Last House"
        scenes.forEachIndexed { i, scene ->
            repeat(3) { lines += narrative(i * 3 + it) }
            lines += "Trevor had known Major Brown since he was a child, and the old officer had never once called him by his name."
            lines += scene
        }
        repeat(3) { lines += narrative(20 + it) }
        return chapter(0, BookLanguage.EN, *lines.toTypedArray())
    }

    /**
     * A sparse literary novel: eight chapters of long description (about 4,400 words each), each with one short scene
     * of four spoken lines between Raskolnikov and Sonia. About 35,000 words and 32 speech-opening turns: 9 per 10,000.
     */
    fun sparseLiteraryNovel(): List<ChapterText> = (0 until 8).map { c ->
        val lines = ArrayList<String>()
        lines += "# Chapter ${c + 1}"
        repeat(9) { lines += narrative(c * 11 + it, sentences = 12) }
        lines += "Raskolnikov climbed the stairs slowly, and Sonia was waiting for him at the top with the candle."
        lines += "“Why have you come so late?” asked Sonia."
        lines += "“I could not sleep,” said Raskolnikov."
        lines += "“Then sit with me a while,” said Sonia, setting down the candle."
        lines += "“Only a little while,” Raskolnikov said."
        repeat(9) { lines += narrative(c * 13 + it + 5, sentences = 12) }
        chapter(c, BookLanguage.EN, *lines.toTypedArray())
    }

    /** Words as ProseScanner counts them (paragraph blocks only). */
    fun wordCount(chapters: List<ChapterText>): Int = chapters.sumOf { ch ->
        ch.blocks.filter { it.kind != app.dinle.core.model.BlockKind.HEADING }.sumOf { CastText.words(ch.text, it.start, it.end).size }
    }
}
