package app.dinle.core.prosody

import app.dinle.core.model.BookLanguage
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure, stateless tempo and pause planning for one segment (spec v3 §5). This is the only place `pause_scale` is
 * applied: the sink turns [ProsodyPlan.trailingPauseMs] into frames as it is, and synthesis writes
 * [ProsodyPlan.commaPauseMs] between comma clauses as it is.
 */
object ProsodyPlanner {
    // The window SynthesisParams requires (TtsContracts.kt); user speed and pauseScale share it.
    private const val MIN_FACTOR = 0.5f
    private const val MAX_FACTOR = 2.0f

    fun plan(
        context: SegmentContext,
        language: BookLanguage,
        preset: ProsodyPreset,
        userSpeed: Float,
        pauseScale: Float,
    ): ProsodyPlan {
        val profile = ProsodyProfile.of(preset)
        val type = classify(context, language)
        return ProsodyPlan(
            ttsSpeed = calibrateTempo(userSpeed, preset),
            trailingPauseMs = pauseMs(profile, type, context, userSpeed, pauseScale),
            boundaryType = type,
            commaPauseMs = commaPauseMs(profile, userSpeed, pauseScale),
        )
    }

    /** Exactly one [BoundaryType] per segment, by the §5.3 priority. */
    fun classify(context: SegmentContext, language: BookLanguage): BoundaryType {
        if (context.isHeading || context.endsChapter) return BoundaryType.SECTION_OR_HEADING
        if (context.endsBlock) return BoundaryType.PARAGRAPH_BREAK
        val rules = LanguageProsodyRules.of(language)
        return when (rules.trailingMark(context.displayText)) {
            TrailingMark.ELLIPSIS, TrailingMark.PAUSE_DASH -> BoundaryType.ELLIPSIS_OR_PAUSE_DASH
            TrailingMark.QUESTION_OR_EXCLAMATION -> BoundaryType.EXCLAMATION_OR_QUESTION
            TrailingMark.PERIOD -> BoundaryType.SENTENCE_END
            // A real "." outranks a dialogue transition; with no mark at all, the transition is the boundary.
            TrailingMark.NONE ->
                if (rules.closesDialogue(context.displayText) || rules.opensDialogue(context.nextDisplayText)) {
                    BoundaryType.DIALOGUE_OR_SUBTLE
                } else {
                    BoundaryType.SENTENCE_END
                }
        }
    }

    /** §5.5: `userSpeed × baseTempo`, clamped once so the engine is never handed an out-of-contract speed. */
    fun calibrateTempo(userSpeed: Float, preset: ProsodyPreset): Float =
        (orNormal(userSpeed) * ProsodyProfile.of(preset).baseTempo).coerceIn(MIN_FACTOR, MAX_FACTOR)

    /**
     * §5.4 step 2. Linear in the clamped user speed: 2x speech gets half the pause, so the rhythm keeps its shape;
     * the floor in step 5, not this factor, is what stops a pause collapsing.
     */
    private fun speedScaleFactor(userSpeed: Float): Float = orNormal(userSpeed).coerceIn(MIN_FACTOR, MAX_FACTOR)

    private fun pauseMs(
        profile: ProsodyProfile,
        type: BoundaryType,
        context: SegmentContext,
        userSpeed: Float,
        pauseScale: Float,
    ): Int {
        val scale = orNormal(pauseScale).coerceIn(MIN_FACTOR, MAX_FACTOR).toDouble()
        val scaled = profile.basePauseMs.getValue(type) / speedScaleFactor(userSpeed).toDouble() * scale
        val jittered = scaled * jitterFactor(context.segmentIndex, context.displayText, profile.jitterRatio)
        // √scale: pauseScale 0.5 still lowers the floor (by ~29 %), but far less than it lowers the pause itself.
        val floor = max(profile.minPauseMs.toDouble(), profile.floorPauseMs.getValue(type) * sqrt(scale))
        return jittered.coerceIn(floor, profile.maxPauseMs.toDouble()).roundToInt()
    }

    /**
     * v1.7.1: the breath between two comma clauses. Shaped like [pauseMs] (pauseScale once, clamped; divided once by
     * the clamped user speed) but exact, with no jitter or floor, so synthesis writes precisely this much silence and
     * nothing downstream scales it again.
     */
    private fun commaPauseMs(profile: ProsodyProfile, userSpeed: Float, pauseScale: Float): Int {
        val scale = orNormal(pauseScale).coerceIn(MIN_FACTOR, MAX_FACTOR).toDouble()
        return (profile.commaBreathMs / speedScaleFactor(userSpeed).toDouble() * scale).roundToInt()
    }

    /**
     * §5.4 step 4: a factor in [1 − ratio, 1 + ratio) from a stable hash of (segmentIndex, displayText), so equal
     * boundaries do not tick like a metronome yet a segment replays with the same pause on every device and run.
     */
    private fun jitterFactor(segmentIndex: Int, displayText: String, ratio: Float): Double {
        var h = FNV_OFFSET
        h = (h xor segmentIndex) * FNV_PRIME
        for (c in displayText) h = (h xor c.code) * FNV_PRIME
        // murmur3 fmix32: FNV alone barely moves the high bits for texts that differ in their last character.
        h = h xor (h ushr 16)
        h *= MIX_1
        h = h xor (h ushr 13)
        h *= MIX_2
        h = h xor (h ushr 16)
        val unit = (h ushr 8) / UNIT_RANGE
        return 1.0 + ratio * (2.0 * unit - 1.0)
    }

    private fun orNormal(value: Float): Float = if (value.isNaN()) 1.0f else value

    private const val FNV_OFFSET: Int = -0x7ee3623b // 0x811C9DC5
    private const val FNV_PRIME: Int = 0x01000193
    private const val MIX_1: Int = -0x7a143595 // 0x85EBCA6B
    private const val MIX_2: Int = -0x3d4d51cb // 0xC2B2AE35
    private const val UNIT_RANGE: Double = 16_777_216.0 // 2^24
}
