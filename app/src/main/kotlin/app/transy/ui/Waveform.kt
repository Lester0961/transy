package app.transy.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.transy.R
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

private const val BARS = 80

/** The whole recording, played or processed up to [filled] (0 to 1), which is read while drawing. */
@Composable
private fun WaveformBars(peaks: List<Float>?, filled: () -> Float, playhead: Boolean, modifier: Modifier) {
    val palette = LocalPalette.current
    val bars = remember(peaks) { peaks?.chunked((peaks.size / BARS).coerceAtLeast(1)) { it.max() } }
    // The bars rise to their real heights when the recording's shape is known.
    val rise by animateFloatAsState(if (bars == null) 0f else 1f, tween(450, easing = Settle), label = "waveform rise")
    Canvas(modifier.fillMaxWidth().height(48.dp).graphicsLayer {}) {
        val at = filled().coerceIn(0f, 1f)
        val rest = palette.ink.copy(alpha = 0.5f)
        if (bars == null) {
            val height = 6.dp.toPx()
            val top = (size.height - height) / 2
            drawRoundRect(palette.ink.copy(alpha = 0.25f), Offset(0f, top), Size(size.width, height), CornerRadius(height))
            drawRoundRect(palette.accent, Offset(0f, top), Size(size.width * at, height), CornerRadius(height))
        } else {
            val step = size.width / bars.size
            bars.forEachIndexed { index, height ->
                val done = (at * bars.size - index).coerceIn(0f, 1f)
                bar(index * step + step * 0.22f, step * 0.56f, height * rise, lerp(rest, palette.accent, done))
            }
        }
        if (playhead) {
            val width = 3.dp.toPx()
            val x = (size.width * at).coerceIn(width / 2, size.width - width / 2)
            drawRoundRect(palette.ink, Offset(x - width / 2, 0f), Size(width, size.height), CornerRadius(width))
        }
    }
}

@Composable
fun ProgressWaveform(peaks: List<Float>?, progress: () -> Float) =
    WaveformBars(peaks, progress, playhead = false, Modifier.testTag("progress waveform"))

/** Tap or drag to move through the recording. TalkBack moves in steps of about ten seconds. */
@Composable
fun WaveformScrubber(peaks: List<Float>?, player: PlayerUi, durationMs: Long, seekTo: (Long) -> Unit) {
    val duration = durationMs.coerceAtLeast(1)
    val seek by rememberUpdatedState(seekTo)
    val label = stringResource(R.string.position)
    WaveformBars(
        peaks,
        filled = { player.positionMs.toFloat() / duration },
        playhead = true,
        Modifier
            .testTag("scrubber")
            .semantics {
                contentDescription = label
                stateDescription = formatTime(player.positionMs)
                progressBarRangeInfo = ProgressBarRangeInfo(
                    player.positionMs.toFloat().coerceIn(0f, duration.toFloat()),
                    0f..duration.toFloat(),
                    steps = (duration / 10_000 - 1).toInt().coerceAtLeast(0),
                )
                setProgress { target ->
                    seek(target.toLong().coerceIn(0, duration))
                    true
                }
            }
            .focusable()
            .pointerInput(duration) {
                fun timeAt(x: Float) = (x / size.width * duration).toLong().coerceIn(0, duration)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var x = down.position.x
                    player.scrubbing = true
                    try {
                        player.positionMs = timeAt(x)
                        val released = horizontalDrag(down.id) { change ->
                            x = change.position.x
                            player.positionMs = timeAt(x)
                            change.consume()
                        }
                        // The player itself moves once, when the finger lifts.
                        if (released) seek(timeAt(x))
                    } finally {
                        player.scrubbing = false
                    }
                }
            },
    )
}
