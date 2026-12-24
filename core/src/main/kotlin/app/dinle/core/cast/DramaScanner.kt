package app.dinle.core.cast

import app.dinle.core.epub.DramaMarkup
import app.dinle.core.epub.DramaTypes
import app.dinle.core.epub.SpeakerCell
import app.dinle.core.model.Block
import app.dinle.core.model.BlockKind
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.ChapterText
import app.dinle.core.text.RomanNumerals

/**
 * v1.5.0 spec §2.2, DRAMA: play scripts. A block that starts with a name in capitals and a period, colon or dash is a
 * speaker cue ("HAMLET." alone, or "BERNARDO. Who's there?"); the speech runs on through the following blocks until
 * the next cue, a heading or a structural line ("ACT I", "Perde II"). Stage directions and bracketed asides stay with
 * the narrator and do not end the speech.
 *
 * v1.8.1: a chapter with play markup (Standard Ebooks) is read by that markup instead: names are in any case and need no
 * period, and only the rows of a play table are speech.
 */
internal class DramaScanner(private val language: BookLanguage) : CastScanner() {
    /** Speaker cues found, and blocks that held one (the DRAMA threshold compares these with all paragraphs). */
    var cues: Int = 0
        private set

    /** Per chapter: its cue blocks and its paragraph blocks, for the distribution test (a play cues all through). */
    val chapterTallies: ArrayList<ChapterTally> = ArrayList()

    data class ChapterTally(val cues: Int, val paragraphs: Int)

    fun scan(chapter: ChapterText, markup: DramaMarkup? = null) {
        val cuesBefore = cues
        if (markup != null) scanMarked(chapter, markup) else scanBlocks(chapter)
        chapterTallies += ChapterTally(cues - cuesBefore, chapter.blocks.count { it.kind != BlockKind.HEADING })
    }

    private fun scanBlocks(chapter: ChapterText) {
        var active: String? = null // a speech never runs on into the next spine item
        for (block in chapter.blocks) {
            val text = chapter.text
            if (block.kind == BlockKind.HEADING || isStructural(text, block.start, block.end)) {
                active = null
                continue
            }
            val cue = parseCue(text, block.start, block.end)
            voteAroundMentions(text, cue?.end ?: block.start, block.end)
            if (cue != null) {
                val key = CastNames.key(cue.name, language)
                cues++
                stats(key).also {
                    it.utterances++
                    it.saw(cue.name)
                }
                addRange(chapter, cue.start, cue.end, key, isCue = true)
                active = key
                CastText.withoutBrackets(text, cue.end, block.end).forEach { addRange(chapter, it.first, it.last + 1, key) }
                continue
            }
            if (isStageDirection(text, block.start, block.end)) continue
            val speaker = active ?: continue
            CastText.withoutBrackets(text, block.start, block.end).forEach { addRange(chapter, it.first, it.last + 1, speaker) }
        }
    }

    private fun scanMarked(chapter: ChapterText, markup: DramaMarkup) {
        val text = chapter.text
        var active: String? = null
        for (block in chapter.blocks) {
            if (block.kind == BlockKind.HEADING) {
                active = null
                continue
            }
            val marks = markup.blocks[block.index]
            val cue = marks?.cue
            voteAroundMentions(text, if (cue != null) block.start + marks.speechStart else block.start, block.end)
            if (marks == null || !marks.inPlayTable) continue // the scene's setting: narrated
            if (cue != null) {
                cues++
                active = markedSpeaker(chapter, block, cue)
            }
            val speaker = active ?: continue
            DramaTypes.outside(marks.directions, marks.speechStart, block.end - block.start)
                .flatMap { CastText.withoutBrackets(text, block.start + it.first, block.start + it.last + 1) }
                .forEach { addRange(chapter, it.first, it.last + 1, speaker) }
        }
    }

    /** Characters speaking together are read in the first one's voice; "All" is nobody in particular: the narrator. */
    private fun markedSpeaker(chapter: ChapterText, block: Block, cue: SpeakerCell): String? {
        val name = cue.names.first()
        val key = CastNames.key(name, language)
        if (key in EVERYONE) return null
        stats(key).also {
            it.utterances++
            it.saw(name)
        }
        addRange(chapter, block.start + cue.range.first, block.start + cue.range.last + 1, key, isCue = true)
        return key
    }

    /** Context evidence per name word, from every line of the play that mentions it. */
    private val mentions: HashMap<String, TraitEvidence> = HashMap()

