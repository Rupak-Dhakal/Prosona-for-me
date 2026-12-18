package app.dinle.core.prosody

import app.dinle.core.epub.BookIndexer
import app.dinle.core.epub.RawBlock
import app.dinle.core.model.Block
import app.dinle.core.model.BlockKind
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.ChapterText
import app.dinle.core.model.TextSegment
import app.dinle.core.tts.SynthesisParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** Spec v3 §5 (docs/specs/sona-persona-prosody.md). Literal expectations come from the spec tables, not the code. */
class ProsodyPlannerTest {
    private val tr = BookLanguage.TR
    private val en = BookLanguage.EN

    private fun ctx(
        text: String,
        index: Int = 3,
        isHeading: Boolean = false,
        endsBlock: Boolean = false,
        endsChapter: Boolean = false,
        next: String? = "Sonra kapı açıldı.",
    ): SegmentContext = SegmentContext(index, text, isHeading, endsBlock, endsChapter, next)

    private fun type(context: SegmentContext, language: BookLanguage = tr): BoundaryType =
        ProsodyPlanner.classify(context, language)

    private fun pause(
        context: SegmentContext,
        preset: ProsodyPreset = ProsodyPreset.CALM,
        userSpeed: Float = 1.0f,
        pauseScale: Float = 1.0f,
        language: BookLanguage = tr,
    ): Int = ProsodyPlanner.plan(context, language, preset, userSpeed, pauseScale).trailingPauseMs

    /** ±8 % jitter around [baseMs], with one millisecond of rounding slack on each side. */
    private fun assertWithinJitter(baseMs: Double, actual: Int, label: String) {
        val lo = floor(baseMs * 0.92) - 1
        val hi = ceil(baseMs * 1.08) + 1
        assertTrue("$label: $actual not in [$lo, $hi] around $baseMs", actual >= lo && actual <= hi)
    }

    // ---- §5.5 tempo ----------------------------------------------------------------------------------------------

    @Test
    fun presetTempoAtNormalSpeedMatchesSpec() {
        assertEquals(0.90f, ProsodyPlanner.calibrateTempo(1.0f, ProsodyPreset.CALM), 1e-6f)
        assertEquals(0.96f, ProsodyPlanner.calibrateTempo(1.0f, ProsodyPreset.NATURAL), 1e-6f)
        assertEquals(1.05f, ProsodyPlanner.calibrateTempo(1.0f, ProsodyPreset.BRISK), 1e-6f)
    }

    @Test
    fun calmIsTheDefaultPreset() {
        assertEquals(ProsodyPreset.CALM, ProsodyPreset.DEFAULT)
    }

    @Test
    fun tempoIsUserSpeedTimesPresetBase() {
        assertEquals(1.35f, ProsodyPlanner.calibrateTempo(1.5f, ProsodyPreset.CALM), 1e-5f)
        assertEquals(1.44f, ProsodyPlanner.calibrateTempo(1.5f, ProsodyPreset.NATURAL), 1e-5f)
        assertEquals(0.84f, ProsodyPlanner.calibrateTempo(0.8f, ProsodyPreset.BRISK), 1e-5f)
    }

    @Test
    fun tempoIsClampedToTheTtsContractWindow() {
        // CALM 0.5 × 0.90 = 0.45 and BRISK 2.0 × 1.05 = 2.1 both fall outside 0.5..2.0.
        assertEquals(0.5f, ProsodyPlanner.calibrateTempo(0.5f, ProsodyPreset.CALM), 0f)
        assertEquals(2.0f, ProsodyPlanner.calibrateTempo(2.0f, ProsodyPreset.BRISK), 0f)
        assertEquals(2.0f, ProsodyPlanner.calibrateTempo(9.0f, ProsodyPreset.NATURAL), 0f)
        assertEquals(0.5f, ProsodyPlanner.calibrateTempo(0.01f, ProsodyPreset.NATURAL), 0f)
        assertEquals(0.5f, ProsodyPlanner.calibrateTempo(-1.0f, ProsodyPreset.BRISK), 0f)
    }

