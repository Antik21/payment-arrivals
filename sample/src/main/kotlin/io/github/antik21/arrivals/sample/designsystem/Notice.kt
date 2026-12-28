package io.github.antik21.arrivals.sample.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import io.github.antik21.arrivals.sample.R

/** Something a person should look at: what happened and what to do about it. */
@Composable
fun IssueNotice(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    severe: Boolean = false,
    settled: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val signal =
        when {
            settled -> colors.onSurfaceVariant
            severe -> colors.error
            else -> colors.tertiary
        }
    Row(
        modifier
            .fillMaxWidth()
            // A step above the cards, so that a notice stays visible inside one.
            .background(colors.surfaceContainerHigh, MaterialTheme.shapes.medium)
            .padding(Arrivals.spacing.l)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(Arrivals.spacing.m),
    ) {
        Icon(
            painterResource(if (settled) R.drawable.ic_refund else R.drawable.ic_issue),
            null,
            Modifier.size(Arrivals.sizes.icon.scaledWithText()),
            tint = signal,
        )
        Column {
            Text(title, style = Arrivals.type.label, color = if (severe) signal else colors.onSurface)
            Text(message, style = Arrivals.type.body, color = colors.onSurface)
        }
    }
}
