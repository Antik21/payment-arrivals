package io.github.antik21.arrivals.sample.designsystem

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow

/**
 * The one owner of what a field shows, reporting each edit as it is made. A value coming back is an echo, maybe an
 * old one: it is taken only before the first edit, or under a new [revision], when the app itself set the text.
 */
internal class FieldText(
    value: String,
    private val clean: (String) -> String,
    private val maxLength: Int,
    private val report: () -> (String) -> Unit,
) {
    val state = TextFieldState(value)
    private var reported = value
    private var edited = false

    /** The length the last refused edit would have made; null once another edit was taken. */
    var refused by mutableStateOf<Int?>(null)
        private set

    // Runs inside the edit: whatever is pressed next already has this text.
    val input =
        InputTransformation {
            tidy(clean)
            // The whole edit, a paste too: a part of it, or of what was there, is never silently lost.
            if (length > maxLength) {
                refused = length
                revertAllChanges()
            } else if (!asCharSequence().contentEquals(originalText)) {
                refused = null
            }
            tell(asCharSequence().toString())
        }

    fun tell(text: String) {
        if (text == reported) return
        reported = text
        edited = true
        report()(text)
    }

    fun offer(value: String) {
        if (edited || value == reported) return
        reported = value
        state.setTextAndPlaceCursorAtEnd(value)
    }
}

@Composable
internal fun rememberFieldText(
    value: String,
    revision: Any,
    onChange: (String) -> Unit,
    maxLength: Int = Int.MAX_VALUE,
    clean: (String) -> String,
): FieldText {
    val report by rememberUpdatedState(onChange)
    // Not saveable: after a rotation or a killed process the text comes from [value] alone.
    val field = remember(revision) { FieldText(value, clean, maxLength) { report } }
    LaunchedEffect(field, value) { field.offer(value) }
    // What does not pass the input transformation, such as undo.
    LaunchedEffect(field) { snapshotFlow { field.state.text.toString() }.collect(field::tell) }
    return field
}

// Only the part that differs is replaced, so that the cursor stays where the person is editing.
private fun TextFieldBuffer.tidy(clean: (String) -> String) {
    val typed = asCharSequence().toString()
    val wanted = clean(typed)
    if (wanted == typed) return
    val start = typed.commonPrefixWith(wanted).length
    val end = minOf(typed.commonSuffixWith(wanted).length, typed.length - start, wanted.length - start)
    replace(start, typed.length - end, wanted.substring(start, wanted.length - end))
}
