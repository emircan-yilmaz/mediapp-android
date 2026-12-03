package app.mediapp.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Every role is set, otherwise the missing ones fall back to Material's default purple.
// secondary and tertiary are neutral on purpose: the only color is the primary family.

// Dose states. Each is always shown with an icon and a label too, never color alone.
val DoseTaken = Color(0xFF2E7A4D)
val DoseTakenDark = Color(0xFF82D9A8)
val DoseUnmarked = Color(0xFF8F5D00)
val DoseUnmarkedDark = Color(0xFFF0B860)

val LightColors = lightColorScheme(
    primary = Color(0xFFA8425A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF6DCE1),
    onPrimaryContainer = Color(0xFF5C1D2C),
    inversePrimary = Color(0xFFF2A9B8),
    secondary = Color(0xFF6B5D52),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEDE4D6),
    onSecondaryContainer = Color(0xFF2B231D),
    tertiary = Color(0xFF6B5D52),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFEDE4D6),
    onTertiaryContainer = Color(0xFF2B231D),
    background = Color(0xFFF5EFE6),
    onBackground = Color(0xFF2B231D),
    surface = Color(0xFFF5EFE6),
    onSurface = Color(0xFF2B231D),
    surfaceVariant = Color(0xFFEDE4D6),
    onSurfaceVariant = Color(0xFF5E5247),
    surfaceTint = Color(0xFFA8425A),
    surfaceBright = Color(0xFFFFFBF5),
    surfaceDim = Color(0xFFE3D9CB),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFBF5),
    surfaceContainer = Color(0xFFF8F2EA),
    surfaceContainerHigh = Color(0xFFEDE4D6),
    surfaceContainerHighest = Color(0xFFE6DCCC),
    inverseSurface = Color(0xFF3A312A),
    inverseOnSurface = Color(0xFFF5EFE6),
    outline = Color(0xFF857A6E),
    outlineVariant = Color(0xFFE0D5C6),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    scrim = Color(0xFF000000),
)

val DarkColors = darkColorScheme(
    primary = Color(0xFFF2A9B8),
    onPrimary = Color(0xFF4A1424),
    primaryContainer = Color(0xFF4A2A31),
    onPrimaryContainer = Color(0xFFFAD9E0),
    inversePrimary = Color(0xFFA8425A),
    secondary = Color(0xFFCDBFB2),
    onSecondary = Color(0xFF3A3029),
    secondaryContainer = Color(0xFF2F2925),
    onSecondaryContainer = Color(0xFFF2EAE1),
    tertiary = Color(0xFFCDBFB2),
    onTertiary = Color(0xFF3A3029),
    tertiaryContainer = Color(0xFF2F2925),
    onTertiaryContainer = Color(0xFFF2EAE1),
    background = Color(0xFF1A1614),
    onBackground = Color(0xFFF2EAE1),
    surface = Color(0xFF1A1614),
    onSurface = Color(0xFFF2EAE1),
    surfaceVariant = Color(0xFF2F2925),
    onSurfaceVariant = Color(0xFFBCB0A4),
    surfaceTint = Color(0xFFF2A9B8),
    surfaceBright = Color(0xFF3F3833),
    surfaceDim = Color(0xFF1A1614),
    surfaceContainerLowest = Color(0xFF141110),
    surfaceContainerLow = Color(0xFF241F1B),
    surfaceContainer = Color(0xFF29231F),
    surfaceContainerHigh = Color(0xFF2F2925),
    surfaceContainerHighest = Color(0xFF3A332E),
    inverseSurface = Color(0xFFF2EAE1),
    inverseOnSurface = Color(0xFF2B231D),
    outline = Color(0xFF8F847A),
    outlineVariant = Color(0xFF3D3530),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    scrim = Color(0xFF000000),
)
