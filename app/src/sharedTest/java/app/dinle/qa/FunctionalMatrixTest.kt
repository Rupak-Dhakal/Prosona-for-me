package app.dinle.qa

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.dinle.DinleApp
import app.dinle.MainActivity
import app.dinle.R
import app.dinle.core.model.Book
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.ChapterText
import app.dinle.core.model.PositionSource
import app.dinle.core.model.ReadingPosition
import app.dinle.core.search.SearchHit
import app.dinle.core.tts.EngineKind
import app.dinle.data.AccentPalette
import app.dinle.data.AppLanguage
import app.dinle.data.AppTheme
import app.dinle.data.repository.SentenceTarget
import app.dinle.importer.ImportResult
import app.dinle.qa.ScreenAudit.flatten
import app.dinle.qa.ScreenAudit.textLayout
import app.dinle.ui.common.BookDirection
import app.dinle.ui.common.MiniPlayerBar
import app.dinle.ui.common.MiniPlayerItem
import app.dinle.ui.common.UiDirection
import app.dinle.ui.common.isRtl
import app.dinle.ui.nav.Navigator
import app.dinle.ui.navigation.MainShell
import app.dinle.ui.navigation.MainTab
import app.dinle.ui.reader.BookSearch
import app.dinle.ui.reader.GoToPageDialog
import app.dinle.ui.reader.ListenBar
import app.dinle.ui.reader.ListenState
import app.dinle.ui.reader.SearchSheet
import app.dinle.ui.theme.DinleTheme
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