    @Test
    fun notANumberSpeedIsTreatedAsNormalSpeed() {
        assertEquals(0.90f, ProsodyPlanner.calibrateTempo(Float.NaN, ProsodyPreset.CALM), 1e-6f)
    }

    @Test
    fun everyTempoIsAcceptedBySynthesisParams() {
        val speeds = listOf(Float.NaN, Float.NEGATIVE_INFINITY, -3f, 0f, 0.1f, 0.5f, 0.55f, 1f, 1.9f, 2f, 2.5f, Float.POSITIVE_INFINITY)
        for (preset in ProsodyPreset.entries) {
            for (u in speeds) {
                val speed = ProsodyPlanner.calibrateTempo(u, preset)
                // Throws IllegalArgumentException if the frozen TtsContracts window is violated.
                SynthesisParams(language = tr, speed = speed)
            }
        }
    }

    @Test
    fun tempoIsMonotonicInUserSpeed() {
        for (preset in ProsodyPreset.entries) {
            var previous = ProsodyPlanner.calibrateTempo(0.5f, preset)
            var u = 0.55f
            while (u <= 2.0001f) {
                val current = ProsodyPlanner.calibrateTempo(u, preset)
                assertTrue("$preset at $u: $current < $previous", current >= previous)
                val raw = u * when (preset) {
                    ProsodyPreset.CALM -> 0.90f
                    ProsodyPreset.NATURAL -> 0.96f
                    ProsodyPreset.BRISK -> 1.05f
                }
                if (raw > 0.5f && raw < 2.0f) assertTrue("$preset at $u must rise", current > previous)
                previous = current
                u += 0.05f
            }
        }
    }

    // ---- §5.3 single-boundary priority -----------------------------------------------------------------------------

    @Test
    fun headingBlockIsASectionBoundaryWhateverItEndsWith() {
        assertEquals(BoundaryType.SECTION_OR_HEADING, type(ctx("Bölüm Bir", isHeading = true, endsBlock = true)))
        assertEquals(BoundaryType.SECTION_OR_HEADING, type(ctx("Neden?", isHeading = true, endsBlock = true)))
        // A heading block can hold more than one segment; each one is a section boundary.
        assertEquals(BoundaryType.SECTION_OR_HEADING, type(ctx("Birinci Kısım.", isHeading = true)))
    }

    @Test
    fun lastSegmentOfChapterIsASectionBoundary() {
        assertEquals(
            BoundaryType.SECTION_OR_HEADING,
            type(ctx("Sessizlik.", endsBlock = true, endsChapter = true, next = null)),
        )
    }

    @Test
    fun blockEndBeatsEveryPunctuationMark() {
        for (text in listOf("Kapı açıldı.", "Kim o?", "Yaşasın!", "Hâlâ bekliyordu…", "Bekle...", "Ama—", "Gel,")) {
            assertEquals(text, BoundaryType.PARAGRAPH_BREAK, type(ctx(text, endsBlock = true, next = "Yeni paragraf.")))
        }
    }

    @Test
    fun ellipsisEndsAPause() {
        assertEquals(BoundaryType.ELLIPSIS_OR_PAUSE_DASH, type(ctx("Hâlâ bekliyordu…")))
        assertEquals(BoundaryType.ELLIPSIS_OR_PAUSE_DASH, type(ctx("Hâlâ bekliyordu...")))
        assertEquals(BoundaryType.ELLIPSIS_OR_PAUSE_DASH, type(ctx("“Belki de…”")))
        assertEquals(BoundaryType.ELLIPSIS_OR_PAUSE_DASH, type(ctx("And then...", next = "Nothing happened."), en))
        assertEquals(BoundaryType.ELLIPSIS_OR_PAUSE_DASH, type(ctx("Hâlâ bekliyordu…   ")))
    }

