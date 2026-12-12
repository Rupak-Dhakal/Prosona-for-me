package app.dinle.core.cast

import app.dinle.core.model.BlockKind
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.ChapterText

/**
 * v1.5.0 spec §2.2: finds a book's speakers offline, in one pass over its chapters ([add] each, in order, then
 * [finish]). Both detectors run on every chapter; [finish] keeps DRAMA when the book reads as a play script, else
 * PROSE when enough dialogue was attributed, else no cast. The segments are the indexer's own: the analyzer never
 * splits sentences differently from the Segmenter, so every span lies inside one stored segment.
 */
class BookCastAnalyzer(private val language: BookLanguage) {
    private val drama = DramaScanner(language)
    private val prose = ProseScanner(language)
    private var paragraphs = 0

    fun add(chapter: ChapterText) {
        paragraphs += chapter.blocks.count { it.kind != BlockKind.HEADING }
        // v1.5.3: the scanners read a <br> as the space it was, so cues and spans match v1.5.2 (same offsets).
        val scanned = chapter.withLineBreaksAsSpaces()
        drama.scan(scanned)
        prose.scan(scanned)
    }

    fun finish(): BookCastAnalysis {
        if (isDrama()) return build(CastStyle.DRAMA, drama, minUtterances = 1)
        if (prose.attributed >= MIN_PROSE_ATTRIBUTIONS) {
            val cast = build(CastStyle.PROSE, prose, minUtterances = MIN_PROSE_UTTERANCES)
            if (cast.characters.isNotEmpty()) return cast
        }
        return BookCastAnalysis.EMPTY
    }

    /**
     * A play script, not a novel with a play inside it (Tutunamayanlar's interludes, Moby-Dick's "Midnight,
     * Forecastle"): enough cues overall, cues in at least half of the chapters that carry text, and far more cued lines
     * than quoted or dashed dialogue.
     */
    private fun isDrama(): Boolean {
        if (drama.cues < MIN_DRAMA_CUES || drama.names.size < 2) return false
        if (drama.cues * 100 < MIN_DRAMA_CUE_PERCENT * paragraphs) return false
        if (drama.cues < DRAMA_TO_DIALOGUE_RATIO * prose.dialogueLines) return false
        val tallies = drama.chapterTallies
        val counted = tallies.filter { it.paragraphs >= MIN_CHAPTER_PARAGRAPHS || it.cues >= MIN_CHAPTER_CUES }
            .ifEmpty { tallies.filter { it.paragraphs > 0 } }
        val dramatic = counted.count { it.cues >= MIN_CHAPTER_CUES && it.cues * 100 >= MIN_DRAMA_CUE_PERCENT * it.paragraphs }
        return dramatic * 100 >= MIN_DRAMA_CHAPTER_PERCENT * counted.size
    }

    private fun build(style: CastStyle, scanner: CastScanner, minUtterances: Int): BookCastAnalysis {
        val trusted = scanner.names.keys.filter(scanner::acceptsName)
        val target: Map<String, String> = aliasTargets(trusted)
        val byTarget = LinkedHashMap<String, MutableList<String>>()
        trusted.forEach { key -> byTarget.getOrPut(target[key] ?: key) { ArrayList() } += key }
        // The group is known by its most used spelling ("Hamlet" over "Prince Hamlet"); a tie keeps the longer name.
        val representative = HashMap<String, String>()
        val groups = LinkedHashMap<String, List<String>>()
        byTarget.forEach { (t, members) ->
            val rep = members.maxWithOrNull(compareBy<String> { scanner.names[it]?.utterances ?: 0 }.thenBy { it == t }) ?: t
            members.forEach { representative[it] = rep }
            groups[rep] = members
        }
        val characters = groups.mapNotNull { (key, members) ->
            val stats = members.mapNotNull { scanner.names[it] }
            val utterances = stats.sumOf { it.utterances }
            if (utterances < minUtterances) return@mapNotNull null
            val evidence = members.fold(stats.fold(TraitEvidence()) { acc, s -> acc + s.evidence }) { acc, m -> acc + scanner.contextEvidence(m) }
            val name = CastNames.display(scanner.names[key]?.mostUsedSurface()?.ifEmpty { null } ?: key, language)
            val traits = CharacterTraitInferrer.infer(name, language, evidence)
            DetectedCharacter(
                key = key,
                canonicalName = name,
                aliases = members.filter { it != key }.toSortedSet(),
                gender = traits.gender,
                ageTone = traits.ageTone,
                utteranceCount = utterances,
            )
        }.sortedWith(compareByDescending<DetectedCharacter> { it.utteranceCount }.thenBy { it.key })
        val kept = characters.mapTo(HashSet()) { it.key }
        val spans = scanner.spans.mapNotNull { span ->
            val key = representative[span.characterKey] ?: span.characterKey
            if (key in kept) span.copy(characterKey = key) else null
        }
        return BookCastAnalysis(style, characters, spans)
    }

