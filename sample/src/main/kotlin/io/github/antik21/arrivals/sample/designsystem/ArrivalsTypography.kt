package io.github.antik21.arrivals.sample.designsystem

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private const val TABULAR = "tnum"

private fun TextStyle.figures() = copy(fontFeatureSettings = TABULAR)

private fun TextStyle.heavy(
    weight: FontWeight = FontWeight.Bold,
    tracking: Float = 0f,
) = copy(fontWeight = weight, letterSpacing = tracking.sp, fontFeatureSettings = TABULAR)

/**
 * The whole Material scale on the system face. The character comes from weight: headlines and figures are
 * heavy and tight, running text stays plain, and every digit is tabular.
 */
val ArrivalsMaterialTypography: Typography =
    Typography().run {
        copy(
            displayLarge = displayLarge.figures(),
            displayMedium = displayMedium.figures(),
            displaySmall = displaySmall.figures(),
            headlineLarge = headlineLarge.figures(),
            headlineMedium = headlineMedium.figures(),
            headlineSmall = headlineSmall.figures(),
            titleLarge = titleLarge.figures(),
            titleMedium = titleMedium.figures(),
            titleSmall = titleSmall.figures(),
            bodyLarge = bodyLarge.figures(),
            bodyMedium = bodyMedium.figures(),
            bodySmall = bodySmall.figures(),
            labelLarge = labelLarge.figures(),
            labelMedium = labelMedium.figures(),
            labelSmall = labelSmall.figures(),
            displayLargeEmphasized =
                displayLarge
                    .heavy(FontWeight.ExtraBold, -1.5f)
                    .copy(fontSize = 56.sp, lineHeight = 64.sp),
            displayMediumEmphasized = displayMedium.heavy(FontWeight.ExtraBold, -1f),
            displaySmallEmphasized = displaySmall.heavy(FontWeight.ExtraBold, -0.5f),
            headlineLargeEmphasized = headlineLarge.heavy(tracking = -0.5f),
            headlineMediumEmphasized = headlineMedium.heavy(tracking = -0.25f),
            headlineSmallEmphasized = headlineSmall.heavy(),
            titleLargeEmphasized = titleLarge.heavy(),
            titleMediumEmphasized = titleMedium.heavy(),
            titleSmallEmphasized = titleSmall.heavy(),
            bodyLargeEmphasized = bodyLarge.heavy(FontWeight.SemiBold),
            bodyMediumEmphasized = bodyMedium.heavy(FontWeight.SemiBold),
            bodySmallEmphasized = bodySmall.heavy(FontWeight.SemiBold),
            labelLargeEmphasized = labelLarge.heavy(),
            labelMediumEmphasized = labelMedium.heavy(),
            labelSmallEmphasized = labelSmall.heavy(),
        )
    }

/** The styles components ask for by purpose. */
@Immutable
data class ArrivalsTypography(
    val amountLarge: TextStyle = ArrivalsMaterialTypography.displayLargeEmphasized,
    val amount: TextStyle = ArrivalsMaterialTypography.headlineSmallEmphasized,
    val status: TextStyle = ArrivalsMaterialTypography.headlineSmallEmphasized,
    val statusHero: TextStyle = ArrivalsMaterialTypography.headlineMediumEmphasized,
    val title: TextStyle = ArrivalsMaterialTypography.titleLargeEmphasized,
    val body: TextStyle = ArrivalsMaterialTypography.bodyLarge,
    val label: TextStyle = ArrivalsMaterialTypography.labelLargeEmphasized,
    val caption: TextStyle = ArrivalsMaterialTypography.bodySmall,
    val address: TextStyle =
        ArrivalsMaterialTypography.titleMedium.copy(fontFamily = FontFamily.Monospace),
    val bodyDense: TextStyle = ArrivalsMaterialTypography.bodyMedium,
    val mono: TextStyle = ArrivalsMaterialTypography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
)