/** Track A3: books, search, two directions on one screen and PDFs, through the app's real importer, database and screens. */
@RunWith(AndroidJUnit4::class)
class FunctionalMatrixTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: DinleApp get() = ApplicationProvider.getApplicationContext()
    private val container get() = app.container
    private val imported = ArrayList<BookId>()

    @Before
    fun setUp() {
        QaDevice.setUp()
        PDFBoxResourceLoader.init(app)
    }

    @After
    fun tearDown() {
        try {
            runBlocking { imported.forEach { container.epubImporter.delete(it) } }
        } finally {
            QaDevice.reset()
        }
    }

    // --- Language switch round trip ---

    @Test
    fun savedSentencesSurviveALanguageRoundTrip() {
        val report = QaReport("anchors")
        for ((language, own) in LOCALE_TEXT) {
            val book = import("Round trip ${language.tag}.epub", Fixtures.epub(unique("Round trip"), "en", JOINED + own + ENGLISH))
            val chapter = chapter(book)
            val saved = chapter.segments.mapIndexed { i, s -> target(book, i, s.start, chapter.text.substring(s.start, s.end)) }
            runBlocking {
                saved.forEach {
                    container.bookmarkRepository.toggleBookmark(it)
                    container.bookmarkRepository.saveQuote(it, NOTE)
                }
            }
            val before = rows(book.id)
            val findings = ArrayList<String>()
            if (before.size != saved.size * 2 || saved.size < 6) findings += "fixture: ${before.size} rows for ${saved.size} sentences"
            for ((step, to) in listOf(language, BookLanguage.EN, language, BookLanguage.EN).withIndex()) {
                runBlocking { container.epubImporter.setLanguage(book.id, to) }
                val now = checkNotNull(runBlocking { container.bookRepository.book(book.id) })
                if (now.language != to) findings += "step $step: language is ${now.language}"
                val text = chapter(now).text
                val after = rows(book.id)
                if (after.map { it.copy(sentenceIndex = 0, charOffset = 0) } != before.map { it.copy(sentenceIndex = 0, charOffset = 0) }) {
                    findings += "step $step to ${to.tag}: a saved row changed more than its place"
                }
                for (row in after) {
                    val there = text.substring(row.charOffset.coerceIn(0, text.length)).withoutJoiners()
                    if (!there.startsWith(row.sentenceText.withoutJoiners())) {
                        findings += "step $step to ${to.tag}: ${row.kind} on \"${row.sentenceText.take(30)}\" is at \"${there.take(30)}\""
                    }
                }
                if (to == BookLanguage.EN && after != before) findings += "step $step: back in English, the offsets differ from the first ones"
            }
            report.record(language.tag, "1.0", "EN→${language.tag}→EN→${language.tag}→EN", findings)
        }
        report.finish()
    }

    // --- Search ---

    @Test
    fun searchFindsAccentedAndVocalizedWordsAtTheirOwnOffsets() {
        val report = QaReport("search")
        for (case in SEARCHES) {
            val book = import("Search.epub", Fixtures.epub(unique("Search"), case.language.tag, listOf(case.text)))
            val text = chapter(book).text
            // An independent reading of the page: the word's letters, each with any marks of its own.
            val expected = Regex(case.pattern).findAll(text).map { it.range.first to it.value }.toList()
            var opened: SearchHit? = null
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val search = BookSearch(scope, { book }, container.chapterTextCache::get)
            val findings = ArrayList<String>()
            onScreen(case.ui, { SearchSheet(search, book, onOpen = { opened = it }, onDismiss = {}) }) {
                compose.onNode(hasSetTextAction()).performTextReplacement(case.query)
                compose.waitUntil(15_000) { search.state.value.let { !it.tooShort && !it.searching } }
                compose.waitForIdle()
                val hits = search.state.value.hits
                val found = hits.map { it.charOffset to text.substring(it.charOffset, it.charOffset + it.matchLength) }
                if (expected.isEmpty() || found != expected) findings += "\"${case.query}\" found $found, the page has $expected"
                val drawn = layouts().flatMap { l -> l.layoutInput.text.let { t -> t.spanStyles.map { t.text.substring(it.start, it.end) } } }
                if (drawn != expected.map { it.second }) findings += "highlighted $drawn, expected ${expected.map { it.second }}"
                if (hits.isNotEmpty()) {
                    compose.onAllNodes(hasClickAction() and hasText(expected.first().second, substring = true)).apply {
                        if (fetchSemanticsNodes().isEmpty()) findings += "no result row to tap" else this[0].performClick()
                    }
                    compose.waitForIdle()
                    if (findings.isEmpty() && opened != hits.first()) findings += "the row opened $opened"
                }
            }
            scope.cancel()
            report.record(case.language.tag, "1.0", "Search \"${case.query}\"", findings)
        }
        report.finish()
    }

    // --- Two directions on one screen ---

    @Test
    fun figuresAndNamesKeepTheirOrderInTheOtherDirection() {
        val report = QaReport("bidi")
        for ((ui, language, title) in listOf(
            Triple(AppLanguage.AR, BookLanguage.EN, "Sea Notes (Part 2)."),
            Triple(AppLanguage.EN, BookLanguage.AR, "رحلة البحر (الجزء 2)."),
        )) {
            val pair = "${ui.tag} UI, ${language.tag} book"
            val book = import("Bidi.epub", Fixtures.epub(title + unique(""), language.tag, if (language == BookLanguage.AR) ARABIC else ENGLISH))
                .copy(title = title)
            onScreen(ui, { MiniPlayerBar(MiniPlayerItem(book, playing = true), onOpen = {}, onPlayPause = {}) }) { root ->
                val layout = layouts().filter { it.layoutInput.text.text == title }.maxByOrNull { it.size.width } // the cover repeats it, small
                report.record(ui.tag!!, "1.0", "Title, $pair", layout?.let { runsOn(it, 0, title.length, rtl = language.isRtl) } ?: listOf("title not on screen"), root)
            }
            onScreen(ui, { ListenBar(ListenState(), EngineKind.QUALITY, speed = 1.2f, chapterProgress = 0.4f, onPlayPause = {}, onSkip = {}, onOpenListening = {}, onOpenModels = {}) }) { root ->
                report.record(ui.tag!!, "1.0", "Speed, $pair", figures(layouts(), Regex("[0-9٠-٩.٫]+×")), root)
            }
            container.positionRepository.saveNow(ReadingPosition(book.id, 0, chapter(book).text.length / 2, PositionSource.MANUAL, System.currentTimeMillis()))
            runBlocking { container.positionRepository.flush() }
            onScreen(ui, { MainShell(container, remember { Navigator() }, MainTab.LIBRARY, onTab = {}, tabStates = rememberSaveableStateHolder()) }) { root ->
                val shown = { layouts().filter { PERCENT.containsMatchIn(it.layoutInput.text.text) } }
                try {
                    compose.waitUntil(15_000) { shown().isNotEmpty() }
                } catch (e: ComposeTimeoutException) {
                    // Reported below, with the screen.
                }
                report.record(ui.tag!!, "1.0", "Percent, $pair", figures(shown(), PERCENT), root)
            }
            goToPage(ui, language, report, pair)
        }
        report.finish()
    }

    private fun goToPage(ui: AppLanguage, language: BookLanguage, report: QaReport, pair: String) {
        if (!QaDevice.SHOWS_ALERTS) return report.skipped(ui.tag!!, "Go to page, $pair", "a dialog with a field never settles under Robolectric; the emulator runs this")
        val findings = ArrayList<String>()
        var went: Int? = null
        onScreen(ui, { BookDirection(language.isRtl) { UiDirection { GoToPageDialog(0, 100, onGo = { went = it }, onDismiss = {}) } } }) {
            val go = compose.onNode(hasText(app.localized(ui).getString(R.string.action_go)) and hasClickAction())
            for ((typed, page) in listOf("42" to 42, "٤٢" to 42, "٠٧" to 7, "١٠٠" to 100)) {
                went = null
                compose.onNode(hasSetTextAction()).performTextReplacement(typed)
                go.performClick()
                compose.waitForIdle()
                if (went != page - 1) findings += "\"$typed\" went to ${went?.plus(1)}, not $page"
            }
            for (typed in listOf("٠", "١٠١", "٤٢٪")) {
                compose.onNode(hasSetTextAction()).performTextReplacement(typed)
                try {
                    go.assertIsNotEnabled()
                } catch (e: AssertionError) {
                    findings += "\"$typed\" is accepted as a page"
                }
            }
        }
        report.record(ui.tag!!, "1.0", "Go to page, $pair", findings)
    }

    /** Every Arabic string of the app: file names, percentages and figures must read left to right inside it. */
    @Test
    fun arabicStringsKeepTheirLatinPiecesWhole() {
        val report = QaReport("bidi-strings")
        val context = app.localized(AppLanguage.AR)
        val measurer = TextMeasurer(createFontFamilyResolver(context), Density(2f), LayoutDirection.Rtl)
        var checked = 0
        for (field in R.string::class.java.fields) {
            val raw = context.getString(field.getInt(null))
            // Formatted as the app does it, so in Arabic-Indic digits where Android uses them.
            val holders = Regex("%(?:(\\d)\\$)?([ds])").findAll(raw).toList()
            val args = arrayOfNulls<Any>(holders.size).also { a ->
                holders.forEachIndexed { i, m -> a[(m.groupValues[1].toIntOrNull() ?: (i + 1)) - 1] = if (m.groupValues[2] == "d") 45 else "42" }
            }
            val text = if (holders.isEmpty()) raw else context.getString(field.getInt(null), *args)
            if (!LTR_PIECE.containsMatchIn(text) || text.none { Character.getDirectionality(it) == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC } && text.length > 40) continue
            checked++
            report.record("ar", "1.0", "string ${field.name}", figures(listOf(measurer.measure(text)), LTR_PIECE))
        }
        report.record("ar", "1.0", "strings with Latin pieces", if (checked < 5) listOf("only $checked strings were checked") else emptyList())
        report.finish()
    }

    // --- PDF ---

    @Test
    fun pdfsAreReadInReadingOrder() {
        val report = QaReport("pdf")
        val latin = List(24) { "This is line number ${WORDS[it % 12]} of the ${if (it < 12) "first" else "second"} column." }
        report.pdf("en", "two columns", latin, Fixtures.pdf(unique("Columns"), columns(latin, 60f, 330f), size = 11f))
        val naskh = QaDevice.naskhFont()
        if (naskh == null) {
            report.skipped("ar", "system Naskh", "this device has no NotoNaskhArabic-Regular.ttf")
        } else {
            val page = ARABIC_LINES.mapIndexed { i, text -> Fixtures.Line(text, 540f, 720f - 22f * i) }
            report.pdf("ar", "system Naskh", ARABIC_LINES, Fixtures.pdf(unique("Naskh"), page, naskh))
            val columns = List(24) { "${AR_WORDS[it % 12]} كان في العمود ${if (it < 12) "الأيمن" else "الأيسر"} سطر" }
            report.pdf("ar", "two columns", columns, Fixtures.pdf(unique("Columns"), columns(columns, 550f, 280f), naskh))
            // Chrome draws ج as the bare body ح and a dot, and writes the letter in /ActualText.
            val stands = listOf(Fixtures.Stand("ج", "ح"), Fixtures.Stand("ب", "ٮ".takeIf { Fixtures.canDraw(naskh, it) } ?: "ح"))
            report.pdf("ar", "/ActualText", ARABIC_LINES, Fixtures.pdf(unique("Actual"), page, naskh, stands))
            val shaped = page.map { Fixtures.Line(Fixtures.presentationForms(it.text), it.x, it.y) }
            if (shaped.all { Fixtures.canDraw(naskh, it.text) }) {
                report.pdf("ar", "presentation forms", ARABIC_LINES, Fixtures.pdf(unique("Shaped"), shaped, naskh))
            } else {
                report.skipped("ar", "presentation forms", "this device's Naskh has no presentation-form glyphs")
            }
        }
        report.finish()
    }

    /** Row by row across the gap, the order in which naive extraction mixes the columns. */
    private fun columns(lines: List<String>, first: Float, second: Float): List<Fixtures.Line> = (0 until 12).flatMap { row ->
        listOf(Fixtures.Line(lines[row], first, 720f - 22f * row), Fixtures.Line(lines[row + 12], second, 720f - 22f * row))
    }

    private fun QaReport.pdf(lang: String, name: String, lines: List<String>, file: ByteArray) {
        val findings = try {
            val book = import("$name.pdf", file)
            val read = book.chapters.joinToString(" ") { chapter(book, it.index).text }.replace(Regex("\\s+"), " ").trim()
            val expected = lines.joinToString(" ")
            listOfNotNull(
                if (book.language.tag != lang) "language is ${book.language.tag}" else null,
                if (read != expected) "read \"$read\", the page says \"$expected\"" else null,
            )
        } catch (e: IllegalStateException) {
            listOf(e.message.orEmpty())
        }
        record(lang, "1.0", "PDF $name", findings)
    }

    // --- Helpers ---

    private fun unique(title: String): String = "$title ${System.nanoTime()}"

    private fun import(name: String, file: ByteArray): Book = runBlocking {
        val result = container.epubImporter.importFrom(name) { file.inputStream() }
        val id = (result as? ImportResult.Imported ?: error("$name was not imported: $result")).id
        imported += id
        checkNotNull(container.bookRepository.book(id))
    }

    private fun chapter(book: Book, index: Int = 0): ChapterText = runBlocking { container.chapterTextCache.get(book, index) }

    private fun rows(id: BookId) = runBlocking { container.bookmarkRepository.forBook(id) }.sortedBy { it.id }

    private fun target(book: Book, index: Int, offset: Int, sentence: String): SentenceTarget =
        SentenceTarget(book.id, book.title, 0, index, offset, null, sentence)

    private fun String.withoutJoiners(): String = filterNot { it == '\u200C' || it == '\u200D' || it == '\u0640' }.trim()

    private fun DinleApp.localized(language: AppLanguage) =
        createConfigurationContext(android.content.res.Configuration(resources.configuration).apply { setLocale(Locale.forLanguageTag(language.tag!!)) })

    private fun onScreen(language: AppLanguage, content: @Composable () -> Unit, check: (SemanticsNodeInteraction) -> Unit) {
        QaDevice.configure(language, 1f)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    DinleTheme(AppTheme.PAPER, AccentPalette.TERRACOTTA) { Surface(Modifier.fillMaxSize()) { content() } }
                }
            }
            compose.waitForIdle()
            check(compose.onAllNodes(isRoot())[0])
        }
    }

    private fun layouts(): List<TextLayoutResult> = compose.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()
        .flatMap { it.flatten() }.mapNotNull { it.textLayout() }

    private fun figures(layouts: List<TextLayoutResult>, piece: Regex): List<String> {
        val found = layouts.flatMap { l -> piece.findAll(l.layoutInput.text.text).map { l to it }.toList() }
        if (found.isEmpty()) return listOf("nothing like ${piece.pattern} on screen")
        return found.flatMap { (layout, match) -> runsOn(layout, match.range.first, match.range.last + 1, rtl = false) }
    }

    /** Neighbouring characters of [from] until [to] stand side by side in reading direction; a number in Arabic reads left to right. */
    private fun runsOn(layout: TextLayoutResult, from: Int, to: Int, rtl: Boolean): List<String> {
        val text = layout.layoutInput.text.text
        val seen = (from until to).filter { !text[it].isWhitespace() && Character.getType(text[it]).toByte() != Character.FORMAT }
        val sign = seen.last().takeIf { text[it] in "%٪" }
        if (sign != null) {
            // Arabic writes the sign on the left of its digits: either side is right, but it has to touch its number.
            val number = seen - sign
            val left = number.minOf { layout.getBoundingBox(it).left }
            val right = number.maxOf { layout.getBoundingBox(it).right }
            val box = layout.getBoundingBox(sign)
            val apart = if (box.center.x < left) left - box.right else box.left - right
            val split = if (apart > box.width || box.center.x in left..right) listOf("\"${text[sign]}\" is away from its number in \"$text\"") else emptyList()
            return split + runsOn(layout, from, sign, rtl)
        }
        return seen.zipWithNext().filter { (a, b) -> layout.getLineForOffset(a) == layout.getLineForOffset(b) }.mapNotNull { (a, b) ->
            val leftToRight = layout.getBoundingBox(a).center.x < layout.getBoundingBox(b).center.x
            if (leftToRight == rtl) "\"${text[a]}\" and \"${text[b]}\" are out of order in \"$text\"" else null
        }
    }

    private class SearchCase(val language: BookLanguage, val ui: AppLanguage, val query: String, val pattern: String, val text: String)

    private companion object {
        const val NOTE = "keep me"
        val PERCENT = Regex("[0-9٠-٩]+\\s?[%٪]")
        val LTR_PIECE = Regex("\\.[a-z]{2,}(\\.[a-z]{2,})*|[0-9٠-٩]+(\\.[0-9]+)?[%٪×]")

        /** Joiners and a tatweel, which only some languages keep in the text: every later offset moves with them. */
        val JOINED = listOf("The word क्‍या has a joiner, and क्‍या again. The word می‌روم has one too, and كتـــاب is stretched.")
        val ENGLISH = listOf(
            "The keeper climbed the stairs every evening. He lit the lamp before the sun had set.",
            "Nobody came to the island in winter. The boat brought letters, bread and oil in spring.",
        )
        val ARABIC = listOf("كان الحارس يصعد السلم كل مساء. ثم يشعل المصباح قبل الغروب.")
        val LOCALE_TEXT = listOf(
            BookLanguage.TR to "Işık dün gece İstanbul’da söndü. Bekçi yavaşça aşağı indi.",
            BookLanguage.DE to "Der Wärter stieg am Abend die Treppe hinauf. Er zündete die große Lampe an.",
            BookLanguage.VI to "Người gác đèn leo lên cầu thang mỗi tối. Ông thắp đèn trước khi mặt trời lặn.",
            BookLanguage.RU to "Смотритель поднимался по лестнице каждый вечер. Он зажигал лампу до заката.",
            BookLanguage.HI to "रखवाला हर शाम सीढ़ियाँ चढ़ता था। वह सूरज डूबने से पहले दीपक जलाता था।",
            BookLanguage.AR to "كان الحارس يصعد السلم كل مساء. ثم يشعل المصباح قبل الغروب.",
        )
        val SEARCHES = listOf(
            SearchCase(
                BookLanguage.AR, AppLanguage.AR, "كتاب", "ك\\p{M}*ت\\p{M}*ا\\p{M}*ب\\p{M}*",
                "قَرَأَ الوَلَدُ كِتَابًا جَدِيدًا. ثُمَّ وَضَعَ الكِتَابَ عَلَى الطَّاوِلَةِ وَفَتَحَ كتاب أَخِيهِ.",
            ),
            SearchCase(
                BookLanguage.AR, AppLanguage.EN, "المدرسه", "ا\\p{M}*ل\\p{M}*م\\p{M}*د\\p{M}*ر\\p{M}*س\\p{M}*ة\\p{M}*",
                "ذَهَبَ إِلَى المَدْرَسَةِ صَبَاحًا، وَكَانَتِ المَدْرَسَةُ بَعِيدَةً.",
            ),
            SearchCase(BookLanguage.TR, AppLanguage.TR, "isik", "[Iı]şık", "Işık söndü ve sonra ışık yine yandı."),
            SearchCase(BookLanguage.VI, AppLanguage.VI, "sach", "[Ss]ách", "Sách cũ nằm cạnh quyển sách mới."),
            SearchCase(BookLanguage.RU, AppLanguage.RU, "еще", "[Ее]щё", "Ещё утро, и он ещё спит."),
            SearchCase(BookLanguage.HI, AppLanguage.HI, "क्या", "क्\u200D?या", "क्‍या तुम आओगे? मैंने पूछा क्या हुआ।"),
        )
        val WORDS = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve")
        val AR_WORDS = listOf("أول", "ثان", "ثالث", "رابع", "خامس", "سادس", "سابع", "ثامن", "تاسع", "عاشر", "صغير", "كبير")
        val ARABIC_LINES = listOf(
            "كان الحارس يصعد السلم كل مساء في الساعة ٧ تماما",
            "ثم يشعل المصباح الكبير قبل أن تغيب الشمس في عام ١٩٢٣",
            "وجلس بجانب النافذة يكتب رسالة جميلة إلى أولاده الثلاثة",
        )
    }
}
