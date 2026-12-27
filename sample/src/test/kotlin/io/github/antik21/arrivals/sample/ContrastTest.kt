package io.github.antik21.arrivals.sample

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.github.antik21.arrivals.sample.designsystem.DarkScheme
import io.github.antik21.arrivals.sample.designsystem.DarkSuccess
import io.github.antik21.arrivals.sample.designsystem.LightScheme
import io.github.antik21.arrivals.sample.designsystem.LightSuccess
import io.github.antik21.arrivals.sample.designsystem.QrBackground
import io.github.antik21.arrivals.sample.designsystem.QrModule
import io.github.antik21.arrivals.sample.designsystem.SuccessColors
import kotlin.test.Test
import kotlin.test.assertTrue

class ContrastTest {
    private val themes = listOf("light" to (LightScheme to LightSuccess), "dark" to (DarkScheme to DarkSuccess))

    @Test
    fun textMeetsFourAndAHalfToOne() {
        themes.forEach { (name, theme) ->
            val (scheme, success) = theme
            scheme.textPairs(success).forEachIndexed { index, (text, background) ->
                assertTrue(contrast(text, background) >= 4.5f, "$name text pair $index: $text on $background")
            }
        }
    }

    @Test
    fun largeTextAndIconsMeetThreeToOne() {
        themes.forEach { (name, theme) ->
            val (scheme, success) = theme
            scheme.graphicPairs(success).forEachIndexed { index, (mark, background) ->
                assertTrue(contrast(mark, background) >= 3f, "$name graphic pair $index: $mark on $background")
            }
        }
        assertTrue(contrast(QrModule, QrBackground) > 20f)
    }

    private fun ColorScheme.surfaces() =
        listOf(
            surface,
            surfaceContainerLowest,
            surfaceContainerLow,
            surfaceContainer,
            surfaceContainerHigh,
            surfaceContainerHighest,
        )

    private fun ColorScheme.textPairs(success: SuccessColors) =
        surfaces().flatMap { paper -> listOf(onSurface, onSurfaceVariant, primary).map { it to paper } } +
            listOf(
                onPrimary to primary,
                onSecondary to secondary,
                onTertiary to tertiary,
                onError to error,
                onPrimaryContainer to primaryContainer,
                onSecondaryContainer to secondaryContainer,
                onTertiaryContainer to tertiaryContainer,
                onErrorContainer to errorContainer,
                success.onSuccessContainer to success.successContainer,
                success.onSuccess to success.success,
                tertiary to background,
                error to surface,
                error to surfaceContainer,
                secondary to surface,
                success.success to surface,
                tertiary to surface,
            )

    /** Emblems, their marks and the borders of text fields. */
    private fun ColorScheme.graphicPairs(success: SuccessColors) =
        listOf(
            primary to primaryContainer,
            secondary to secondaryContainer,
            tertiary to tertiaryContainer,
            success.success to success.successContainer,
            tertiary to surface,
            tertiary to surfaceContainer,
            tertiary to surfaceContainerHigh,
            onSurfaceVariant to surface,
            onSurfaceVariant to surfaceContainerHighest,
            outline to surface,
            outline to surfaceContainerLow,
        )

    private fun contrast(
        a: Color,
        b: Color,
    ): Float {
        val (high, low) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (high + 0.05f) / (low + 0.05f)
    }
}
