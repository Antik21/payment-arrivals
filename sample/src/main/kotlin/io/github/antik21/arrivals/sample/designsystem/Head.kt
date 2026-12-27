package io.github.antik21.arrivals.sample.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow

private const val BRIEF_LINES = 2

/** The head of a screen: what the order is, how much and where it stands. */
@Composable
fun Headline(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Arrivals.spacing.s),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

/** Who is being paid. [brief] cuts it short where it must not push the amount away. */
@Composable
fun PayeeLabel(
    text: String,
    modifier: Modifier = Modifier,
    brief: Boolean = false,
) {
    HeadText(text, modifier, brief)
}

/** The receiver's note on the order. */
@Composable
fun OrderNote(
    text: String,
    modifier: Modifier = Modifier,
    brief: Boolean = false,
) {
    Text(
        text,
        modifier,
        style = Arrivals.type.body,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        maxLines = if (brief) BRIEF_LINES else Int.MAX_VALUE,
        overflow = TextOverflow.Ellipsis,
    )
}

/** A sentence that belongs to the head: what a status or a code means. */
@Composable
fun HeadText(
    text: String,
    modifier: Modifier = Modifier,
    brief: Boolean = false,
) {
    Text(
        text,
        modifier,
        style = Arrivals.type.body,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
        maxLines = if (brief) BRIEF_LINES else Int.MAX_VALUE,
        overflow = TextOverflow.Ellipsis,
    )
}

/** A small aside in the head: a caption over a figure, a time limit, a warning beside a button. */
@Composable
fun HeadRemark(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        modifier.fillMaxWidth(),
        style = Arrivals.type.caption,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}
