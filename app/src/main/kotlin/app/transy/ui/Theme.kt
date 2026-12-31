package app.transy.ui

import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Transy's colours, taken from the green edge of cut glass.
 *
 * On glass, words use [ink] only: [muted] and [accent] are not readable over everything that can scroll beneath it.
 */
data class Palette(
    val dark: Boolean,
    val background: Color,
    val deep: Color,
    val pale: Color,
    val ink: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    /** Used only while recording. */
    val recording: Color,
    val highlight: Color,
    val error: Color,
    val glassTint: Color,
    val glassRim: Color,
)

val LightPalette = Palette(
    dark = false,
    background = Color(0xFFE8EFEC),
    deep = Color(0xFFC9DDD6),
    pale = Color(0xFFF6F9F8),
    ink = Color(0xFF10201C),
    muted = Color(0xFF465852),
    accent = Color(0xFF0B5D53),
    onAccent = Color.White,
    recording = Color(0xFFA8301B),
    highlight = Color(0xFFA9D8CD),
    error = Color(0xFFA1262B),
    glassTint = Color(0xFFF6F9F8).copy(alpha = 0.72f),
    glassRim = Color.White.copy(alpha = 0.85f),
)

val DarkPalette = Palette(
    dark = true,
    background = Color(0xFF0B1412),
    deep = Color(0xFF17332D),
    pale = Color(0xFF101D1A),
    ink = Color(0xFFE6EFEC),
    muted = Color(0xFFA3B5AF),
    accent = Color(0xFF7CCFC0),
    onAccent = Color(0xFF0B1412),
    recording = Color(0xFFFF8A70),
    highlight = Color(0xFF1F5A4F),
    error = Color(0xFFFFB4AB),
    glassTint = Color(0xFF101D1A).copy(alpha = 0.66f),
    glassRim = Color.White.copy(alpha = 0.16f),
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

/** True when Android's "Remove animations" is on. Compose already skips its own animations then. */
val LocalReducedMotion = staticCompositionLocalOf { false }

/** The one curve everything moves on: quick to answer, slow to settle, never a bounce. */
val Settle = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/** Digits of equal width, so running timers do not jitter. */
fun TextStyle.tabular() = copy(fontFeatureSettings = "tnum")

private val type = Typography().run {
    copy(
        displayMedium = displayMedium.copy(fontSize = 56.sp, lineHeight = 60.sp, fontWeight = FontWeight.Light).tabular(),
        headlineSmall = headlineSmall.copy(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Medium),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Medium),
        titleMedium = titleMedium.copy(fontSize = 18.sp, lineHeight = 24.sp),
        bodyLarge = bodyLarge.copy(fontSize = 18.sp, lineHeight = 28.sp, letterSpacing = 0.sp),
        bodyMedium = bodyMedium.copy(fontSize = 15.sp, lineHeight = 21.sp, letterSpacing = 0.sp),
        bodySmall = bodySmall.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
        labelLarge = labelLarge.copy(fontSize = 15.sp, letterSpacing = 0.sp),
        labelMedium = labelMedium.copy(fontSize = 14.sp, letterSpacing = 0.sp),
        labelSmall = labelSmall.copy(fontSize = 14.sp, letterSpacing = 0.sp),
    )
}

private fun Palette.scheme() = if (dark) {
    darkColorScheme(
        primary = accent, onPrimary = onAccent, primaryContainer = highlight, onPrimaryContainer = ink,
        secondaryContainer = deep, onSecondaryContainer = ink,
        background = background, onBackground = ink, surface = background, onSurface = ink, onSurfaceVariant = muted,
        surfaceVariant = deep, surfaceContainerLow = pale, surfaceContainer = pale, surfaceContainerHigh = pale,
        surfaceContainerHighest = deep, outline = muted, outlineVariant = deep, error = error,
    )
} else {
    lightColorScheme(
        primary = accent, onPrimary = onAccent, primaryContainer = highlight, onPrimaryContainer = ink,
        secondaryContainer = deep, onSecondaryContainer = ink,
        background = background, onBackground = ink, surface = background, onSurface = ink, onSurfaceVariant = muted,
        surfaceVariant = deep, surfaceContainerLow = pale, surfaceContainer = pale, surfaceContainerHigh = pale,
        surfaceContainerHighest = deep, outline = muted, outlineVariant = deep, error = error,
    )
}

@Composable
fun TransyTheme(glass: Boolean = true, content: @Composable () -> Unit) {
    val palette = if (isSystemInDarkTheme()) DarkPalette else LightPalette
    val resolver = LocalContext.current.contentResolver
    val reduced = LocalReducedMotion.current ||
        remember { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    CompositionLocalProvider(
        LocalPalette provides palette,
        LocalReducedMotion provides reduced,
        LocalGlassMode provides rememberGlassMode(glass),
    ) {
        MaterialTheme(
            colorScheme = remember(palette) { palette.scheme() },
            shapes = Shapes(extraLarge = RoundedCornerShape(28.dp)),
            typography = type,
            content = content,
        )
    }
}
