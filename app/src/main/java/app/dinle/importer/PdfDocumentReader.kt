package app.dinle.importer

import app.dinle.core.pdf.PdfDocumentInput
import app.dinle.core.pdf.PdfRejectedException
import java.io.File

/**
 * v1.6 spec §4.1: the platform side of PDF import, behind an interface so the importer is JVM-tested with a fake (the
 * real one needs Android assets and graphics). Every method runs on the caller's IO thread.
 */
interface PdfDocumentReader {
    /** Text of every page, outline and metadata. Throws [PdfRejectedException] (ENCRYPTED or CORRUPTED). */
    fun read(file: File): PdfDocumentInput

    /** Writes page 1 as a JPEG of at most [maxPx] on its long side to [target]. False on any failure; never throws. */
    fun renderCover(file: File, target: File, maxPx: Int): Boolean
}
