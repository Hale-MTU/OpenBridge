package tech.mmarca.openvitals.bridge.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// The colours of OpenVitals and OpenWatch (their ui/theme/Theme.kt). The apps share no code, so a
// colour changed there has to be changed here too.

internal val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF82D2F2),
    onPrimary = Color(0xFF003547),
    primaryContainer = Color(0xFF004E66),
    onPrimaryContainer = Color(0xFFBDEAFF),
    secondary = Color(0xFFC6C7D0),
    onSecondary = Color(0xFF30313A),
    secondaryContainer = Color(0xFF474852),
    onSecondaryContainer = Color(0xFFE2E1EC),
    tertiary = Color(0xFF80D7BE),
    onTertiary = Color(0xFF00382B),
    tertiaryContainer = Color(0xFF00513F),
    onTertiaryContainer = Color(0xFF9CF3D9),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF93000A),
    onError = Color(0xFF690005),
    onErrorContainer = Color(0xFFFFDAD6),
    // background == surface, as M3 prescribes; a darker value made every card float.
    background = Color(0xFF1A1C1E),
    onBackground = Color(0xFFE0E3E6),
    surface = Color(0xFF1A1C1E),
    onSurface = Color(0xFFE0E3E6),
    surfaceVariant = Color(0xFF40484D),
    onSurfaceVariant = Color(0xFFC0C8CE),
    outline = Color(0xFF8A9298),
    outlineVariant = Color(0xFF40484D),
    surfaceContainerLowest = Color(0xFF0B0F11),
    surfaceContainerLow = Color(0xFF15191B),
    surfaceContainer = Color(0xFF2B2D30),
    surfaceContainerHigh = Color(0xFF303437),
    surfaceContainerHighest = Color(0xFF3B3F42),
    surfaceBright = Color(0xFF404447),
    surfaceDim = Color(0xFF1A1C1E),
    inverseSurface = Color(0xFFE0E3E6),
    inverseOnSurface = Color(0xFF1A1C1E),
    // A step darker than the light primary, which is 4.49:1 on this inverse surface.
    inversePrimary = Color(0xFF00698A),
)

internal val LightColorScheme = lightColorScheme(
    primary = Color(0xFF006E8F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC3E8FF),
    onPrimaryContainer = Color(0xFF001F2A),
    secondary = Color(0xFF5E5F68),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2E1EC),
    onSecondaryContainer = Color(0xFF1B1B23),
    tertiary = Color(0xFF2F6F4F),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFF9CF3D9),
    onTertiaryContainer = Color(0xFF002117),
    error = Color(0xFFBA1A1A),
    errorContainer = Color(0xFFFFDAD6),
    onError = Color.White,
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFCFCFF),
    onBackground = Color(0xFF1A1C1E),
    surface = Color(0xFFFCFCFF),
    onSurface = Color(0xFF1A1C1E),
    surfaceVariant = Color(0xFFDCE3E9),
    onSurfaceVariant = Color(0xFF40484D),
    outline = Color(0xFF70787E),
    outlineVariant = Color(0xFFC0C8CE),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF4F6F8),
    surfaceContainer = Color(0xFFEFF1F4),
    surfaceContainerHigh = Color(0xFFE9ECEF),
    surfaceContainerHighest = Color(0xFFE3E6E9),
    surfaceBright = Color(0xFFFCFCFF),
    surfaceDim = Color(0xFFD9DDE1),
    inverseSurface = Color(0xFF1A1C1E),
    inverseOnSurface = Color(0xFFFCFCFF),
    inversePrimary = Color(0xFF82D2F2),
)

/** Light or dark as the phone is, which is also what the status bar's icons go by. */
@Composable
fun OpenBridgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColorScheme else LightColorScheme,
        typography = AppTypography,
        content = content,
    )
}
