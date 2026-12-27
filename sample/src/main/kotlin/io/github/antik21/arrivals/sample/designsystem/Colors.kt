package io.github.antik21.arrivals.sample.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Harbour teal for the brand, slate for supporting actions, lamp amber for whatever still needs attention,
 * on cool mist surfaces. Fixed on every device: status colours must not follow the wallpaper.
 */
val LightScheme: ColorScheme =
    lightColorScheme(
        primary = Color(0xFF00687A),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFA9EDFF),
        onPrimaryContainer = Color(0xFF001F26),
        inversePrimary = Color(0xFF54D6F3),
        secondary = Color(0xFF45607A),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFCFE5FF),
        onSecondaryContainer = Color(0xFF001D33),
        tertiary = Color(0xFF855000),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFFDCBB),
        onTertiaryContainer = Color(0xFF2C1600),
        background = Color(0xFFF4FAFC),
        onBackground = Color(0xFF161D1F),
        surface = Color(0xFFF4FAFC),
        onSurface = Color(0xFF161D1F),
        surfaceVariant = Color(0xFFDBE4E7),
        onSurfaceVariant = Color(0xFF3F484B),
        surfaceTint = Color(0xFF00687A),
        inverseSurface = Color(0xFF2B3133),
        inverseOnSurface = Color(0xFFECF2F4),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        outline = Color(0xFF6A7477),
        outlineVariant = Color(0xFFBFC8CB),
        scrim = Color(0xFF000000),
        surfaceBright = Color(0xFFF4FAFC),
        surfaceDim = Color(0xFFD5DBDD),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFEEF5F7),
        surfaceContainer = Color(0xFFE8EFF1),
        surfaceContainerHigh = Color(0xFFE3E9EB),
        surfaceContainerHighest = Color(0xFFDDE4E6),
    )

val DarkScheme: ColorScheme =
    darkColorScheme(
        primary = Color(0xFF5CD5F2),
        onPrimary = Color(0xFF00363F),
        primaryContainer = Color(0xFF004E5C),
        onPrimaryContainer = Color(0xFFA9EDFF),
        inversePrimary = Color(0xFF00687A),
        secondary = Color(0xFFADCAE7),
        onSecondary = Color(0xFF15334A),
        secondaryContainer = Color(0xFF2D4961),
        onSecondaryContainer = Color(0xFFCFE5FF),
        tertiary = Color(0xFFFFB86C),
        onTertiary = Color(0xFF4A2800),
        tertiaryContainer = Color(0xFF693C00),
        onTertiaryContainer = Color(0xFFFFDCBB),
        background = Color(0xFF0E1416),
        onBackground = Color(0xFFDDE4E6),
        surface = Color(0xFF0E1416),
        onSurface = Color(0xFFDDE4E6),
        surfaceVariant = Color(0xFF3F484B),
        onSurfaceVariant = Color(0xFFBFC8CB),
        surfaceTint = Color(0xFF5CD5F2),
        inverseSurface = Color(0xFFDDE4E6),
        inverseOnSurface = Color(0xFF2B3133),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        outline = Color(0xFF899295),
        outlineVariant = Color(0xFF3F484B),
        scrim = Color(0xFF000000),
        surfaceBright = Color(0xFF343A3C),
        surfaceDim = Color(0xFF0E1416),
        surfaceContainerLowest = Color(0xFF090F11),
        surfaceContainerLow = Color(0xFF161D1F),
        surfaceContainer = Color(0xFF1A2123),
        surfaceContainerHigh = Color(0xFF252B2D),
        surfaceContainerHighest = Color(0xFF2F3638),
    )

/** The role Material lacks: money that has finally arrived. */
@Immutable
data class SuccessColors(
    val success: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val onSuccess: Color,
)

val LightSuccess =
    SuccessColors(Color(0xFF136C36), Color(0xFF9EF6B0), Color(0xFF00210B), Color(0xFFFFFFFF))
val DarkSuccess =
    SuccessColors(Color(0xFF83DA96), Color(0xFF005226), Color(0xFF9EF6B0), Color(0xFF003918))

/** A QR code stays dark on light in both themes, or scanners may refuse it. */
val QrBackground = Color(0xFFFFFFFF)
val QrModule = Color(0xFF000000)
