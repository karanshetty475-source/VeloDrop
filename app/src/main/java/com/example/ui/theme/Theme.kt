package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.data.ThemeMode

private val LightColorScheme = lightColorScheme(
    primary = CrimsonBurgundy,
    onPrimary = WarmIvoryCream,
    primaryContainer = CrimsonSoftContainer,
    onPrimaryContainer = CrimsonBurgundy,
    secondary = CrimsonDeep,
    onSecondary = WarmIvoryCream,
    secondaryContainer = CrimsonSubtleTint,
    onSecondaryContainer = CrimsonInk,
    tertiary = CrimsonBurgundy,
    onTertiary = WarmIvoryCream,
    background = WarmIvoryCream,
    onBackground = CrimsonInk,
    surface = WarmIvoryCream,
    onSurface = CrimsonInk,
    surfaceVariant = CrimsonSoftContainer,
    onSurfaceVariant = CrimsonMuted,
    surfaceContainerLowest = WarmIvoryCream,
    surfaceContainerLow = WarmIvoryCream,
    surfaceContainer = CrimsonSoftContainer,
    surfaceContainerHigh = CrimsonSoftContainer,
    outline = CrimsonOutline,
    outlineVariant = CrimsonSubtleTint,
    error = StatusError,
    onError = WarmIvoryCream,
)

private val DarkColorScheme = darkColorScheme(
    primary = WarmIvoryCream,
    onPrimary = CrimsonBurgundy,
    primaryContainer = CrimsonBurgundy,
    onPrimaryContainer = WarmIvoryCream,
    secondary = DarkIvoryMuted,
    onSecondary = DarkOxbloodBackground,
    secondaryContainer = DarkOxbloodSurfaceHigh,
    onSecondaryContainer = WarmIvoryCream,
    tertiary = WarmIvoryCream,
    onTertiary = CrimsonBurgundy,
    background = DarkOxbloodBackground,
    onBackground = WarmIvoryCream,
    surface = DarkOxbloodSurface,
    onSurface = WarmIvoryCream,
    surfaceVariant = DarkOxbloodSurfaceHigh,
    onSurfaceVariant = DarkIvoryMuted,
    surfaceContainerLowest = DarkOxbloodBackground,
    surfaceContainerLow = DarkOxbloodSurface,
    surfaceContainer = DarkOxbloodSurfaceHigh,
    surfaceContainerHigh = DarkOxbloodSurfaceHigh,
    outline = DarkIvoryOutline,
    outlineVariant = DarkIvoryOutline,
    error = StatusErrorLight,
    onError = DarkOxbloodBackground,
)

val AlterSendShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun AlterSendTheme(
    themeMode: ThemeMode = ThemeMode.LIGHT,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AlterSendTypography,
        shapes = AlterSendShapes,
        content = content,
    )
}