    @Test
    fun trailingInterruptionDashIsAPause() {
        assertEquals(BoundaryType.ELLIPSIS_OR_PAUSE_DASH, type(ctx("Ama ben—")))
        assertEquals(BoundaryType.ELLIPSIS_OR_PAUSE_DASH, type(ctx("“Ama ben—”")))
        assertEquals(BoundaryType.ELLIPSIS_OR_PAUSE_DASH, type(ctx("Bekle –")))
        // A leading dialogue dash opens the line; it does not pair with the trailing one.
        assertEquals(BoundaryType.ELLIPSIS_OR_PAUSE_DASH, type(ctx("— Ama ben —")))
        // An aside that was already closed does not make a later trailing dash parenthetical.
        assertEquals(BoundaryType.ELLIPSIS_OR_PAUSE_DASH, type(ctx("Ali — yorgun — ve Ayşe —")))
    }

    @Test
    fun trailingDashThatClosesAnAsideIsNotAPause() {
        assertEquals(BoundaryType.SENTENCE_END, type(ctx("Ali — o yorgun adam —", next = "sonunda sustu.")))
        assertEquals(BoundaryType.SENTENCE_END, type(ctx("He — the tall one —", next = "left early."), en))
    }

    // ---- A3.1 P2-2: a number range is not an aside -------------------------------------------------------------------

    @Test
    fun numberRangeEnDashDoesNotOpenAnAside() {
        assertEquals(BoundaryType.ELLIPSIS_OR_PAUSE_DASH, type(ctx("1990–1995 yıllarında—", next = "kapı açıldı.")))
        assertEquals(BoundaryType.ELLIPSIS_OR_PAUSE_DASH, type(ctx("Between 1990–1995—", next = "nothing."), en))
    }

    @Test
    fun realAsidesStillCloseAroundANumberRange() {
        assertEquals(BoundaryType.SENTENCE_END, type(ctx("Ali — hiç düşünmeden — kapıyı açtı.")))
        assertEquals(BoundaryType.SENTENCE_END, type(ctx("Ali — bir an için—", next = "durdu.")))
        assertEquals(BoundaryType.SENTENCE_END, type(ctx("Ali — 1990–1995 arası —", next = "orada yaşadı.")))
        // En-dash asides pair with en dashes; the range between digits is skipped even when the trailing mark is one.
        assertEquals(BoundaryType.SENTENCE_END, type(ctx("He – the tall one –", next = "left early."), en))
        assertEquals(BoundaryType.SENTENCE_END, type(ctx("Ali – 1990–1995 arası –", next = "orada yaşadı.")))
    }

    @Test
    fun onlyADashOfTheTrailingKindPairsWithIt() {
        // An en-dash aside left open does not turn a trailing em-dash interruption into a closing mark.
        assertEquals(BoundaryType.ELLIPSIS_OR_PAUSE_DASH, type(ctx("Ali – yorgun ve Ayşe —", next = "sustu.")))
        assertEquals(BoundaryType.ELLIPSIS_OR_PAUSE_DASH, type(ctx("Ali — yorgun ve Ayşe –", next = "sustu.")))
    }

    @Test
    fun questionOrExclamationIgnoresClosers() {
        for (text in listOf("Kim o?", "Yaşasın!", "Ne?!", "“Gel!”", "(Neden?)", "«Kim?»", "“Kim o?” ")) {
            assertEquals(text, BoundaryType.EXCLAMATION_OR_QUESTION, type(ctx(text)))
        }
    }

    @Test
    fun periodIsASentenceEndEvenInsideQuotes() {
        assertEquals(BoundaryType.SENTENCE_END, type(ctx("Kapı yavaşça açıldı.")))
        // Period outranks the dialogue transition marked by the closing quote and the next line's dash.
        assertEquals(BoundaryType.SENTENCE_END, type(ctx("“Gidelim.”", next = "— Peki.")))
    }

