package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val KnoxVaultDarkColorScheme = darkColorScheme(
    primary = CobaltPrimary,
    onPrimary = Color.White,
    primaryContainer = CobaltContainer,
    onPrimaryContainer = CobaltBright,
    secondary = StatusInfoBlue,
    onSecondary = ObsidianBlack,
    secondaryContainer = StatusInfoBg,
    onSecondaryContainer = StatusInfoBlue,
    tertiary = StatusActiveEmerald,
    onTertiary = ObsidianBlack,
    tertiaryContainer = StatusActiveBg,
    onTertiaryContainer = StatusActiveEmerald,
    background = ObsidianBlack,
    onBackground = IceWhite,
    surface = CharcoalSurface,
    onSurface = IceWhite,
    surfaceVariant = CharcoalContainer,
    onSurfaceVariant = SteelText,
    surfaceContainerLowest = ObsidianBlack,
    surfaceContainerLow = DeepSlate,
    surfaceContainer = CharcoalSurface,
    surfaceContainerHigh = CharcoalContainer,
    surfaceContainerHighest = CharcoalElevated,
    outline = HairlineBorder,
    outlineVariant = CharcoalElevated,
    error = StatusErrorCrimson,
    onError = Color.White,
    errorContainer = StatusErrorBg,
    onErrorContainer = StatusErrorCrimson
)

private val KnoxVaultLightColorScheme = lightColorScheme(
    primary = CobaltDeep,
    onPrimary = Color.White,
    primaryContainer = CobaltLightContainer,
    onPrimaryContainer = CobaltDeep,
    secondary = StatusInfoDarkText,
    onSecondary = Color.White,
    secondaryContainer = StatusInfoLightBg,
    onSecondaryContainer = StatusInfoDarkText,
    tertiary = StatusActiveEmeraldDarkText,
    onTertiary = Color.White,
    tertiaryContainer = StatusActiveLightBg,
    onTertiaryContainer = StatusActiveEmeraldDarkText,
    background = OneUiLightBackground,
    onBackground = InkDark,
    surface = OneUiLightSurface,
    onSurface = InkDark,
    surfaceVariant = OneUiLightContainer,
    onSurfaceVariant = LightSecondaryText,
    surfaceContainerLowest = OneUiLightSurface,
    surfaceContainerLow = OneUiLightNavBar,
    surfaceContainer = OneUiLightSurface,
    surfaceContainerHigh = OneUiLightContainer,
    surfaceContainerHighest = OneUiLightElevated,
    outline = OneUiLightDivider,
    outlineVariant = OneUiLightElevated,
    error = StatusErrorDarkText,
    onError = Color.White,
    errorContainer = StatusErrorLightBg,
    onErrorContainer = StatusErrorDarkText
)

val KnoxVaultShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun KnoxVaultTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) KnoxVaultDarkColorScheme else KnoxVaultLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = KnoxVaultTypography,
        shapes = KnoxVaultShapes,
        content = content
    )
}
