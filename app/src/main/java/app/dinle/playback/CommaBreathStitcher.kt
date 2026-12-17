package app.dinle.playback

import app.dinle.core.model.BookLanguage
import app.dinle.core.prosody.CommaBreathPlanner
import app.dinle.core.tts.EngineProfile
import app.dinle.core.tts.SynthesisParams
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * v1.7.1 intra-sentence comma breathing, the synthesis half shared by Sona (SynthesisPipeline) and Persona
 * (CastPlanner + SpeechSpanSynthesizer). :core's CommaBreathPlanner picks the commas on display text; this prepares each
 * clause like the whole and, at synthesis, joins the clause buffers with [breathFrames] of zero samples. The breath
 * lives inside the buffer, so the ring keys it (PcmKey.commaPauseMs); the trailing pause still travels on the chunk.
 */
internal object CommaBreathStitcher {
    /**
     * The prepared speech of each comma clause of [display], or an empty list when it is read in one piece: no
     * qualifying comma, or fewer than two clauses left with anything to say. [prepare] turns a clause's [start, end)
     * in [display] into the engine string (pronunciation rules and the normalizer, exactly as for the whole).
     */
    suspend fun prepare(
        display: String,
        language: BookLanguage,
        prepare: suspend (start: Int, end: Int) -> String,
    ): List<String> {
        val clauses = CommaBreathPlanner.clauses(display, language)
        if (clauses.size < 2) return emptyList()
        val texts = clauses.map { prepare(it.start, it.end) }.filter { it.any(Char::isLetterOrDigit) }
        return if (texts.size < 2) emptyList() else texts
    }

    /** Whether [clauses] are read apart: a planned breath and at least two clauses. Otherwise one call, as before. */
    fun breathes(commaPauseMs: Int, clauses: List<String>): Boolean = commaPauseMs > 0 && clauses.size > 1

    /** The one ms→frames conversion for a comma breath: `sampleRate × ms / 1000`, rounded down, never negative. */
    fun breathFrames(commaPauseMs: Int, sampleRate: Int): Int =
        (sampleRate.toLong() * commaPauseMs.coerceAtLeast(0) / 1000).toInt()

    /**
     * [text] in one call, the unchanged path, unless [breathes]; then each clause in turn on the same profile and
     * params (no reload, no other voice), joined by [commaPauseMs] of silence. Every buffer comes from the one resident
     * engine, so all share [sampleRate], the run's rate, which also sizes the breath. A clause that yields no audio
     * adds no breath. Null as soon as a call is cancelled; between clauses a restart (epoch) or a cancelled coroutine
     * stops before the next clause is synthesized.
     */
    suspend fun speak(
        host: EngineHost,
        profile: EngineProfile,
        params: SynthesisParams,
        text: String,
        clauses: List<String>,
        sampleRate: Int,
        commaPauseMs: Int,
        isCancelled: () -> Boolean,
    ): ShortArray? {
        if (!breathes(commaPauseMs, clauses)) return host.synthesize(profile, text, params, isCancelled)
        require(sampleRate > 0) { "no sample rate for a comma breath: $sampleRate" }
        val breath = breathFrames(commaPauseMs, sampleRate)
        val parts = ArrayList<ShortArray>(clauses.size)
        for ((i, clause) in clauses.withIndex()) {
            if (i > 0) {
                if (isCancelled()) return null
                currentCoroutineContext().ensureActive()
            }
            val pcm = host.synthesize(profile, clause, params, isCancelled) ?: return null
            if (pcm.isNotEmpty()) parts += pcm
        }
        val out = ShortArray(parts.sumOf { it.size } + breath * (parts.size - 1).coerceAtLeast(0))
        var at = 0
        for ((i, p) in parts.withIndex()) {
            if (i > 0) at += breath // ShortArray starts zeroed: the breath is the untouched gap
            p.copyInto(out, at)
            at += p.size
        }
        return out
    }
}
