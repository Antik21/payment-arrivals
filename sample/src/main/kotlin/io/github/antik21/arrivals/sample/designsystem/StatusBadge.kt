package io.github.antik21.arrivals.sample.designsystem

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource

enum class Tone { Neutral, Muted, Progress, Success, Caution, Unverified }

@Composable
private fun Tone.color(): Color {
    val scheme = MaterialTheme.colorScheme
    return when (this) {
        Tone.Neutral -> scheme.primary
        Tone.Muted -> scheme.onSurfaceVariant
        Tone.Progress -> scheme.secondary
        Tone.Success -> Arrivals.success.success
        Tone.Caution, Tone.Unverified -> scheme.tertiary
    }
}

/**
 * Words and an icon carry the status; colour only supports them. Quiet, so that a list of them
 * does not shout; it does not merge semantics, so that TalkBack reads it as part of its row.
 */
@Composable
fun StatusBadge(
    label: String,
    @DrawableRes icon: Int,
    tone: Tone,
    modifier: Modifier = Modifier,
) {
    val color = tone.color()
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(Arrivals.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, Modifier.size(Arrivals.sizes.iconSmall.scaledWithText()), tint = color)
        Text(label, style = Arrivals.type.label, color = color)
    }
}
