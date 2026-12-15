package app.kiln.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kiln.R
import app.kiln.core.settings.Settings
import app.kiln.core.settings.SettingsSnapshot

private data class Accent(val dark: Color, val light: Color)

private val accents = mapOf(
    "ember" to Accent(Color(0xFFE8875A), Color(0xFFB8572C)),
    "teal" to Accent(Color(0xFF4FC3B5), Color(0xFF00796B)),
    "violet" to Accent(Color(0xFFA996F2), Color(0xFF5E4BB5)),
    "slate" to Accent(Color(0xFF9FB3C8), Color(0xFF3E5468)),
)

private fun darkScheme(accent: Color): ColorScheme = darkColorScheme(
    primary = accent,
    onPrimary = Color(0xFF1A1208),
    background = Color(0xFF212121),
    onBackground = Color(0xFFECECEC),
    surface = Color(0xFF171717),          // sidebar
    onSurface = Color(0xFFECECEC),
    surfaceVariant = Color(0xFF2F2F2F),
    onSurfaceVariant = Color(0xFFB4B4B4),
    surfaceContainer = Color(0xFF2B2B2B),  // composer, cards
    surfaceContainerHigh = Color(0xFF353535),
    outline = Color(0xFF4A4A4A),
    outlineVariant = Color(0xFF383838),
    secondaryContainer = Color(0xFF303030), // your message bubble
    onSecondaryContainer = Color(0xFFECECEC),
)

private fun lightScheme(accent: Color): ColorScheme = lightColorScheme(
    primary = accent,
    onPrimary = Color.White,
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF0D0D0D),
    surface = Color(0xFFF9F9F9),           // sidebar
    onSurface = Color(0xFF0D0D0D),
    surfaceVariant = Color(0xFFF0F0F0),
    onSurfaceVariant = Color(0xFF6B6B6B),
    surfaceContainer = Color(0xFFF4F4F4),  // composer, cards
    surfaceContainerHigh = Color(0xFFEAEAEA),
    outline = Color(0xFFD0D0D0),
    outlineVariant = Color(0xFFE5E5E5),
    secondaryContainer = Color(0xFFF0F0F0), // your message bubble
    onSecondaryContainer = Color(0xFF0D0D0D),
)

/** Spacing scale driven by the layout-density setting. */
@Immutable
data class Spacing(val xs: Dp, val sm: Dp, val md: Dp, val lg: Dp, val rowHeight: Dp)

private val Comfortable = Spacing(4.dp, 8.dp, 16.dp, 24.dp, 52.dp)
private val Compact = Spacing(2.dp, 6.dp, 12.dp, 16.dp, 44.dp)

val LocalSpacing = staticCompositionLocalOf { Comfortable }
val LocalReduceMotion = staticCompositionLocalOf { false }

private val Mono = FontFamily.Monospace

/** Inter, bundled, so the app looks the same whatever system font the device uses. */
val InterFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_semibold, FontWeight.Bold),
)

private val StudioTypography = Typography().let { t ->
    fun TextStyle.inter() = copy(fontFamily = InterFamily)
    t.copy(
        displayLarge = t.displayLarge.inter(), displayMedium = t.displayMedium.inter(), displaySmall = t.displaySmall.inter(),
        headlineLarge = t.headlineLarge.inter(), headlineMedium = t.headlineMedium.inter().copy(fontWeight = FontWeight.SemiBold), headlineSmall = t.headlineSmall.inter(),
        titleLarge = t.titleLarge.inter().copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
        titleMedium = t.titleMedium.inter().copy(fontWeight = FontWeight.SemiBold),
        titleSmall = t.titleSmall.inter().copy(fontWeight = FontWeight.Medium),
        // Reading text: 16 sp with generous line height, like ChatGPT and Claude.
        bodyLarge = t.bodyLarge.inter().copy(fontSize = 16.sp, lineHeight = 25.sp),
        bodyMedium = t.bodyMedium.inter().copy(fontSize = 14.sp, lineHeight = 21.sp),
        bodySmall = t.bodySmall.inter(),
        labelLarge = t.labelLarge.inter(), labelMedium = t.labelMedium.inter(),
        labelSmall = t.labelSmall.inter().copy(letterSpacing = 0.4.sp),
    )
}

private val StudioShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(28.dp),
)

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
        MaterialTheme(colorScheme = scheme, typography = StudioTypography, shapes = StudioShapes, content = content)
    }
}
