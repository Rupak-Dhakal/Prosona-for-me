package app.dinle.core.prosody

import app.dinle.core.model.BlockKind
import app.dinle.core.model.ChapterText

/** Narration style (spec v3 §5.2). It changes tempo and pauses only, never the text, offsets or segmentation. */
enum class ProsodyPreset {
    CALM,
    NATURAL,
    BRISK,
    ;

    companion object {
        val DEFAULT: ProsodyPreset = CALM
    }
}

/** The one pause that ends a segment, highest priority first (§5.3). Pauses at a boundary never stack. */
enum class BoundaryType {
    SECTION_OR_HEADING,
    PARAGRAPH_BREAK,
    ELLIPSIS_OR_PAUSE_DASH,
    EXCLAMATION_OR_QUESTION,
    SENTENCE_END,
    DIALOGUE_OR_SUBTLE,
}

/**
 * Everything the sink needs for one segment (§5.2): [ttsSpeed] already sits in the TtsContracts window, and
 * [trailingPauseMs] is final, so nothing downstream multiplies it by `pause_scale` again.
 *
 * v1.7.1: [commaPauseMs] is the breath between two comma clauses of a long sentence (CommaBreathPlanner decides where).
 * It is final too: the synthesis stage writes exactly that many milliseconds of silence between the clause buffers.
 */
data class ProsodyPlan(
    val ttsSpeed: Float,
    val trailingPauseMs: Int,
    val boundaryType: BoundaryType,
    val commaPauseMs: Int,
)

/**
 * Tempo and pause tables for one [ProsodyPreset] (§5.2–§5.4). Floors stop speed and a low `pauseScale` from
 * collapsing a pause; [minPauseMs] is the clean minimum below which no pause goes. [commaBreathMs] (v1.7.1) is the base
 * breath at a qualifying comma inside a sentence; it has no floor or jitter, as it stays below every boundary pause.
 * Bases were raised 1.5× after on-device listening: edge-silence trimming of each clause made the first ones inaudible.
 */
data class ProsodyProfile(
    val baseTempo: Float,
    val basePauseMs: Map<BoundaryType, Int>,
    val floorPauseMs: Map<BoundaryType, Int>,
    val commaBreathMs: Int,
    val maxPauseMs: Int = MAX_PAUSE_MS,
    val minPauseMs: Int = MIN_PAUSE_MS,
    val jitterRatio: Float = JITTER_RATIO,
) {
    init {
        for (type in BoundaryType.entries) {
            val base = requireNotNull(basePauseMs[type]) { "no base pause for $type" }
            val floor = requireNotNull(floorPauseMs[type]) { "no floor pause for $type" }
            require(floor in minPauseMs..base && base <= maxPauseMs) { "$type: floor $floor, base $base out of order" }
        }
        require(commaBreathMs in 0..maxPauseMs) { "comma breath $commaBreathMs out of range" }
    }

    companion object {
        const val MAX_PAUSE_MS: Int = 2200
        const val MIN_PAUSE_MS: Int = 90
        const val JITTER_RATIO: Float = 0.08f

        // Shared by all presets and below BRISK's bases, so a floor only binds once speed or pauseScale shorten a pause.
        // Section and paragraph values were lowered after on-device listening: the earlier ones felt like dead air.
        private val FLOORS: Map<BoundaryType, Int> = pauses(
            section = 340, paragraph = 260, ellipsisOrDash = 200, exclamationOrQuestion = 160, sentence = 140,
            dialogue = 110,
        )

        val CALM: ProsodyProfile = ProsodyProfile(
            baseTempo = 0.90f,
            basePauseMs = pauses(
                section = 700, paragraph = 580, ellipsisOrDash = 520, exclamationOrQuestion = 460, sentence = 400,
                dialogue = 340,
            ),
            floorPauseMs = FLOORS,
            commaBreathMs = 240,
        )
        val NATURAL: ProsodyProfile = ProsodyProfile(
            baseTempo = 0.96f,
            basePauseMs = pauses(
                section = 580, paragraph = 470, ellipsisOrDash = 420, exclamationOrQuestion = 360, sentence = 310,
                dialogue = 260,
            ),
            floorPauseMs = FLOORS,
            commaBreathMs = 180,
        )
        val BRISK: ProsodyProfile = ProsodyProfile(
            baseTempo = 1.05f,
            basePauseMs = pauses(
                section = 460, paragraph = 360, ellipsisOrDash = 300, exclamationOrQuestion = 260, sentence = 220,
                dialogue = 190,
            ),
            floorPauseMs = FLOORS,
            commaBreathMs = 120,
        )

        fun of(preset: ProsodyPreset): ProsodyProfile = when (preset) {
            ProsodyPreset.CALM -> CALM
            ProsodyPreset.NATURAL -> NATURAL
            ProsodyPreset.BRISK -> BRISK
        }

        private fun pauses(
            section: Int,
            paragraph: Int,
            ellipsisOrDash: Int,
            exclamationOrQuestion: Int,
            sentence: Int,
            dialogue: Int,
        ): Map<BoundaryType, Int> = mapOf(
            BoundaryType.SECTION_OR_HEADING to section,
            BoundaryType.PARAGRAPH_BREAK to paragraph,
            BoundaryType.ELLIPSIS_OR_PAUSE_DASH to ellipsisOrDash,
            BoundaryType.EXCLAMATION_OR_QUESTION to exclamationOrQuestion,
            BoundaryType.SENTENCE_END to sentence,
            BoundaryType.DIALOGUE_OR_SUBTLE to dialogue,
        )
    }
}

/**
 * One segment's trailing boundary as the planner sees it. Texts are *display* text (§5.3): speakText has already
 * folded "…" and dashes, so it can no longer tell an ellipsis or an interruption apart.
 */
data class SegmentContext(
    val segmentIndex: Int,
    val displayText: String,
    val isHeading: Boolean,
    val endsBlock: Boolean,
    val endsChapter: Boolean,
    val nextDisplayText: String?,
) {
    companion object {
        fun of(chapter: ChapterText, segmentIndex: Int): SegmentContext {
            val segment = chapter.segments[segmentIndex]
            val next = chapter.segments.getOrNull(segmentIndex + 1)
            return SegmentContext(
                segmentIndex = segmentIndex,
                displayText = chapter.text.substring(segment.start, segment.end),
                // A segment whose block is missing (stale index, empty block list) reads as body text, not a crash.
                isHeading = chapter.blocks.getOrNull(segment.blockIndex)?.kind == BlockKind.HEADING,
                endsBlock = next == null || next.blockIndex != segment.blockIndex,
                endsChapter = next == null,
                nextDisplayText = next?.let { chapter.text.substring(it.start, it.end) },
            )
        }
    }
}
