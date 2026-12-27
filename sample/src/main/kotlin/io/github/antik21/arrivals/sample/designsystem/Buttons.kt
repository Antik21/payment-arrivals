package io.github.antik21.arrivals.sample.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
) {
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapesFor(Arrivals.sizes.action),
        modifier = modifier.fillMaxWidth().heightIn(min = Arrivals.sizes.action),
        enabled = enabled && !busy,
        contentPadding = ButtonDefaults.contentPaddingFor(Arrivals.sizes.action),
    ) { ButtonLabel(text, busy, Arrivals.type.title) }
}

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
) {
    FilledTonalButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        // Neutral, so that the status stays the one strong surface.
        colors =
            ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
        modifier = modifier.fillMaxWidth().heightIn(min = Arrivals.sizes.touchTarget),
        enabled = enabled && !busy,
    ) { ButtonLabel(text, busy, Arrivals.type.label) }
}

@Composable
private fun ButtonLabel(
    text: String,
    busy: Boolean,
    style: TextStyle,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(Arrivals.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            CircularProgressIndicator(
                Modifier.size(Arrivals.sizes.iconSmall),
                color = LocalContentColor.current,
                strokeWidth = Arrivals.sizes.stroke * 2,
            )
        }
        Text(text, style = style, textAlign = TextAlign.Center)
    }
}
