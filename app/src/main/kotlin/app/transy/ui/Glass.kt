package app.transy.ui

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur

enum class GlassMode { BLUR, SOLID }

/** Blur costs power and, before Android 13, stutters when first drawn. Transcription always comes first. */
fun glassMode(enabled: Boolean, sdk: Int, lowRam: Boolean, powerSave: Boolean): GlassMode =
    if (enabled && sdk >= 33 && !lowRam && !powerSave) GlassMode.BLUR else GlassMode.SOLID

@Composable
fun rememberGlassMode(enabled: Boolean): GlassMode {
    val context = LocalContext.current
    val power = remember { context.getSystemService(PowerManager::class.java) }
    val lowRam = remember { context.getSystemService(ActivityManager::class.java).isLowRamDevice }
    var powerSave by remember { mutableStateOf(power.isPowerSaveMode) }
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                powerSave = power.isPowerSaveMode
            }
        }
        context.registerReceiver(receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
        onDispose { context.unregisterReceiver(receiver) }
    }
    return glassMode(enabled, Build.VERSION.SDK_INT, lowRam, powerSave)
}

val LocalGlassMode = staticCompositionLocalOf { GlassMode.SOLID }

/** What the glass on this page looks through to. Provided by [Page]. */
val LocalGlassSource = staticCompositionLocalOf { HazeState() }

val DockShape = RoundedCornerShape(28.dp)

@Composable
fun Modifier.glass(shape: Shape): Modifier {
    val palette = LocalPalette.current
    val source = LocalGlassSource.current
    val filled = if (LocalGlassMode.current == GlassMode.BLUR) {
        val style = remember(palette) {
            HazeBlurStyle {
                blurRadius(24.dp)
                noiseFactor(0f)
                backgroundColor(palette.background)
                colorEffects(listOf(HazeColorEffect.tint(palette.glassTint)))
            }
        }
        clip(shape).hazeBlur(HazeInput.Sources(source), style)
    } else {
        clip(shape).background(palette.glassTint.compositeOver(palette.pale).copy(alpha = 1f))
    }
    // Light catches the top edge of real glass and fades down the sides.
    return filled.border(1.dp, Brush.verticalGradient(listOf(palette.glassRim, palette.glassRim.copy(alpha = 0.1f))), shape)
}

/** A floating glass panel. Everything on it is written in the main text colour. */
@Composable
fun GlassSurface(modifier: Modifier = Modifier, shape: Shape = DockShape, content: @Composable () -> Unit) {
    Box(modifier.glass(shape)) {
        CompositionLocalProvider(LocalContentColor provides LocalPalette.current.ink, content = content)
    }
}

/** Two still areas of soft light, so the glass has something to show even over an empty page. */
@Composable
fun Modifier.pageLight(): Modifier {
    val palette = LocalPalette.current
    return drawBehind {
        drawRect(palette.background)
        fun light(color: Color, x: Float, y: Float) = drawRect(
            Brush.radialGradient(
                listOf(color, color.copy(alpha = 0f)),
                center = Offset(size.width * x, size.height * y),
                radius = size.width * 1.1f,
            ),
        )
        light(palette.pale, 0.1f, 0f)
        light(palette.deep, 0.95f, 0.95f)
    }
}