    /**
     * v1.5.0 device fix (Dorian Gray): a shorter name joins the one person it can only be. It folds into a longer name
     * whose words begin or end with its own ("dorian" → "dorian gray", "sir thomas" → "sir thomas burdon", "hallward"
     * → "basil hallward"), or, as one word, into a titled name around it ("darcy" → "mr. darcy", "ali" → "ali bey").
     * Longer names fold first, so a chain ends at the fullest name. When the candidates are two different people
     * ("vane" with "mrs. vane" and "jim vane") nothing folds: guessing would merge them. A lone title never folds.
     */
    private fun aliasTargets(keys: Collection<String>): Map<String, String> {
        val parent = HashMap<String, String>()
        fun root(key: String): String {
            var r = key
            while (true) r = parent[r] ?: return r // parents always have more words: no cycle
        }
        val longestFirst = keys.sortedWith(compareByDescending<String> { CastNames.tokens(it).size }.thenBy { it })
        for (key in longestFirst) {
            val words = CastNames.tokens(key)
            if (words.isEmpty() || words.all { it in CastLexicon.nameTitles }) continue
            val roots = keys.filter { it != key && foldsInto(words, it) }.mapTo(HashSet(), ::root)
            roots.singleOrNull()?.let { parent[key] = it }
        }
        return keys.associateWith(::root).filter { (key, target) -> key != target }
    }

    private fun foldsInto(short: List<String>, longKey: String): Boolean {
        val long = CastNames.tokens(longKey)
        if (long.size <= short.size) return false
        if (long.subList(0, short.size) == short || long.subList(long.size - short.size, long.size) == short) return true
        if (short.size != 1) return false
        val core = CastNames.coreTokens(longKey)
        return core.lastOrNull() == short[0] || core == short
    }

    companion object {
        /** Stored per book: a book analysed by an older analyzer is analysed again (CastAnalysisBackfill). */
        const val VERSION: Int = 2

        const val MIN_DRAMA_CUES: Int = 12
        const val MIN_DRAMA_CUE_PERCENT: Int = 4

        /** Cued chapters among those with text: a play cues all through, a novel only in a few chapters. */
        const val MIN_DRAMA_CHAPTER_PERCENT: Int = 50

        /** A chapter counts as cued with this many cues; one with fewer paragraphs (and fewer cues) is front matter. */
        const val MIN_CHAPTER_CUES: Int = 3
        const val MIN_CHAPTER_PARAGRAPHS: Int = 20

        /** Cue blocks must outnumber quoted or dashed dialogue lines this many times over. */
        const val DRAMA_TO_DIALOGUE_RATIO: Int = 2
        const val MIN_PROSE_ATTRIBUTIONS: Int = 3
        const val MIN_PROSE_UTTERANCES: Int = 2

        fun analyze(language: BookLanguage, chapters: Iterable<ChapterText>): BookCastAnalysis =
            BookCastAnalyzer(language).apply { chapters.forEach(::add) }.finish()
    }
}
