package dev.personalai.agent.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.personalai.agent.core.data.ThemeMode

private val Indigo = Color(0xFF5B6CFF)
private val IndigoLight = Color(0xFF8B9CFF)
private val Teal = Color(0xFF14B8A6)
private val TealLight = Color(0xFF5EEAD4)
private val Rose = Color(0xFFE5484D)
private val Amber = Color(0xFFF5A524)

private val LightColors = lightColorScheme(
    primary = Indigo,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3E6FF),
    onPrimaryContainer = Color(0xFF14185C),
    secondary = Teal,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCF7F0),
    onSecondaryContainer = Color(0xFF053D37),
    tertiary = Amber,
    error = Rose,
    background = Color(0xFFF7F8FC),
    onBackground = Color(0xFF14162B),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF14162B),
    surfaceVariant = Color(0xFFEEF0F8),
    onSurfaceVariant = Color(0xFF5A5F7A),
    surfaceContainer = Color(0xFFF1F2F9),
    surfaceContainerHigh = Color(0xFFEBEDF6),
    outline = Color(0xFFD5D8E6),
    outlineVariant = Color(0xFFE6E8F1),
)

private val DarkColors = darkColorScheme(
    primary = IndigoLight,
    onPrimary = Color(0xFF0E1350),
    primaryContainer = Color(0xFF2A3190),
    onPrimaryContainer = Color(0xFFE3E6FF),
    secondary = TealLight,
    onSecondary = Color(0xFF003731),
    secondaryContainer = Color(0xFF0D4F48),
    onSecondaryContainer = Color(0xFFCCF7F0),
    tertiary = Color(0xFFFFC96B),
    error = Color(0xFFFF6B70),
    background = Color(0xFF0E1020),
    onBackground = Color(0xFFE7E8F4),
    surface = Color(0xFF15182C),
    onSurface = Color(0xFFE7E8F4),
    surfaceVariant = Color(0xFF1E2238),
    onSurfaceVariant = Color(0xFFA6AAC6),
    surfaceContainer = Color(0xFF1A1D33),
    surfaceContainerHigh = Color(0xFF22263F),
    outline = Color(0xFF353A58),
    outlineVariant = Color(0xFF2A2E48),
)

/** Semantic status colours used by pills and cards, tuned per theme. */
@Immutable
data class StatusColors(
    val ok: Color,
    val warn: Color,
    val danger: Color,
    val info: Color,
    val heroGradient: Brush,
)

private val LightStatus = StatusColors(
    ok = Color(0xFF0F9F8C),
    warn = Color(0xFFC77700),
    danger = Rose,
    info = Indigo,
    heroGradient = Brush.linearGradient(listOf(Color(0xFF5B6CFF), Color(0xFF7C5CFF), Color(0xFF14B8A6))),
)

private val DarkStatus = StatusColors(
    ok = TealLight,
    warn = Color(0xFFFFC96B),
    danger = Color(0xFFFF6B70),
    info = IndigoLight,
    heroGradient = Brush.linearGradient(listOf(Color(0xFF2A3190), Color(0xFF4B2E9E), Color(0xFF0D5F57))),
)

val LocalStatusColors = staticCompositionLocalOf { LightStatus }

private val AppTypography = Typography().let { base ->
    val family = FontFamily.SansSerif
    Typography(
        displaySmall = base.displaySmall.copy(fontFamily = family, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
        headlineMedium = base.headlineMedium.copy(fontFamily = family, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.25).sp),
        headlineSmall = base.headlineSmall.copy(fontFamily = family, fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontFamily = family, fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontFamily = family, fontWeight = FontWeight.SemiBold),
        titleSmall = base.titleSmall.copy(fontFamily = family, fontWeight = FontWeight.Medium),
        bodyLarge = base.bodyLarge.copy(fontFamily = family, lineHeight = 24.sp),
        bodyMedium = base.bodyMedium.copy(fontFamily = family, lineHeight = 20.sp),
        bodySmall = base.bodySmall.copy(fontFamily = family),
        labelLarge = base.labelLarge.copy(fontFamily = family, fontWeight = FontWeight.Medium),
        labelMedium = base.labelMedium.copy(fontFamily = family, fontWeight = FontWeight.Medium),
        labelSmall = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.4.sp),
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun AgentTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colors: ColorScheme = if (dark) DarkColors else LightColors
    androidx.compose.runtime.CompositionLocalProvider(LocalStatusColors provides if (dark) DarkStatus else LightStatus) {
        MaterialTheme(colorScheme = colors, typography = AppTypography, shapes = AppShapes, content = content)
    }
}
