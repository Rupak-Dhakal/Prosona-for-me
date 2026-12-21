package app.dinle.data.cast

import app.dinle.core.cast.BookCastAnalysis
import app.dinle.core.cast.BookCastAnalyzer
import app.dinle.core.cast.CastLock
import app.dinle.core.cast.CastMember
import app.dinle.core.cast.CastReconciler
import app.dinle.core.cast.CastStyle
import app.dinle.core.cast.VoiceAgeTone
import app.dinle.core.cast.VoiceCastAssigner
import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.cast.VoiceCatalog
import app.dinle.core.cast.VoiceGender
import app.dinle.core.cast.VoicedRange
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.SegmentRef
import app.dinle.data.db.BookCastRow
import app.dinle.data.db.BookCharacterEntity
import app.dinle.data.db.CastDao
import app.dinle.data.db.CastRole
import app.dinle.data.db.KeyedCharacter
import app.dinle.data.db.KeyedSpan
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.concurrent.atomic.AtomicLong

/** One voice of a book's cast, as the Voice cast screen shows it. */
data class CastCharacter(
    val id: Long,
    val name: String,
    val aliases: List<String>,
    val gender: VoiceGender,
    val ageTone: VoiceAgeTone,
    /** Null only for an unlocked narrator. */
    val voiceId: Int?,
    val utteranceCount: Int,
    val isUserLocked: Boolean,
)

/** A book's voice cast and the user's choices for it. */
data class BookCast(
    val bookId: BookId,
    val language: BookLanguage,
    val mode: VoiceCastMode,
    /** Null follows the global default. */
    val skipCues: Boolean?,
    val style: CastStyle?,
    /** False until the current analyzer has read the book. */
    val analyzed: Boolean,
    /** The narrator lock, if any. */
    val narrator: CastCharacter?,
    /** By line count, most first. */
    val characters: List<CastCharacter>,
    /** When an analysis was last stored (books.castAnalyzedAt); null if the book was never analyzed. */
    val analyzedAt: Long? = null,
)

/** What playback needs of a book's cast: its choices and who speaks where. */
data class PlaybackCast(
    val mode: VoiceCastMode,
    val skipCues: Boolean?,
    val narratorVoice: Int?,
    val ranges: Map<SegmentRef, List<VoicedRange>>,
)

/**
 * One character line inside a sentence, by display offsets [start, end): what the reader's speaker pill reads. Unlike
 * [VoicedRange] it keeps the character, since two characters may share a voice.
 */
data class SentenceSpeaker(val start: Int, val end: Int, val characterId: Long, val isCue: Boolean)

/**
 * v1.5.0 spec §3: the voice cast store. Analyses are written whole (CastDao.replaceAnalysis), reconciled with the
 * user's locks so a re-analysis never loses a choice. Every write bumps [generation], so playback knows to re-read.
 */
class CastRepository(private val dao: CastDao, private val clock: () -> Long = System::currentTimeMillis) {
    private val writes = AtomicLong(0)

    /** Bumped by every write through this repository. */
    val generation: Long get() = writes.get()

    fun observe(bookId: BookId): Flow<BookCast?> =
        combine(dao.observeBookCast(bookId.value), dao.observeCharacters(bookId.value)) { row, rows -> row?.let { toCast(it, rows) } }

    suspend fun cast(bookId: BookId): BookCast? = dao.bookCast(bookId.value)?.let { toCast(it, dao.characters(bookId.value)) }

    /** What changes the cast as playback hears it, short of a write through this repository (restore, re-index). */
    suspend fun stamp(bookId: BookId): CastStamp? = dao.bookCast(bookId.value)?.let {
        CastStamp(it.voiceCastMode, it.skipDramaSpeakerCues, it.castAnalyzerVersion, it.castAnalyzedAt)
    }

    /** Books the backfill still has to analyse (linked to an EPUB, analysis older than the analyzer). */
    suspend fun booksNeedingAnalysis(): List<BookId> = dao.booksNeedingAnalysis(BookCastAnalyzer.VERSION).map { BookId(it.id) }

    /** The narrator lock of [bookId], if any. */
    suspend fun narratorLock(bookId: BookId): Int? =
        dao.characters(bookId.value).firstOrNull { it.role == CastRole.NARRATOR }?.assignedVoiceId

