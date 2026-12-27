package io.github.antik21.arrivals.sample.designsystem

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics

enum class Tone { Neutral, Muted, Progress, Success, Caution, Unverified }

private data class ToneColors(
    val content: Color,
    val container: Color,
)

@Composable
private fun Tone.colors(): ToneColors {
    val scheme = MaterialTheme.colorScheme
    val success = Arrivals.success
    return when (this) {
        Tone.Neutral -> ToneColors(scheme.primary, scheme.surfaceContainerLowest)
        Tone.Muted -> ToneColors(scheme.onSurfaceVariant, scheme.surfaceContainerHighest)
        Tone.Progress -> ToneColors(scheme.onSecondaryContainer, scheme.secondaryContainer)
        Tone.Success -> ToneColors(success.onSuccessContainer, success.successContainer)
        Tone.Caution -> ToneColors(scheme.onTertiaryContainer, scheme.tertiaryContainer)
        Tone.Unverified -> ToneColors(scheme.tertiary, scheme.background)
    }
}

/** Words and an icon carry the status; colour only supports them. */
@Composable
fun StatusBadge(
    label: String,
    @DrawableRes icon: Int,
    tone: Tone,
    modifier: Modifier = Modifier,
) {
    val colors = tone.colors()
    val shape = MaterialTheme.shapes.small
    val stroke = Arrivals.sizes.stroke
    val dash = Arrivals.spacing.xs
    val radius = Arrivals.spacing.m
    Row(
        modifier
            .background(colors.container, shape)
            .drawBehind {
                if (tone == Tone.Neutral || tone == Tone.Unverified) {
                    val effect =
                        if (tone == Tone.Unverified) {
                            PathEffect.dashPathEffect(floatArrayOf(dash.toPx(), dash.toPx()))
                        } else {
                            null
                        }
                    drawRoundRect(
                        colors.content,
                        cornerRadius = CornerRadius(radius.toPx()),
                        style = Stroke(stroke.toPx() * 2, pathEffect = effect),
                    )
                }
            }.padding(horizontal = Arrivals.spacing.m, vertical = Arrivals.spacing.s)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(Arrivals.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(icon),
            null,
            Modifier.size(Arrivals.sizes.iconSmall.scaledWithText()),
            tint = colors.content,
        )
        Text(label, style = Arrivals.type.label, color = colors.content)
    }
}
