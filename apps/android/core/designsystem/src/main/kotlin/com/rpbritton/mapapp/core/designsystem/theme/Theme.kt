package com.rpbritton.mapapp.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Quiet paper-and-ink UI palette: the map carries the saturated colours, while chrome stays neutral
// with a single warm rust tint for status accents. No dynamic wallpaper colour and no blue accent.
private val InkPrimary = Color(0xFF3D4039)
private val InkContainer = Color(0xFFE3E1D7)
private val Rust = Color(0xFF9A5A2B)
private val RustContainer = Color(0xFFF5DCC8)
private val Stone = Color(0xFF5E6259)
private val StoneContainer = Color(0xFFE4E5DC)
private val Paper = Color(0xFFF7F5EF)
private val Ink = Color(0xFF1A1C17)

private val LightColors = lightColorScheme(
    primary = InkPrimary,
    onPrimary = Color.White,
    primaryContainer = InkContainer,
    onPrimaryContainer = Color(0xFF1F211C),
    secondary = Rust,
    onSecondary = Color.White,
    secondaryContainer = RustContainer,
    onSecondaryContainer = Color(0xFF3A1A00),
    tertiary = Stone,
    onTertiary = Color.White,
    tertiaryContainer = StoneContainer,
    onTertiaryContainer = Color(0xFF1F211C),
    background = Paper,
    onBackground = Ink,
    surface = Paper,
    onSurface = Ink,
    surfaceVariant = Color(0xFFE6E3D9),
    onSurfaceVariant = Color(0xFF48473E),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF2F0E8),
    surfaceContainer = Color(0xFFEEECE3),
    surfaceContainerHigh = Color(0xFFE8E5DC),
    surfaceContainerHighest = Color(0xFFE2DFD6),
    outline = Color(0xFF78776C),
    outlineVariant = Color(0xFFC9C7BB),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFC9C8BC),
    onPrimary = Color(0xFF2C2F29),
    primaryContainer = Color(0xFF34372F),
    onPrimaryContainer = Color(0xFFE3E1D7),
    secondary = Color(0xFFE8B98E),
    onSecondary = Color(0xFF4B2500),
    secondaryContainer = Color(0xFF5B3A1E),
    onSecondaryContainer = Color(0xFFFFDFC4),
    tertiary = Color(0xFFC9C8BC),
    onTertiary = Color(0xFF2C2F29),
    tertiaryContainer = Color(0xFF3A3D36),
    onTertiaryContainer = Color(0xFFE4E5DC),
    background = Color(0xFF111410),
    onBackground = Color(0xFFE3E3DA),
    surface = Color(0xFF111410),
    onSurface = Color(0xFFE3E3DA),
    surfaceVariant = Color(0xFF47483F),
    onSurfaceVariant = Color(0xFFC8C7BA),
    surfaceContainerLowest = Color(0xFF0C0F0B),
    surfaceContainerLow = Color(0xFF191D17),
    surfaceContainer = Color(0xFF1D211B),
    surfaceContainerHigh = Color(0xFF272B25),
    surfaceContainerHighest = Color(0xFF32362F),
    outline = Color(0xFF929286),
    outlineVariant = Color(0xFF47483F),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(34.dp),
)

private val AppTypography = Typography().let { base ->
    base.copy(
        displaySmall = base.displaySmall.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp),
        headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp, fontSize = 34.sp),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        labelMedium = base.labelMedium.copy(fontWeight = FontWeight.Medium),
    )
}

@Composable
fun MapAppTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        shapes = AppShapes,
        typography = AppTypography,
        content = content,
    )
}

/** Shared text style for small overline labels. */
val OverlineStyle: TextStyle
    @Composable get() = MaterialTheme.typography.labelMedium.copy(
        letterSpacing = 0.6.sp,
        fontWeight = FontWeight.SemiBold,
    )