    @Test
    fun dialogueTransitionWithoutTerminalPunctuationIsSubtle() {
        assertEquals(BoundaryType.DIALOGUE_OR_SUBTLE, type(ctx("“Gel,”", next = "dedi Ali.")))
        assertEquals(BoundaryType.DIALOGUE_OR_SUBTLE, type(ctx("Ali şöyle dedi:", next = "“Burada kal.”")))
        assertEquals(BoundaryType.DIALOGUE_OR_SUBTLE, type(ctx("Ali şöyle dedi:", next = "«Burada kal.»")))
        assertEquals(BoundaryType.DIALOGUE_OR_SUBTLE, type(ctx("Ali döndü,", next = "— Burada kal.")))
        assertEquals(BoundaryType.DIALOGUE_OR_SUBTLE, type(ctx("She said,", next = "\"Stay here.\""), en))
    }

    @Test
    fun boundaryWithNoMarkDefaultsToSentenceEnd() {
        assertEquals(BoundaryType.SENTENCE_END, type(ctx("uzun bir cümlenin ilk yarısı;", next = "ikinci yarısı geldi.")))
        assertEquals(BoundaryType.SENTENCE_END, type(ctx("", next = null)))
    }

    @Test
    fun twoDotsAfterQuestionOrExclamationIsATurkishEllipsis() {
        assertEquals(BoundaryType.ELLIPSIS_OR_PAUSE_DASH, type(ctx("Ne?..")))
        assertEquals(BoundaryType.ELLIPSIS_OR_PAUSE_DASH, type(ctx("Yaşasın!..")))
        assertNotEquals(BoundaryType.ELLIPSIS_OR_PAUSE_DASH, type(ctx("What?..", next = "Nothing."), en))
    }

    // ---- §5.3 base pauses + §5.4 formula ---------------------------------------------------------------------------

    private val representative: Map<BoundaryType, SegmentContext> = mapOf(
        BoundaryType.SECTION_OR_HEADING to ctx("Bölüm Bir", isHeading = true, endsBlock = true),
        BoundaryType.PARAGRAPH_BREAK to ctx("Kapı açıldı.", endsBlock = true, next = "Yeni paragraf."),
        BoundaryType.ELLIPSIS_OR_PAUSE_DASH to ctx("Hâlâ bekliyordu…"),
        BoundaryType.EXCLAMATION_OR_QUESTION to ctx("Kim o?"),
        BoundaryType.SENTENCE_END to ctx("Kapı açıldı."),
        BoundaryType.DIALOGUE_OR_SUBTLE to ctx("Ali döndü,", next = "— Burada kal."),
    )

    private val specBaseMs: Map<ProsodyPreset, Map<BoundaryType, Int>> = mapOf(
        ProsodyPreset.CALM to mapOf(
            BoundaryType.SECTION_OR_HEADING to 700, BoundaryType.PARAGRAPH_BREAK to 580,
            BoundaryType.ELLIPSIS_OR_PAUSE_DASH to 520, BoundaryType.EXCLAMATION_OR_QUESTION to 460,
            BoundaryType.SENTENCE_END to 400, BoundaryType.DIALOGUE_OR_SUBTLE to 340,
        ),
        ProsodyPreset.NATURAL to mapOf(
            BoundaryType.SECTION_OR_HEADING to 580, BoundaryType.PARAGRAPH_BREAK to 470,
            BoundaryType.ELLIPSIS_OR_PAUSE_DASH to 420, BoundaryType.EXCLAMATION_OR_QUESTION to 360,
            BoundaryType.SENTENCE_END to 310, BoundaryType.DIALOGUE_OR_SUBTLE to 260,
        ),
        ProsodyPreset.BRISK to mapOf(
            BoundaryType.SECTION_OR_HEADING to 460, BoundaryType.PARAGRAPH_BREAK to 360,
            BoundaryType.ELLIPSIS_OR_PAUSE_DASH to 300, BoundaryType.EXCLAMATION_OR_QUESTION to 260,
            BoundaryType.SENTENCE_END to 220, BoundaryType.DIALOGUE_OR_SUBTLE to 190,
        ),
    )

