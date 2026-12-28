package io.github.antik21.arrivals.sample.designsystem

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
) {
    val keyboard = LocalSoftwareKeyboardController.current
    OutlinedTextField(
        value = if (kind == InputKind.Decimal) decimalText(value) else value,
        // An address or key has no spaces, and a pasted line break would hide part of it.
        onValueChange = {
            onValueChange(
                when (kind) {
                    InputKind.Text -> it
                    InputKind.Decimal -> decimalText(it)
                    InputKind.Key -> it.filterNot(Char::isWhitespace)
                },
            )
        },
        modifier = modifier.fillMaxWidth().semantics { if (error != null) error(error) },
        enabled = enabled,
        label = { Text(label) },
        textStyle =
            when (kind) {
                InputKind.Text -> Arrivals.type.body
                InputKind.Decimal -> Arrivals.type.amount
                InputKind.Key -> Arrivals.type.mono
            },
        isError = error != null,
        supportingText = (error ?: hint)?.let { { Text(it) } },
        singleLine = kind == InputKind.Decimal,
        keyboardOptions =
            when (kind) {
                InputKind.Text -> KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
                InputKind.Decimal -> KeyboardOptions(keyboardType = KeyboardType.Decimal)
                InputKind.Key -> KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii)
            }.copy(imeAction = if (onGo == null) ImeAction.Default else ImeAction.Go),
        keyboardActions =
            KeyboardActions(
                onGo = {
                    keyboard?.hide()
                    onGo?.invoke()
                },
            ),
        shape = MaterialTheme.shapes.medium,
    )
}