    override fun contextEvidence(key: String): TraitEvidence =
        CastNames.coreTokens(key).lastOrNull()?.let { mentions[it] } ?: TraitEvidence()

    /**
     * v1.5.0 device fix: a play has no "he said", so gender and age come from how others speak of a character. For
     * each capitalised word, a title or kin word right before it ("old Polonius", "Lord Polonius"), a kin word after
     * "of" ("Ghost of Hamlet's Father"), and English subject or possessive pronouns in the next few words of the same
     * sentence vote for that name. Titles and kin words count twice, pronouns and age words once.
     */
    private fun voteAroundMentions(text: String, from: Int, to: Int) {
        if (to <= from) return
        val words = CastText.words(text, from, to)
        for (k in words.indices) {
            val w = words[k]
            if (!w.isCapitalized) continue
            val key = CastNames.stripSuffix(w.bare).lowercase(language.locale)
            if (key.length < 2 || key in CastLexicon.notNames) continue
            var ev = TraitEvidence()
            words.getOrNull(k - 1)?.takeIf { !it.endsPhrase }?.let { ev += wordVote(lower(it), kin = true) }
            var j = k + 1
            var afterOf = false
            var sentenceEnded = w.endsSentence
            while (!sentenceEnded && j < words.size && j <= k + WINDOW_WORDS) {
                val next = words[j]
                val lower = lower(next)
                when {
                    lower == "of" -> afterOf = true
                    afterOf -> ev += wordVote(lower, kin = true, ageToo = false)
                    else -> ev += pronounVote(lower)
                }
                sentenceEnded = next.endsSentence
                j++
            }
            if (ev != TraitEvidence()) mentions[key] = (mentions[key] ?: TraitEvidence()) + ev
        }
    }

    private fun lower(w: Word): String = CastNames.stripSuffix(w.bare).lowercase(language.locale)

    private fun wordVote(lower: String, kin: Boolean, ageToo: Boolean = true): TraitEvidence {
        var ev = TraitEvidence()
        if (kin && lower in CastLexicon.maleTitles) ev += TraitEvidence(maleVotes = 2)
        if (kin && lower in CastLexicon.femaleTitles) ev += TraitEvidence(femaleVotes = 2)
        if (ageToo && lower in CastLexicon.matureWords) ev += TraitEvidence(matureHints = 1)
        if (ageToo && lower in CastLexicon.youngWords) ev += TraitEvidence(youngHints = 1)
        return ev
    }

    private fun pronounVote(lower: String): TraitEvidence = when {
        language != BookLanguage.EN -> TraitEvidence()
        lower in CastLexicon.malePronouns -> TraitEvidence(maleVotes = 1)
        lower in CastLexicon.femalePronouns -> TraitEvidence(femaleVotes = 1)
        else -> TraitEvidence()
    }

    /** [start, end) covers the cue token with its punctuation ("HAMLET."); [name] is the name as printed. */
    data class Cue(val name: String, val start: Int, val end: Int)

    fun parseCue(text: String, from: Int, to: Int): Cue? {
        var i = from
        while (i < to && text[i].isWhitespace()) i++
        val nameStart = i
        var tokens = 0
        var letters = 0
        while (true) {
            if (i >= to || !text[i].isLetter() || !text[i].isUpperCase()) return null
            while (i < to && (text[i].isLetter() || text[i] == '\'' || text[i] == '’' || text[i] == '-')) {
                if (text[i].isLowerCase()) return null // "Hamlet." or "HAMLET's" is prose, not a cue
                if (text[i].isLetter()) letters++
                i++
            }
            tokens++
            val nextIsWord = i + 1 < to && text[i] == ' ' && text[i + 1].isLetter() && text[i + 1].isUpperCase()
            if (nextIsWord && tokens < MAX_NAME_WORDS) i++ else break
        }
        val nameEnd = i
        val cueEnd: Int = when {
            i >= to -> i // the name alone on its line
            text[i] == '.' || text[i] == ':' -> i + 1
            text[i] == ' ' && i + 1 < to && text[i + 1] in DASHES -> i + 2
            text[i] in DASHES -> i + 1
            else -> return null
        }
        if (cueEnd < to && !text[cueEnd].isWhitespace()) return null
        if (letters < 2 || nameEnd - nameStart > MAX_NAME_CHARS) return null
        val name = text.substring(nameStart, nameEnd)
        val words = CastNames.tokens(CastNames.key(name, language))
        if (words.isEmpty() || words.first() in CastLexicon.structuralWords || words.first() in CastLexicon.notNames) return null
        if (words.all { RomanNumerals.value(it.uppercase()) != null }) return null // "II." opens a list item
        // v1.7.1: "SUMMARY:", "THEME:", "ÖZET:" head a study-notes section. Demonyms stay allowed here: a play may cue
        // "FRENCH LORD." or "AMERICAN.", and its cues are not learned from expository prose.
        if (words.all { it in CastLexicon.studyLabels }) return null
        if (!looksLikeName(words)) return null
        return Cue(name, nameStart, cueEnd)
    }

