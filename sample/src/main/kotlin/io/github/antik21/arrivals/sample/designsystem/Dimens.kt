package io.github.antik21.arrivals.sample.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
data class Spacing(
    val xs: Dp = 4.dp,
    val s: Dp = 8.dp,
    val m: Dp = 12.dp,
    val l: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp,
)

@Immutable
data class Sizes(
    val touchTarget: Dp = 48.dp,
    val iconSmall: Dp = 18.dp,
    val icon: Dp = 24.dp,
    val iconLarge: Dp = 56.dp,
    val stroke: Dp = 1.dp,
    val action: Dp = 56.dp,
    val emblem: Dp = 56.dp,
    val emblemHero: Dp = 144.dp,
    /** The smallest a code is shrunk to for a low window. */
    val qrMin: Dp = 128.dp,
    val qrMax: Dp = 320.dp,
    val contentMax: Dp = 560.dp,
    val heroWindow: Dp = 480.dp,
    val tallWindow: Dp = 600.dp,
    /** The narrowest of two columns that keeps words whole at the default font size. */
    val column: Dp = 280.dp,
)

private const val MAX_ICON_SCALE = 1.75f

/** Icons grow with the text beside them, but not so far that they crowd it out. */
fun iconScale(fontScale: Float): Float = fontScale.coerceIn(1f, MAX_ICON_SCALE)

@Composable
@ReadOnlyComposable
fun Dp.scaledWithText(): Dp = this * iconScale(LocalDensity.current.fontScale)
