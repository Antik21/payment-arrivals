package io.github.antik21.arrivals.sample.designsystem

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import io.github.antik21.arrivals.sample.R

/** Where the money is, as the screen stages it. */
enum class Stage { Waiting, Checking, PartlyThere, Settling, Arrived, Expired, Unverified, Failed }

private const val STACKING_FONT_SCALE = 1.3f

private data class StageColors(
    val card: Color,
    val content: Color,
    val emblem: Color,
    val mark: Color,
)

@Composable
private fun Stage.colors(): StageColors {
    val scheme = MaterialTheme.colorScheme
    val success = Arrivals.success
    return when (this) {
        Stage.Waiting -> {
            StageColors(scheme.primaryContainer, scheme.onPrimaryContainer, scheme.primary, scheme.onPrimary)
        }

        Stage.Checking, Stage.Settling -> {
            StageColors(scheme.secondaryContainer, scheme.onSecondaryContainer, scheme.secondary, scheme.onSecondary)
        }

        Stage.PartlyThere -> {
            StageColors(scheme.tertiaryContainer, scheme.onTertiaryContainer, scheme.tertiary, scheme.onTertiary)
        }

        Stage.Arrived -> {
            StageColors(success.successContainer, success.onSuccessContainer, success.success, success.onSuccess)
        }

        Stage.Expired -> {
            StageColors(
                scheme.surfaceContainerHighest,
                scheme.onSurfaceVariant,
                scheme.surface,
                scheme.onSurfaceVariant,
            )
        }

        Stage.Unverified -> {
            StageColors(scheme.surfaceContainerHigh, scheme.onSurface, scheme.surface, scheme.tertiary)
        }

        Stage.Failed -> {
            StageColors(scheme.errorContainer, scheme.onErrorContainer, scheme.error, scheme.onError)
        }
    }
}

/** That the screen updates itself, or that the last attempt failed. */
@Immutable
data class StageProgress(
    val running: String,
    val failed: String,
    val failing: Boolean,
    val runningModifier: Modifier = Modifier,
    val failedModifier: Modifier = Modifier,
)

/** A short line under the status, for example the time left. */
@Immutable
data class StageRemark(
    val text: String,
    val modifier: Modifier = Modifier,
)

/**
 * The status as the main thing on a screen: an emblem with its icon, words and what they mean, on the one
 * strong surface. Small, the emblem stands beside text aligned to the start; [hero], or with large fonts,
 * everything shares the centre. Only the words are announced, and only when they change.
 */
@Composable
fun StatusStage(
    stage: Stage,
    title: String,
    explanation: String,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    titleModifier: Modifier = Modifier,
    hero: Boolean = false,
    arrival: Arrival = Arrival.Done,
    remark: StageRemark? = null,
    progress: StageProgress? = null,
) {
    val colors = stage.colors()
    val spec = MaterialTheme.motionScheme.defaultEffectsSpec<Color>()
    val card by animateColorAsState(colors.card, spec, label = "stageCard")
    // A short window has no room for a large emblem: its words would end up under the buttons.
    val height =
        with(LocalDensity.current) {
            LocalWindowInfo.current.containerSize.height
                .toDp()
        }
    val large = hero && height >= Arrivals.sizes.heroWindow
    val stacked = large || LocalDensity.current.fontScale > STACKING_FONT_SCALE
    Surface(modifier.fillMaxWidth(), MaterialTheme.shapes.large, color = card, contentColor = colors.content) {
        val emblem = @Composable { Emblem(stage, icon, large, arrival, colors) }
        // Moved, not rebuilt, when the card changes its arrangement: TalkBack announces a change of a node
        // it knows, and a new one stays silent.
        val words = remember { movableContentOf { words: Words -> StageWords(words) } }
        val current = Words(title, explanation, large, stacked, titleModifier, remark, progress)
        if (stacked) {
            Column(
                Modifier.padding(Arrivals.spacing.l),
                verticalArrangement = Arrangement.spacedBy(Arrivals.spacing.m),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                emblem()
                words(current)
            }
        } else {
            Row(
                Modifier.padding(Arrivals.spacing.m),
                horizontalArrangement = Arrangement.spacedBy(Arrivals.spacing.m),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                emblem()
                words(current)
            }
        }
    }
}

@Composable
private fun Emblem(
    stage: Stage,
    @DrawableRes icon: Int,
    hero: Boolean,
    arrival: Arrival,
    colors: StageColors,
) {
    val size = if (hero) Arrivals.sizes.emblemHero else Arrivals.sizes.emblem
    when (stage) {
        Stage.Waiting, Stage.Checking, Stage.PartlyThere -> {
            WaitingEmblem(icon, size, colors.emblem, colors.mark)
        }

        Stage.Settling -> {
            SettlingEmblem(icon, size, colors.emblem, colors.card)
        }

        Stage.Arrived -> {
            ArrivalEmblem(arrival, size, colors.emblem, colors.mark)
        }

        Stage.Expired, Stage.Unverified, Stage.Failed -> {
            StillEmblem(icon, size, colors.emblem, colors.mark, dashed = stage == Stage.Unverified)
        }
    }
}

private data class Words(
    val title: String,
    val explanation: String,
    val hero: Boolean,
    val centred: Boolean,
    val titleModifier: Modifier,
    val remark: StageRemark?,
    val progress: StageProgress?,
)

@Composable
private fun StageWords(words: Words) {
    val align = if (words.centred) TextAlign.Center else TextAlign.Start
    val side = if (words.centred) Alignment.CenterHorizontally else Alignment.Start
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Arrivals.spacing.xs),
        horizontalAlignment = side,
    ) {
        Text(
            words.title,
            words.titleModifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            style = if (words.hero) Arrivals.type.statusHero else Arrivals.type.status,
            textAlign = align,
        )
        Text(
            words.explanation,
            style = if (words.hero) Arrivals.type.body else Arrivals.type.bodyDense,
            textAlign = align,
        )
        if (words.remark != null || words.progress != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Arrivals.spacing.s, side)) {
                words.remark?.let { Text(it.text, it.modifier, style = Arrivals.type.caption) }
                words.progress?.let { Progress(it, align) }
            }
        }
    }
}

/** Both lines are always laid out, so that a failed check does not move the code being scanned. */
@Composable
private fun Progress(
    progress: StageProgress,
    align: TextAlign,
) {
    val hidden = Modifier.alpha(0f).clearAndSetSemantics {}
    // One node for both lines: TalkBack announces a change of a node it already knows.
    val node =
        Modifier
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            .then(if (progress.failing) progress.failedModifier else progress.runningModifier)
    Box(node, contentAlignment = if (align == TextAlign.Center) Alignment.TopCenter else Alignment.TopStart) {
        Text(
            progress.running,
            if (progress.failing) hidden else Modifier,
            style = Arrivals.type.caption,
            textAlign = align,
        )
        Row(
            if (progress.failing) Modifier else hidden,
            horizontalArrangement = Arrangement.spacedBy(Arrivals.spacing.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(R.drawable.ic_issue),
                null,
                Modifier.size(Arrivals.sizes.iconSmall.scaledWithText()),
            )
            Text(progress.failed, style = Arrivals.type.label, textAlign = align)
        }
    }
}