    @Test
    fun representativeContextsCoverEveryBoundaryType() {
        assertEquals(BoundaryType.entries.toSet(), representative.keys)
        for ((expected, context) in representative) assertEquals(expected, type(context))
    }

    @Test
    fun defaultPausesMatchTheSpecTableWithinJitter() {
        for ((preset, table) in specBaseMs) {
            for ((boundary, baseMs) in table) {
                val plan = ProsodyPlanner.plan(representative.getValue(boundary), tr, preset, 1.0f, 1.0f)
                assertEquals(boundary, plan.boundaryType)
                assertWithinJitter(baseMs.toDouble(), plan.trailingPauseMs, "$preset $boundary")
            }
        }
    }

    @Test
    fun pausesAtOneBoundaryNeverStack() {
        // "…" at the end of a paragraph: one PARAGRAPH pause (580), not PARAGRAPH + ELLIPSIS (1100).
        val p = pause(ctx("Hâlâ bekliyordu…", endsBlock = true, next = "Yeni paragraf."))
        assertWithinJitter(580.0, p, "paragraph ending in an ellipsis")
        // Heading that also ends the chapter: one SECTION pause (700).
        val s = pause(ctx("Son", isHeading = true, endsBlock = true, endsChapter = true, next = null))
        assertWithinJitter(700.0, s, "heading that ends the chapter")
    }

    @Test
    fun planCarriesTempoAndClassification() {
        val context = ctx("Kim o?")
        val plan = ProsodyPlanner.plan(context, tr, ProsodyPreset.NATURAL, 1.5f, 1.0f)
        assertEquals(1.44f, plan.ttsSpeed, 1e-5f)
        assertEquals(BoundaryType.EXCLAMATION_OR_QUESTION, plan.boundaryType)
    }

    @Test
    fun jitterIsDeterministic() {
        val context = ctx("Kapı yavaşça açıldı.", index = 17)
        val first = ProsodyPlanner.plan(context, tr, ProsodyPreset.CALM, 1.0f, 1.0f)
        repeat(5) { assertEquals(first, ProsodyPlanner.plan(context.copy(), tr, ProsodyPreset.CALM, 1.0f, 1.0f)) }
    }

    @Test
    fun jitterVariesBetweenSentencesWithinEightPercent() {
        val pauses = (0 until 40).map { i -> pause(ctx("Cümle numarası $i burada bitti.", index = i)) }
        pauses.forEach { assertWithinJitter(400.0, it, "sentence") }
        assertTrue("anti-metronome: only ${pauses.toSet().size} distinct pauses", pauses.toSet().size >= 10)
        assertTrue("jitter must reach below the base", pauses.any { it < 400 })
        assertTrue("jitter must reach above the base", pauses.any { it > 400 })
    }

    @Test
    fun jitterDependsOnSegmentIndex() {
        val pauses = (0 until 10).map { i -> pause(ctx("Kapı açıldı.", index = i)) }
        assertTrue("same text at different indices: $pauses", pauses.toSet().size > 1)
    }

    @Test
    fun jitterDependsOnDisplayText() {
        val pauses = listOf("Kapı açıldı.", "Pencere açıldı.", "Gün doğdu.", "Ali geldi.", "Yağmur dindi.", "Su kaynadı.")
            .map { pause(ctx(it, index = 7)) }
        assertTrue("different texts at one index: $pauses", pauses.toSet().size > 1)
    }

    @Test
    fun fasterPlaybackShortensPausesProportionally() {
        for (context in representative.values.filter { type(it) != BoundaryType.SECTION_OR_HEADING }) {
            val normal = pause(context)
            val fast = pause(context, userSpeed = 2.0f)
            val slow = pause(context, userSpeed = 0.5f)
            assertTrue("2x: $fast vs $normal", abs(fast * 2 - normal) <= 2)
            assertTrue("0.5x: $slow vs $normal", abs(slow - normal * 2) <= 2)
        }
    }

