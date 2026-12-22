package app.dinle.ui.models

import app.dinle.importer.Rejection
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class RejectionTextTest {
    private val all: List<Rejection> = listOf(
        Rejection.MissingFiles(listOf("tokens.txt")),
        Rejection.EmptyFiles(listOf("voice.bin")),
        Rejection.MultipleOnnx(listOf("a.onnx", "b.onnx")),
        Rejection.UnknownLanguage,
        Rejection.Unrecognized,
        Rejection.CannotOpen,
        Rejection.NotAnArchive,
        Rejection.Unreadable,
        Rejection.AlreadyInstalled("piper-tr"),
        Rejection.CannotMove,
    )

    @Test fun everyRejectionHasItsOwnString() {
        val ids = all.map(::rejectionText)
        ids.forEach { assertNotEquals(0, it) }
        assertEquals(all.size, ids.toSet().size)
    }

    @Test fun argumentsAreTheFileNamesOrTheId() {
        assertArrayEquals(arrayOf<Any>("a.onnx, b.onnx"), rejectionArgs(Rejection.MultipleOnnx(listOf("a.onnx", "b.onnx"))))
        assertArrayEquals(arrayOf<Any>("piper-tr"), rejectionArgs(Rejection.AlreadyInstalled("piper-tr")))
        assertArrayEquals(
            arrayOf<Any>(
                "English, Türkçe, Español, Deutsch, Français, Português, Bahasa Indonesia, Tiếng Việt, Svenska, Dansk, Suomi, " +
                    "Italiano, Nederlands, Polski, Čeština, Magyar, Română, Українська, Русский, हिन्दी, العربية",
            ),
            rejectionArgs(Rejection.UnknownLanguage),
        )
        assertEquals(0, rejectionArgs(Rejection.CannotMove).size)
    }
}
