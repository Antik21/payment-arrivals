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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection

private const val BRIEF_LINES = 2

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

/** The name of a task, for example in a sheet. */
@Composable
fun ScreenTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        modifier.semantics { heading() },
        style = Arrivals.type.title,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
fun BodyText(
    text: String,
    modifier: Modifier = Modifier,
    brief: Boolean = false,
) {
    Text(
        text,
        modifier,
        style = Arrivals.type.body,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = if (brief) BRIEF_LINES else Int.MAX_VALUE,
        overflow = TextOverflow.Ellipsis,
    )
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
    attention: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    // A bar is a shape, so it marks a row without relying on colour.
    val mark = MaterialTheme.colorScheme.onSurface
    val markWidth = Arrivals.spacing.xs
    Column(Modifier.fillMaxWidth()) {
        Column(
            modifier
                .fillMaxWidth()
                .clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
                .heightIn(min = Arrivals.sizes.touchTarget)
                .drawBehind {
                    if (attention) {
                        val width = markWidth.toPx()
                        val left = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - width
                        drawRect(mark, Offset(left, 0f), Size(width, size.height))
                    }
                }.padding(horizontal = Arrivals.spacing.l, vertical = Arrivals.spacing.m),
            verticalArrangement = Arrangement.spacedBy(Arrivals.spacing.s),
            content = content,
        )
        HorizontalDivider(thickness = Arrivals.sizes.stroke, color = MaterialTheme.colorScheme.outlineVariant)
    }
}
