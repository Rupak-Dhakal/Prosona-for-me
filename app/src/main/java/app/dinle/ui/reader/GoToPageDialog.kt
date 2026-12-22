package app.dinle.ui.reader

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import app.dinle.R
import app.dinle.ui.common.readInLayoutDirection
import app.dinle.ui.reader.paging.parseGoToPage

/** Longer than any page count, short enough that a stuck key cannot fill the field. */
private const val MAX_DIGITS = 6

/**
 * v1.4 rc2 §13.3: "Go to page", opened from the `Page X of Y` text. The field starts as the current page, selected,
 * so typing replaces it. "Go" (and the keyboard's Done) work only for a page in `1..pageCount`; anything else shows
 * the range as the field's error. [currentPage] and the value passed to [onGo] are 0-based slice indices.
 */
@Composable
fun GoToPageDialog(currentPage: Int, pageCount: Int, onGo: (Int) -> Unit, onDismiss: () -> Unit) {
    val initial = (currentPage + 1).toString()
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length)))
    }
    val target = parseGoToPage(field.text, pageCount)
    val invalid = field.text.isNotEmpty() && target == null
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.readInLayoutDirection(),
        title = { Text(stringResource(R.string.reader_go_to_page)) },
        text = {
            OutlinedTextField(
                value = field,
                onValueChange = { if (it.text.length <= MAX_DIGITS) field = it },
                label = { Text(stringResource(R.string.reader_go_to_page_field)) },
                singleLine = true,
                isError = invalid,
                supportingText = if (invalid) {
                    { Text(stringResource(R.string.reader_go_to_page_range, pageCount)) }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { target?.let(onGo) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            // Typing is the point of the dialog: focus the field and raise the number pad at once.
            LaunchedEffect(Unit) {
                focus.requestFocus()
                keyboard?.show()
            }
        },
        confirmButton = {
            TextButton(onClick = { target?.let(onGo) }, enabled = target != null) {
                Text(stringResource(R.string.action_go))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
