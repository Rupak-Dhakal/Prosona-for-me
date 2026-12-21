package app.dinle.ui.pronunciation

import androidx.compose.runtime.saveable.SaverScope
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import org.junit.Assert.assertEquals
import org.junit.Test

/** The editor shows one global scope; its language survives choosing a book, and a rotation. */
class RuleDraftStateTest {
    private fun draft(scope: RuleScope) = RuleDraftState.create(rule = null, defaultScope = scope, sampleText = null)

    private val book = RuleScope(BookId("b"), BookLanguage.EN)

    @Test fun theGlobalLanguageIsKeptWhileABookIsChosen() {
        val draft = draft(RuleScope(null, BookLanguage.TR))
        draft.scope = RuleScope(null, BookLanguage.HR)
        draft.scope = book
        assertEquals(BookLanguage.HR, draft.globalLanguage)
        assertEquals(BookLanguage.EN, draft.toDraft().language)
        assertEquals("b", draft.toDraft().bookId?.value)
    }

    @Test fun aBookRuleOffersItsOwnLanguageGlobally() {
        assertEquals(BookLanguage.EN, draft(book).globalLanguage)
    }

    @Test fun bothSurviveARotation() {
        val draft = draft(RuleScope(null, BookLanguage.VI))
        draft.scope = book
        val saved = with(RuleDraftState.Saver) { SaverScope { true }.save(draft) }!!
        val restored = RuleDraftState.Saver.restore(saved)!!
        assertEquals(book, restored.scope)
        assertEquals(BookLanguage.VI, restored.globalLanguage)
    }
}
