package io.github.antik21.arrivals.sample.designsystem

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import io.github.antik21.arrivals.sample.format.decimalText

enum class InputKind { Text, Decimal, Key }

@Composable
fun TextInput(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    kind: InputKind = InputKind.Text,
    error: String? = null,
    hint: String? = null,
    enabled: Boolean = true,
    onGo: (() -> Unit)? = null,
    /** Changes when the app sets the text itself; see [FieldText]. */
    revision: Any = Unit,
    maxLength: Int = Int.MAX_VALUE,
    /** Says why an edit that would exceed [maxLength] did nothing; given the length it would have made. */
    tooLong: @Composable (Int) -> String? = { null },
) {
    val field =
        rememberFieldText(value, revision, onValueChange, maxLength) {
            when (kind) {
                InputKind.Text -> it

                InputKind.Decimal -> decimalText(it)

                // An address or key has no spaces, and a pasted line break would hide part of it.
                InputKind.Key -> it.filterNot(Char::isWhitespace)
            }
        }
    val keyboard = LocalSoftwareKeyboardController.current
    val problem = error ?: field.refused?.let { tooLong(it) }
    OutlinedTextField(
        state = field.state,
        inputTransformation = field.input,
        modifier = modifier.fillMaxWidth().semantics { if (problem != null) error(problem) },
        enabled = enabled,
        label = { Text(label) },
        textStyle =
            when (kind) {
                InputKind.Text -> Arrivals.type.body
                InputKind.Decimal -> Arrivals.type.amount
                InputKind.Key -> Arrivals.type.mono
            },
        isError = problem != null,
        supportingText = (problem ?: hint)?.let { { Text(it) } },
        lineLimits =
            if (kind == InputKind.Decimal) TextFieldLineLimits.SingleLine else TextFieldLineLimits.Default,
        keyboardOptions =
            when (kind) {
                InputKind.Text -> KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
                InputKind.Decimal -> KeyboardOptions(keyboardType = KeyboardType.Decimal)
                InputKind.Key -> KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii)
            }.copy(imeAction = if (onGo == null) ImeAction.Default else ImeAction.Go),
        onKeyboardAction = { byDefault ->
            if (onGo == null) {
                byDefault()
            } else {
                keyboard?.hide()
                onGo()
            }
        },
        shape = MaterialTheme.shapes.medium,
    )
}