    /**
     * Stores a finished analysis: detected characters are matched to the user's locks (which keep their names and
     * voices) and the rest are cast around [narratorVoice]. Spans and detected characters are replaced whole.
     */
    suspend fun writeAnalysis(bookId: BookId, analysis: BookCastAnalysis, narratorVoice: Int) {
        val row = dao.bookCast(bookId.value) ?: return
        val language = BookLanguage.fromTag(row.languageTag) ?: BookLanguage.EN
        val lockedRows = dao.characters(bookId.value).filter { it.isUserLocked && it.role == CastRole.CHARACTER }
        val locks = lockedRows.map { CastLock(it.canonicalName, it.assignedVoiceId ?: 0, CastAliases.decode(it.aliasesJson).toSet()) }
        val cast = CastReconciler.reconcile(analysis, locks, language, narratorVoice)
        val characters = cast.entries.map { e ->
            val base = e.lockIndex?.let(lockedRows::get)
            KeyedCharacter(
                e.key,
                BookCharacterEntity(
                    id = base?.id ?: 0,
                    bookId = bookId.value,
                    canonicalName = e.canonicalName,
                    aliasesJson = CastAliases.encode(e.aliases),
                    role = CastRole.CHARACTER,
                    gender = e.gender.name,
                    ageTone = e.ageTone.name,
                    assignedVoiceId = e.voiceId,
                    utteranceCount = e.utteranceCount,
                    isUserLocked = e.isUserLocked,
                ),
            )
        }
        val spans = cast.spans.map { KeyedSpan(it.chapterIndex, it.sentenceIndex, it.start, it.end, it.characterKey, it.isSpeakerCue) }
        dao.replaceAnalysis(bookId.value, characters, spans, cast.style?.name, clock(), BookCastAnalyzer.VERSION)
        writes.incrementAndGet()
    }

    /**
     * v1.5.0 device fix: no auto-cast character may sound like the narrator. A cast is assigned around the narrator
     * voice of its analysis, but the default voice can change afterwards (Dorian, Ahab and Horatio ended up in the
     * narrator's voice 9). Unlocked characters that now hold the narrator's voice (its lock, else [defaultVoice]) are
     * cast again around it; everyone else keeps their voice. True when a voice changed.
     */
    suspend fun ensureNarratorFree(bookId: BookId, defaultVoice: Int): Boolean {
        val row = dao.bookCast(bookId.value) ?: return false
        val rows = dao.characters(bookId.value)
        val narrator = rows.firstOrNull { it.role == CastRole.NARRATOR }?.assignedVoiceId ?: defaultVoice
        val characters = rows.filter { it.role == CastRole.CHARACTER }
        val clashing = characters.filter { !it.isUserLocked && it.assignedVoiceId == narrator }
        if (clashing.isEmpty()) return false
        val language = BookLanguage.fromTag(row.languageTag) ?: BookLanguage.EN
        val clash = clashing.mapTo(HashSet()) { it.id }
        val members = characters.map { r ->
            CastMember(
                key = r.id.toString(),
                gender = VoiceGender.entries.firstOrNull { it.name == r.gender } ?: VoiceGender.UNKNOWN,
                ageTone = VoiceAgeTone.entries.firstOrNull { it.name == r.ageTone } ?: VoiceAgeTone.ADULT,
                utteranceCount = r.utteranceCount,
                lockedVoice = if (r.id in clash) null else r.assignedVoiceId,
            )
        }
        val voices = VoiceCastAssigner.assign(language, members, narrator)
        var changed = false
        for (r in clashing) {
            val voice = voices[r.id.toString()] ?: continue
            if (voice != r.assignedVoiceId) {
                dao.updateCharacter(r.copy(assignedVoiceId = voice))
                changed = true
            }
        }
        if (changed) writes.incrementAndGet()
        return changed
    }

    /** A voice picked in Voice cast: the character keeps it through every re-analysis. */
    suspend fun setCharacterVoice(characterId: Long, voiceId: Int) {
        dao.lockVoice(characterId, voiceId.coerceIn(0, VoiceCatalog.VOICE_COUNT - 1))
        writes.incrementAndGet()
    }

    /** Null: the narrator follows the default voice again. */
    suspend fun setNarratorVoice(bookId: BookId, voiceId: Int?) {
        dao.setNarratorVoice(bookId.value, voiceId?.coerceIn(0, VoiceCatalog.VOICE_COUNT - 1))
        writes.incrementAndGet()
    }

    /** "Merge into…": [fromId]'s lines and names join [intoId], which keeps its voice and becomes a lock. */
    suspend fun merge(bookId: BookId, fromId: Long, intoId: Long) {
        if (fromId == intoId) return
        val rows = dao.characters(bookId.value)
        val from = rows.firstOrNull { it.id == fromId } ?: return
        val into = rows.firstOrNull { it.id == intoId } ?: return
        if (from.role != CastRole.CHARACTER || into.role != CastRole.CHARACTER) return
        val aliases = (CastAliases.decode(into.aliasesJson) + from.canonicalName + CastAliases.decode(from.aliasesJson))
            .filter { it != into.canonicalName }
            .distinct()
        dao.merge(
            bookId.value,
            from,
            into.copy(
                aliasesJson = CastAliases.encode(aliases),
                utteranceCount = into.utteranceCount + from.utteranceCount,
                isUserLocked = true,
            ),
        )
        writes.incrementAndGet()
    }

