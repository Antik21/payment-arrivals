package io.github.antik21.arrivals.sample.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/** How far the arrival has got, from 0 to 1. Read it while drawing. */
@Stable
class Arrival(
    val progress: () -> Float,
) {
    companion object {
        val Done = Arrival { 1f }
    }
}

/**
 * The one hero moment. With [play] false, or with system animations off, the check mark is there at once.
 */
@Composable
fun rememberArrival(play: Boolean): Arrival {
    val progress = remember(play) { Animatable(if (play) 0f else 1f) }
    val spring = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(play) {
        if (play) {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            progress.animateTo(1f, spring)
        }
    }
    return remember(progress) { Arrival { progress.value } }
}
