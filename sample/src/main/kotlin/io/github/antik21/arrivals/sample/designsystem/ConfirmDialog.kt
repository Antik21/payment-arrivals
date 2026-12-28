package io.github.antik21.arrivals.sample.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId

/**
 * For a step that cannot be taken back. [facts] show what it is about, the amount and the address in full.
 * The safe way out is the prominent button; [modifier] goes to the confirming one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirm: String,
    cancel: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    facts: @Composable ColumnScope.() -> Unit = {},
) {
    BasicAlertDialog(
        onDismissRequest = onCancel,
        // The dialog is a window of its own, so the screen's setting does not reach it.
        modifier = Modifier.semantics { testTagsAsResourceId = true },
    ) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(Arrivals.spacing.l),
                verticalArrangement = Arrangement.spacedBy(Arrivals.spacing.m),
            ) {
                Text(title, Modifier.semantics { heading() }, style = Arrivals.type.title)
                facts()
                Text(message, style = Arrivals.type.body)
                PrimaryButton(cancel, onCancel)
                SecondaryButton(confirm, onConfirm, modifier)
            }
        }
    }
}