    suspend fun setMode(bookId: BookId, mode: VoiceCastMode) {
        dao.setMode(bookId.value, mode.name)
        writes.incrementAndGet()
    }

    suspend fun setSkipCues(bookId: BookId, skip: Boolean?) {
        dao.setSkip(bookId.value, skip)
        writes.incrementAndGet()
    }

    /** "Re-analyze book": the analysis is redone at the backfill's next pass; locks stay. */
    suspend fun markForReanalysis(bookId: BookId) {
        val row = dao.bookCast(bookId.value) ?: return
        dao.setAnalysis(bookId.value, row.castStyle, row.castAnalyzedAt, 0)
        writes.incrementAndGet()
    }

    /** "Reset cast to defaults": no choices, no locks, no analysis. */
    suspend fun reset(bookId: BookId) {
        dao.resetCast(bookId.value)
        writes.incrementAndGet()
    }

    /** Who speaks where, per sentence, for the reader's speaker pill. Read-only; empty for a book never analysed. */
    suspend fun sentenceSpeakers(bookId: BookId): Map<SegmentRef, List<SentenceSpeaker>> =
        dao.spans(bookId.value).groupBy(
            { SegmentRef(it.chapterIndex, it.sentenceIndex) },
            { SentenceSpeaker(it.spanStart, it.spanEnd, it.characterId, it.isSpeakerCue) },
        )

    suspend fun playbackCast(bookId: BookId): PlaybackCast? {
        val row = dao.bookCast(bookId.value) ?: return null
        val rows = dao.characters(bookId.value)
        val voiceById = rows.filter { it.role == CastRole.CHARACTER }.mapNotNull { r -> r.assignedVoiceId?.let { r.id to it } }.toMap()
        val ranges = dao.spans(bookId.value).mapNotNull { s ->
            val voice = voiceById[s.characterId] ?: return@mapNotNull null
            SegmentRef(s.chapterIndex, s.sentenceIndex) to VoicedRange(s.spanStart, s.spanEnd, voice, s.isSpeakerCue)
        }.groupBy({ it.first }, { it.second })
        return PlaybackCast(
            mode = VoiceCastMode.entries.firstOrNull { it.name == row.voiceCastMode } ?: VoiceCastMode.INHERIT,
            skipCues = row.skipDramaSpeakerCues,
            narratorVoice = rows.firstOrNull { it.role == CastRole.NARRATOR }?.assignedVoiceId,
            ranges = ranges,
        )
    }

    private fun toCast(row: BookCastRow, rows: List<BookCharacterEntity>): BookCast {
        val (narrators, characters) = rows.partition { it.role == CastRole.NARRATOR }
        return BookCast(
            bookId = BookId(row.id),
            language = BookLanguage.fromTag(row.languageTag) ?: BookLanguage.EN,
            mode = VoiceCastMode.entries.firstOrNull { it.name == row.voiceCastMode } ?: VoiceCastMode.INHERIT,
            skipCues = row.skipDramaSpeakerCues,
            style = CastStyle.entries.firstOrNull { it.name == row.castStyle },
            analyzed = row.castAnalyzerVersion >= BookCastAnalyzer.VERSION,
            narrator = narrators.firstOrNull()?.let(::toCharacter),
            characters = characters.map(::toCharacter).sortedWith(compareByDescending<CastCharacter> { it.utteranceCount }.thenBy { it.id }),
            analyzedAt = row.castAnalyzedAt,
        )
    }

    private fun toCharacter(r: BookCharacterEntity) = CastCharacter(
        id = r.id,
        name = r.canonicalName,
        aliases = CastAliases.decode(r.aliasesJson),
        gender = VoiceGender.entries.firstOrNull { it.name == r.gender } ?: VoiceGender.UNKNOWN,
        ageTone = VoiceAgeTone.entries.firstOrNull { it.name == r.ageTone } ?: VoiceAgeTone.ADULT,
        voiceId = r.assignedVoiceId,
        utteranceCount = r.utteranceCount,
        isUserLocked = r.isUserLocked,
    )
}

/** Book-row fields that change what playback hears; compared at each run start. */
data class CastStamp(val mode: String, val skip: Boolean?, val version: Int, val analyzedAt: Long?)