    @Test
    fun pausesNeverGrowWithSpeed() {
        for (preset in ProsodyPreset.entries) {
            for (context in representative.values) {
                var previous = pause(context, preset, userSpeed = 0.5f)
                var u = 0.55f
                while (u <= 2.0001f) {
                    val current = pause(context, preset, userSpeed = u)
                    assertTrue("$preset ${context.displayText} at $u: $current > $previous", current <= previous)
                    previous = current
                    u += 0.05f
                }
            }
        }
    }

    @Test
    fun speedOutsideTheContractWindowIsClampedForPauses() {
        val context = representative.getValue(BoundaryType.SENTENCE_END)
        assertEquals(pause(context, userSpeed = 2.0f), pause(context, userSpeed = 4.0f))
        assertEquals(pause(context, userSpeed = 0.5f), pause(context, userSpeed = 0.1f))
        assertEquals(pause(context, userSpeed = 1.0f), pause(context, userSpeed = Float.NaN))
    }

    @Test
    fun pauseScaleIsAppliedOnce() {
        val context = representative.getValue(BoundaryType.PARAGRAPH_BREAK)
        val normal = pause(context)
        val scaled = pause(context, pauseScale = 1.5f)
        assertTrue("1.5x scale: $scaled vs $normal", abs(scaled - normal * 1.5) <= 1.5)
        assertWithinJitter(870.0, scaled, "CALM paragraph at pauseScale 1.5")
    }

    @Test
    fun pauseScaleIsClamped() {
        val context = representative.getValue(BoundaryType.SENTENCE_END)
        assertEquals(pause(context, pauseScale = 2.0f), pause(context, pauseScale = 5.0f))
        assertEquals(pause(context, pauseScale = 0.5f), pause(context, pauseScale = 0.1f))
        assertEquals(pause(context, pauseScale = 1.0f), pause(context, pauseScale = Float.NaN))
    }

    @Test
    fun lowPauseScaleMeaningfullyShortensPauses() {
        val context = representative.getValue(BoundaryType.SENTENCE_END)
        // CALM sentence 400 × 0.5 = 200, above its gently scaled floor.
        assertWithinJitter(200.0, pause(context, pauseScale = 0.5f), "CALM sentence at pauseScale 0.5")
    }

    @Test
    fun floorScalesGentlyWithPauseScale() {
        // BRISK section at 2x and pauseScale 0.5: 460 / 2 × 0.5 = 115 ms, lifted to floor 340 × √0.5 ≈ 240 ms.
        val section = representative.getValue(BoundaryType.SECTION_OR_HEADING)
        assertEquals(240, pause(section, ProsodyPreset.BRISK, userSpeed = 2.0f, pauseScale = 0.5f))
    }

    @Test
    fun pauseNeverDropsBelowTheCleanMinimum() {
        // BRISK dialogue at 2x and pauseScale 0.5: 190 / 2 × 0.5 ≈ 48 ms; floor 110 × √0.5 ≈ 78 ms; minimum 90 ms.
        val dialogue = representative.getValue(BoundaryType.DIALOGUE_OR_SUBTLE)
        assertEquals(90, pause(dialogue, ProsodyPreset.BRISK, userSpeed = 2.0f, pauseScale = 0.5f))
    }

    @Test
    fun pauseNeverExceedsTheCeiling() {
        // CALM section at 0.5x and pauseScale 2.0: 700 × 2 × 2 = 2800 ms, capped at 2200 ms.
        val section = representative.getValue(BoundaryType.SECTION_OR_HEADING)
        assertEquals(2200, pause(section, ProsodyPreset.CALM, userSpeed = 0.5f, pauseScale = 2.0f))
    }

    @Test
    fun everyPauseStaysWithinMinimumAndCeiling() {
        val values = listOf(Float.NaN, 0f, 0.5f, 0.75f, 1f, 1.5f, 2f, 3f)
        for (preset in ProsodyPreset.entries) for (context in representative.values) {
            for (u in values) for (s in values) {
                val p = pause(context, preset, userSpeed = u, pauseScale = s)
                assertTrue("$preset ${context.displayText} u=$u s=$s: $p", p in 90..2200)
            }
        }
    }