    /**
     * v1.5.0 device fix (Tutunamayanlar): a line in capitals is a cue only if it reads as a name, not a shouted
     * sentence. No prose function word or common verb ("BEN DE GELDİM:", "AND THEN WHAT:"); "of" and "the" only inside
     * a title ("PRINCE OF MOROCCO"), never first or last; no Turkish verb ending on a word no name list knows.
     */
    private fun looksLikeName(words: List<String>): Boolean {
        if (words.any { it in CastLexicon.cueFunctionWords }) return false
        if (words.first() in LINKING_WORDS || words.last() in LINKING_WORDS) return false
        if (language == BookLanguage.TR && words.any { isTurkishVerb(it) }) return false
        return true
    }

    private fun isTurkishVerb(word: String): Boolean {
        if (CastLexicon.givenNameGender(word, language) != null || word in CastLexicon.maleTitles || word in CastLexicon.femaleTitles) {
            return false
        }
        return word.length >= 5 && TURKISH_VERB_ENDINGS.any { word.endsWith(it) }
    }

    /**
     * "ACT I", "SCENE II. A room in the castle.", "Perde I, Sahne II", "THE END": play structure, read by the narrator.
     * A structural word must be followed by a number or stand in an all-capitals line, so a speech line such as
     * "Part of me would stay." is never taken for one.
     */
    private fun isStructural(text: String, from: Int, to: Int): Boolean {
        if (to - from > MAX_STRUCTURAL_CHARS) return false
        val words = CastText.words(text, from, to)
        val first = words.firstOrNull()?.bare?.lowercase(language.locale) ?: return false
        val allCaps = (from until to).none { text[it].isLowerCase() }
        if (allCaps && words.joinToString(" ") { it.bare.lowercase(language.locale) } in ENDINGS) return true
        val second = words.getOrNull(1)?.bare
        // "Birinci Perde", "First Act": a number word before the structural word.
        if (second != null && isNumeral(first) && second.lowercase(language.locale) in CastLexicon.structuralWords) return true
        if (first !in CastLexicon.structuralWords) return false
        return allCaps || (second != null && isNumeral(second))
    }

    private fun isNumeral(word: String): Boolean =
        word.all { it.isDigit() } || RomanNumerals.value(word.uppercase()) != null ||
            word.lowercase(language.locale) in CastLexicon.numberWords

    private fun isStageDirection(text: String, from: Int, to: Int): Boolean {
        var s = from
        var e = to
        while (s < e && text[s].isWhitespace()) s++
        while (e > s && (text[e - 1].isWhitespace() || text[e - 1] == '.')) e--
        if (e <= s) return true
        if ((text[s] == '[' && text[e - 1] == ']') || (text[s] == '(' && text[e - 1] == ')')) return true
        if (to - from > MAX_DIRECTION_CHARS) return false
        val first = CastText.words(text, s, e).firstOrNull() ?: return false
        return first.bare.lowercase(language.locale) in CastLexicon.stageDirectionStarts
    }

    private companion object {
        const val DASHES = "—–"
        val EVERYONE: Set<String> = setOf("all", "both", "omnes")
        const val WINDOW_WORDS = 6
        const val MAX_NAME_WORDS = 3
        const val MAX_NAME_CHARS = 28
        val LINKING_WORDS: Set<String> = setOf("of", "the")
        val TURKISH_VERB_ENDINGS: List<String> = listOf(
            "yor", "yordu", "yorum", "mış", "miş", "muş", "müş", "acak", "ecek", "malı", "meli", "dım", "dim", "dum", "düm",
            "tım", "tim", "tum", "tüm", "dık", "dik", "duk", "dük", "dılar", "diler", "dular", "düler",
        )
        const val MAX_STRUCTURAL_CHARS = 80
        const val MAX_DIRECTION_CHARS = 160
        val ENDINGS: Set<String> = setOf("the end", "finis", "son", "perde sonu", "oyunun sonu")
    }
}
