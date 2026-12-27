@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.antik21.arrivals.sample.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

/** Rounder than the Material default: large soft cards are part of the look. */
private val ArrivalsShapes =
    Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(20.dp),
        large = RoundedCornerShape(28.dp),
        extraLarge = RoundedCornerShape(36.dp),
    )

private val LocalSuccess = staticCompositionLocalOf { LightSuccess }
private val LocalTypography = staticCompositionLocalOf { ArrivalsTypography() }
private val LocalSpacing = staticCompositionLocalOf { Spacing() }
private val LocalSizes = staticCompositionLocalOf { Sizes() }

object Arrivals {
    val success: SuccessColors
        @Composable @ReadOnlyComposable
        get() = LocalSuccess.current
    val type: ArrivalsTypography
        @Composable @ReadOnlyComposable
        get() = LocalTypography.current
    val spacing: Spacing
        @Composable @ReadOnlyComposable
        get() = LocalSpacing.current
    val sizes: Sizes
        @Composable @ReadOnlyComposable
        get() = LocalSizes.current
}

@Composable
fun ArrivalsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalSuccess provides if (darkTheme) DarkSuccess else LightSuccess) {
        MaterialExpressiveTheme(
            colorScheme = if (darkTheme) DarkScheme else LightScheme,
            motionScheme = MotionScheme.expressive(),
            shapes = ArrivalsShapes,
            typography = ArrivalsMaterialTypography,
            content = content,
        )
    }
}
