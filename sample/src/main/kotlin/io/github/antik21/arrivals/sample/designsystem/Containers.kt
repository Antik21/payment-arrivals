package io.github.antik21.arrivals.sample.designsystem

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics

/** A slip of paper: the surface that groups related lines. */
@Composable
fun Sheet(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            Modifier.padding(Arrivals.spacing.l),
            verticalArrangement = Arrangement.spacedBy(Arrivals.spacing.m),
            content = content,
        )
    }
}

@Composable
fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        modifier.semantics { heading() },
        style = Arrivals.type.label,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun BodyText(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(text, modifier, style = Arrivals.type.body, color = MaterialTheme.colorScheme.onSurface)
}

@Composable
fun CaptionText(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(text, modifier, style = Arrivals.type.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * A labelled value, stacked so that long keys and large fonts have the full width.
 * [isKey] marks an address, signature or id, which people compare character by character.
 */
@Composable
fun Field(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    isKey: Boolean = false,
) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        CaptionText(label)
        Text(
            value,
            style = if (isKey) Arrivals.type.mono else Arrivals.type.body,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
fun ListRow(
    onClick: () -> Unit,
    onClickLabel: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Column(
            modifier
                .fillMaxWidth()
                .clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
                .heightIn(min = Arrivals.sizes.touchTarget)
                .padding(horizontal = Arrivals.spacing.l, vertical = Arrivals.spacing.m),
            verticalArrangement = Arrangement.spacedBy(Arrivals.spacing.s),
            content = content,
        )
        HorizontalDivider(thickness = Arrivals.sizes.stroke, color = MaterialTheme.colorScheme.outlineVariant)
    }
}