    // ---- integration with the frozen text pipeline ------------------------------------------------------------------

    @Test
    fun indexedChapterClassifiesEachBoundaryFromDisplayText() {
        val chapter = BookIndexer.assemble(
            0,
            listOf(
                RawBlock(BlockKind.HEADING, "Bölüm Bir"),
                RawBlock(BlockKind.PARAGRAPH, "Hâlâ bekliyordu… Kapı yavaşça açıldı. — Kim o? diye sordu."),
                RawBlock(BlockKind.PARAGRAPH, "Sessizlik."),
            ),
            tr,
        )
        val contexts = chapter.segments.indices.map { SegmentContext.of(chapter, it) }
        assertEquals(
            listOf("Bölüm Bir", "Hâlâ bekliyordu…", "Kapı yavaşça açıldı.", "— Kim o? diye sordu.", "Sessizlik."),
            contexts.map { it.displayText },
        )
        assertEquals(
            listOf(
                BoundaryType.SECTION_OR_HEADING,
                BoundaryType.ELLIPSIS_OR_PAUSE_DASH,
                BoundaryType.SENTENCE_END,
                BoundaryType.PARAGRAPH_BREAK,
                BoundaryType.SECTION_OR_HEADING,
            ),
            contexts.map { ProsodyPlanner.classify(it, tr) },
        )
        assertEquals(listOf(0, 1, 2, 3, 4), contexts.map { it.segmentIndex })
        assertEquals("Kapı yavaşça açıldı.", contexts[1].nextDisplayText)
        assertEquals(null, contexts[4].nextDisplayText)
    }

    // ---- A3.1 P1-1: a segment whose block is missing is not a heading, and never a crash ------------------------------

    /** Two sentences of one paragraph whose [blockIndex] names no block in [blocks]. */
    private fun chapterWithMissingBlock(blockIndex: Int, blocks: List<Block>): ChapterText {
        val first = "Bir cümle."
        val text = "$first İki cümle."
        return ChapterText(
            chapterIndex = 0,
            text = text,
            blocks = blocks,
            segments = listOf(
                TextSegment(0, blockIndex, 0, first.length, first),
                TextSegment(1, blockIndex, first.length + 1, text.length, "İki cümle."),
            ),
        )
    }

    private fun assertPlansAsBody(chapter: ChapterText, label: String) {
        val context = SegmentContext.of(chapter, 0)
        assertEquals("$label: isHeading", false, context.isHeading)
        assertEquals("$label: endsBlock", false, context.endsBlock)
        assertEquals(label, BoundaryType.SENTENCE_END, ProsodyPlanner.classify(context, tr))
        val plan = ProsodyPlanner.plan(context, tr, ProsodyPreset.CALM, 1.0f, 1.0f)
        assertEquals(label, BoundaryType.SENTENCE_END, plan.boundaryType)
        assertTrue("$label: ${plan.trailingPauseMs}", plan.trailingPauseMs > 0)
        // The chapter's last segment is still a section end, from the segment list alone.
        assertEquals(label, BoundaryType.SECTION_OR_HEADING, ProsodyPlanner.classify(SegmentContext.of(chapter, 1), tr))
    }

    @Test
    fun outOfRangeBlockIndexIsNotAHeading() {
        // Block 0 is a heading: a lookup that fell back to it would wrongly read the paragraph as a section title.
        val heading = listOf(Block(0, BlockKind.HEADING, 0, 21))
        assertPlansAsBody(chapterWithMissingBlock(blockIndex = 5, blocks = heading), "blockIndex past the end")
        assertPlansAsBody(chapterWithMissingBlock(blockIndex = -1, blocks = heading), "negative blockIndex")
    }

    @Test
    fun emptyBlockListIsNotAHeading() {
        assertPlansAsBody(chapterWithMissingBlock(blockIndex = 0, blocks = emptyList()), "no blocks")
    }

    // ---- v1.7.1 comma breath ---------------------------------------------------------------------------------------

