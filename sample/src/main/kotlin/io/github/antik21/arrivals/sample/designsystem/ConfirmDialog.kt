package io.github.antik21.arrivals.sample.designsystem

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId

/** For a step that cannot be taken back. [modifier] goes to the confirming button. */
@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirm: String,
    cancel: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        // The dialog is a window of its own, so the screen's setting does not reach it.
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        title = { Text(title, style = Arrivals.type.title) },
        text = { Text(message, style = Arrivals.type.body) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = modifier) { Text(confirm, style = Arrivals.type.label) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(cancel, style = Arrivals.type.label) } },
    )
}
