package app.transy.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.transy.record.Recorder
import kotlinx.coroutines.flow.collectLatest

/** One bar of a waveform, centred on the middle line. Silence is a dot. */
internal fun DrawScope.bar(x: Float, width: Float, height: Float, color: Color) {
    val tall = (size.height * height).coerceIn(width, size.height)
    drawRoundRect(color, Offset(x, (size.height - tall) / 2), Size(width, tall), CornerRadius(width / 2))
}

/**
 * The speaker's voice over the last few seconds, moving left as they talk. [levels] is read while drawing, so
 * new sound redraws this and nothing else.
 */
@Composable
fun LiveWaveform(levels: () -> List<Float>, paused: Boolean, stopping: Boolean, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    // Its own layer, so the glass behind is not drawn again with every bar.
    val frame = modifier.fillMaxWidth().height(48.dp).graphicsLayer {}
    if (LocalReducedMotion.current) {
        Canvas(frame.testTag("level bar")) {
            val height = 8.dp.toPx()
            val top = (size.height - height) / 2
            val now = if (paused || stopping) 0f else levels().lastOrNull() ?: 0f
            drawRoundRect(palette.ink.copy(alpha = 0.16f), Offset(0f, top), Size(size.width, height), CornerRadius(height))
            drawRoundRect(palette.recording, Offset(0f, top), Size(size.width * now, height), CornerRadius(height))
        }
        return
    }

    var shown by remember { mutableStateOf(levels()) }
    val slide = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        snapshotFlow(levels).collectLatest {
            shown = it
            slide.snapTo(0f)
            slide.animateTo(1f, tween(100, easing = LinearEasing))
        }
    }
    val lift by animateFloatAsState(
        when {
            stopping -> 0f
            paused -> 0.2f
            else -> 1f
        },
        tween(if (stopping) 450 else 250, easing = Settle),
        label = "waveform lift",
    )
    Canvas(frame.clipToBounds().testTag("waveform")) {
        val step = size.width / (Recorder.LEVELS - 1)
        val width = step * 0.5f
        val color = if (paused) palette.ink.copy(alpha = 0.6f) else palette.recording
        for (age in 0 until Recorder.LEVELS) {
            val level = shown.getOrElse(shown.size - 1 - age) { 0f }
            // The newest bar enters at the right edge as the others move over.
            val x = size.width - step * (age + slide.value)
            bar(x, width, level * lift, color)
        }
    }
}