    private fun comma(
        preset: ProsodyPreset,
        userSpeed: Float = 1.0f,
        pauseScale: Float = 1.0f,
        context: SegmentContext = ctx("Ve sonra başladı, korkunç bir çağrı üzerine suçlu bir şey gibi."),
    ): Int = ProsodyPlanner.plan(context, tr, preset, userSpeed, pauseScale).commaPauseMs

    @Test
    fun commaBreathBasesAreExactPerPreset() {
        assertEquals(240, comma(ProsodyPreset.CALM))
        assertEquals(180, comma(ProsodyPreset.NATURAL))
        assertEquals(120, comma(ProsodyPreset.BRISK))
    }

    @Test
    fun commaBreathIsScaledOnceByThePauseScale() {
        assertEquals(120, comma(ProsodyPreset.CALM, pauseScale = 0.5f))
        assertEquals(90, comma(ProsodyPreset.NATURAL, pauseScale = 0.5f))
        assertEquals(60, comma(ProsodyPreset.BRISK, pauseScale = 0.5f))
        assertEquals(360, comma(ProsodyPreset.CALM, pauseScale = 1.5f))
        assertEquals(270, comma(ProsodyPreset.NATURAL, pauseScale = 1.5f))
        assertEquals(180, comma(ProsodyPreset.BRISK, pauseScale = 1.5f))
        // Linear in the scale, never squared: 2.0 doubles the 1.0 breath exactly.
        for (preset in ProsodyPreset.entries) {
            assertEquals(preset.name, 2 * comma(preset), comma(preset, pauseScale = 2.0f))
        }
    }

    @Test
    fun commaBreathPauseScaleIsClampedLikeTheTrailingPause() {
        assertEquals(comma(ProsodyPreset.CALM, pauseScale = 2.0f), comma(ProsodyPreset.CALM, pauseScale = 3.0f))
        assertEquals(comma(ProsodyPreset.CALM, pauseScale = 0.5f), comma(ProsodyPreset.CALM, pauseScale = 0.1f))
        assertEquals(240, comma(ProsodyPreset.CALM, pauseScale = Float.NaN))
    }

    @Test
    fun aFasterUserSpeedShortensTheCommaBreathOnceLikeTheTrailingPause() {
        assertEquals(120, comma(ProsodyPreset.CALM, userSpeed = 2.0f))
        assertEquals(192, comma(ProsodyPreset.CALM, userSpeed = 1.25f))
        assertEquals(144, comma(ProsodyPreset.NATURAL, userSpeed = 1.25f))
        assertEquals(240, comma(ProsodyPreset.BRISK, userSpeed = 0.5f))
        // Speed and scale meet once each: 240 × 1.5 / 1.25.
        assertEquals(288, comma(ProsodyPreset.CALM, userSpeed = 1.25f, pauseScale = 1.5f))
    }

    @Test
    fun commaBreathIgnoresTheBoundaryAndCarriesNoJitter() {
        val contexts = listOf(
            ctx("Bir.", index = 0),
            ctx("Başka bir cümle, bambaşka bir uzunlukta.", index = 7),
            ctx("Başlık", isHeading = true),
            ctx("Paragrafın sonu.", endsBlock = true),
        )
        for (preset in ProsodyPreset.entries) {
            val values = contexts.map { comma(preset, context = it) }.toSet()
            assertEquals("${preset.name}: $values", setOf(ProsodyProfile.of(preset).commaBreathMs), values)
        }
    }

    @Test
    fun theCommaBreathStaysBelowEveryBoundaryPauseOfItsPreset() {
        // A breath must never sound like a sentence end: it is under the shortest boundary base (dialogue), and the
        // same pauseScale and speed scale both, so the order holds at every setting.
        for (preset in ProsodyPreset.entries) {
            val profile = ProsodyProfile.of(preset)
            val shortest = profile.basePauseMs.values.min()
            assertTrue("${preset.name}: ${profile.commaBreathMs} vs $shortest", profile.commaBreathMs < shortest)
        }
    }
}
