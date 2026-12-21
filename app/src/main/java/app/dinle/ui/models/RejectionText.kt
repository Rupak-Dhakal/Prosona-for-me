package app.dinle.ui.models

import androidx.annotation.StringRes
import app.dinle.R
import app.dinle.importer.ModelManifest
import app.dinle.importer.Rejection

/** D11: each import rejection as a string resource; [rejectionArgs] gives its format arguments. */
@StringRes
fun rejectionText(r: Rejection): Int = when (r) {
    is Rejection.MissingFiles -> R.string.reject_missing_files
    is Rejection.EmptyFiles -> R.string.reject_empty_files
    is Rejection.MultipleOnnx -> R.string.reject_multiple_onnx
    Rejection.UnknownLanguage -> R.string.reject_unknown_language
    Rejection.Unrecognized -> R.string.reject_unrecognized
    Rejection.CannotOpen -> R.string.reject_cannot_open
    Rejection.NotAnArchive -> R.string.reject_not_archive
    Rejection.Unreadable -> R.string.reject_unreadable
    is Rejection.AlreadyInstalled -> R.string.reject_already_installed
    Rejection.CannotMove -> R.string.reject_cannot_move
}

/** File names and native language names are data, shown as is; the separator is the same in every language. */
fun rejectionArgs(r: Rejection): Array<Any> = when (r) {
    is Rejection.MissingFiles -> arrayOf(r.names.joinToString(", "))
    is Rejection.EmptyFiles -> arrayOf(r.names.joinToString(", "))
    is Rejection.MultipleOnnx -> arrayOf(r.names.joinToString(", "))
    is Rejection.AlreadyInstalled -> arrayOf(r.id)
    Rejection.UnknownLanguage -> arrayOf(ModelManifest.supportedPiperVoices())
    Rejection.Unrecognized, Rejection.CannotOpen, Rejection.NotAnArchive, Rejection.Unreadable, Rejection.CannotMove,
    -> emptyArray()
}
