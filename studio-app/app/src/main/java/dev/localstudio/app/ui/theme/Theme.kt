package dev.localstudio.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.localstudio.core.settings.Settings
import dev.localstudio.core.settings.SettingsSnapshot

private data class Accent(val dark: Color, val light: Color)

private val accents = mapOf(
    "ember" to Accent(Color(0xFFE8875A), Color(0xFFB8572C)),
    "teal" to Accent(Color(0xFF4FC3B5), Color(0xFF00796B)),
    "violet" to Accent(Color(0xFFA996F2), Color(0xFF5E4BB5)),
    "slate" to Accent(Color(0xFF9FB3C8), Color(0xFF3E5468)),
)

private fun darkScheme(accent: Color): ColorScheme = darkColorScheme(
    primary = accent,
    onPrimary = Color(0xFF121315),
    background = Color(0xFF121315),
    onBackground = Color(0xFFE6E6E6),
    surface = Color(0xFF17181B),
    onSurface = Color(0xFFE6E6E6),
    surfaceVariant = Color(0xFF1F2024),
    onSurfaceVariant = Color(0xFFA4A6AD),
    surfaceContainer = Color(0xFF1B1C1F),
    surfaceContainerHigh = Color(0xFF222327),
    outline = Color(0xFF3A3C42),
    outlineVariant = Color(0xFF2A2B30),
    secondaryContainer = accent.copy(alpha = 0.18f),
    onSecondaryContainer = Color(0xFFF2F2F2),
)

private fun lightScheme(accent: Color): ColorScheme = lightColorScheme(
    primary = accent,
    onPrimary = Color.White,
    background = Color(0xFFFAFAF8),
    onBackground = Color(0xFF1B1B1D),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1B1B1D),
    surfaceVariant = Color(0xFFF1F1EE),
    onSurfaceVariant = Color(0xFF5A5C63),
    surfaceContainer = Color(0xFFF5F5F2),
    surfaceContainerHigh = Color(0xFFEDEDEA),
    outline = Color(0xFFD3D3CF),
    outlineVariant = Color(0xFFE4E4E0),
    secondaryContainer = accent.copy(alpha = 0.14f),
    onSecondaryContainer = Color(0xFF1B1B1D),
)

/** Spacing scale driven by the layout-density setting. */
@Immutable
data class Spacing(val xs: Dp, val sm: Dp, val md: Dp, val lg: Dp, val rowHeight: Dp)

private val Comfortable = Spacing(4.dp, 8.dp, 16.dp, 24.dp, 52.dp)
private val Compact = Spacing(2.dp, 6.dp, 12.dp, 16.dp, 44.dp)

val LocalSpacing = staticCompositionLocalOf { Comfortable }
val LocalReduceMotion = staticCompositionLocalOf { false }

private val Mono = FontFamily.Monospace

private val StudioTypography = Typography().let { t ->
    t.copy(
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = t.labelSmall.copy(letterSpacing = 0.6.sp),
    )
}

val MonoStyle = TextStyle(fontFamily = Mono, fontSize = 13.sp)

@Composable
fun StudioTheme(settings: SettingsSnapshot, content: @Composable () -> Unit) {
    val dark = when (settings[Settings.theme]) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val accent = accents[settings[Settings.accent]] ?: accents.getValue("ember")
    val scheme = if (dark) darkScheme(accent.dark) else lightScheme(accent.light)
    val spacing = if (settings[Settings.density] == "compact") Compact else Comfortable
    val base = LocalDensity.current
    val scaled = Density(base.density, base.fontScale * settings[Settings.textScale] / 100f)

    CompositionLocalProvider(
        LocalDensity provides scaled,
        LocalSpacing provides spacing,
        LocalReduceMotion provides settings[Settings.reduceMotion],
    ) {
        MaterialTheme(colorScheme = scheme, typography = StudioTypography, content = content)
    }
}
