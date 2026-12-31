package app.transy.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import app.transy.R
import app.transy.core.Segment
import app.transy.data.Recording
import app.transy.data.RecordingState
import kotlinx.coroutines.flow.collectLatest

/**
 * Where playback is. The position changes many times a second, so screens read it while drawing or through
 * derived state, never directly while composing.
 */
@Stable
class PlayerUi(positionMs: Long = 0, playing: Boolean = false, speed: Float = 1f) {
    var positionMs by mutableLongStateOf(positionMs)
    var playing by mutableStateOf(playing)
    var speed by mutableFloatStateOf(speed)

    /** The user holds the scrubber; the player must not move it meanwhile. */
    var scrubbing by mutableStateOf(false)

    companion object {
        /** [keepPlaying] is asked when saving: true for a rotation, false when the app may be gone for hours. */
        fun saver(keepPlaying: () -> Boolean) = listSaver<PlayerUi, Any>(
            save = { listOf(it.positionMs, it.playing && keepPlaying(), it.speed) },
            restore = { (position, playing, speed) -> PlayerUi(position as Long, playing as Boolean, speed as Float) },
        )
    }
}

class PlayerActions(
    val toggle: () -> Unit,
    /** Jumps to a time and starts playing. */
    val playFrom: (Long) -> Unit,
    val seekTo: (Long) -> Unit,
    val cycleSpeed: () -> Unit,
)

@Composable
fun TranscriptScreen(
    recording: Recording,
    segments: List<Segment>,
    peaks: List<Float>?,
    progress: Float?,
    player: PlayerUi,
    actions: PlayerActions,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = LocalPalette.current
    var confirmDelete by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf<String?>(null) }
    val playable = recording.state == RecordingState.READY
    val list = rememberLazyListState()
    var following by remember { mutableStateOf(true) }
    val follow: (() -> Unit) -> Unit = { action ->
        following = true
        action()
    }

    LaunchedEffect(list) {
        list.interactionSource.interactions.collect { if (it is DragInteraction.Start) following = false }
    }
    LaunchedEffect(segments) {
        snapshotFlow { if (following && player.playing) segments.indexAt(player.positionMs) else -1 }
            .collectLatest { if (it >= 0) list.bringIntoView(it) }
    }

    Page(
        title = recording.title,
        titleModifier = Modifier.becomesText("title-${recording.id}", 350),
        onBack = onBack,
        scrolled = { list.canScrollBackward },
        actions = {
            IconAction(R.drawable.ic_edit, R.string.rename) { newTitle = recording.title }
            IconAction(R.drawable.ic_delete, R.string.delete) { confirmDelete = true }
        },
        floating = {
            AnimatedVisibility(!following && player.playing, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
                GlassChip(R.string.follow_playback) { following = true }
            }
        },
        dock = when (recording.state) {
            RecordingState.READY -> ({
                PlayerDock(
                    recording.durationMs, peaks, player,
                    toggle = { follow(actions.toggle) },
                    seekTo = { follow { actions.seekTo(it) } },
                    cycleSpeed = actions.cycleSpeed,
                )
            })
            RecordingState.FAILED -> null
            else -> ({ ProgressDock(peaks, progress ?: 0f) })
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().testTag("transcript"),
            state = list,
            contentPadding = padding.around(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(segments, key = { it.id }) { segment ->
                SegmentRow(segment, player, playable) { ms -> follow { actions.playFrom(ms) } }
            }
            // After the text, so the numbering of the segments above stays the list's own.
            if (recording.state == RecordingState.FAILED) {
                item {
                    Text(stringResource(R.string.failed), color = palette.error)
                    PillButton(stringResource(R.string.retry), null, onRetry, Modifier.padding(top = 12.dp))
                }
            }
            if (playable && segments.isEmpty()) item { Text(stringResource(R.string.no_speech), color = palette.muted) }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            text = { Text(stringResource(R.string.delete_question)) },
            confirmButton = {
                TextButton(
                    {
                        confirmDelete = false
                        onDelete()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = palette.error),
                ) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    newTitle?.let { title ->
        AlertDialog(
            onDismissRequest = { newTitle = null },
            text = { TextField(title, { newTitle = it }, singleLine = true) },
            confirmButton = {
                TextButton(
                    {
                        onRename(title.trim())
                        newTitle = null
                    },
                    enabled = title.isNotBlank(),
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton({ newTitle = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** The last segment that has started by [positionMs], or -1. */
private fun List<Segment>.indexAt(positionMs: Long): Int {
    val found = binarySearchBy(positionMs) { it.startMs }
    return if (found >= 0) found else -found - 2
}

/** Scrolls only when the item is not already comfortably visible between the bars. */
private suspend fun LazyListState.bringIntoView(index: Int) {
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    val bottom = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
    if (item != null && item.offset >= 0 && item.offset + item.size <= bottom) return
    animateScrollToItem(index, -bottom / 4)
}

private class SegmentText(val text: AnnotatedString, val words: List<TextRange>)

private fun Segment.toText(playFrom: ((Long) -> Unit)?): SegmentText {
    if (words.isEmpty() || playFrom == null) return SegmentText(AnnotatedString(text), emptyList())
    val ranges = mutableListOf<TextRange>()
    val annotated = buildAnnotatedString {
        words.forEachIndexed { index, word ->
            if (index > 0 && !word.join) append(' ')
            val start = length
            withLink(LinkAnnotation.Clickable("$index", TextLinkStyles()) { playFrom(word.startMs) }) { append(word.text) }
            ranges += TextRange(start, length)
        }
    }
    return SegmentText(annotated, ranges)
}

/** The word being spoken at [positionMs], or -1. Nothing is marked before playback starts. */
private fun Segment.wordAt(positionMs: Long): Int =
    if (positionMs > 0 && positionMs in startMs..<endMs) words.indexOfLast { it.startMs <= positionMs } else -1

/** The timestamp plays the segment; tapping a word plays from that word. The mark glides from word to word. */
@Composable
private fun SegmentRow(segment: Segment, player: PlayerUi, playable: Boolean, playFrom: (Long) -> Unit) {
    val palette = LocalPalette.current
    val content = remember(segment, playable) { segment.toText(playFrom.takeIf { playable }) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var marked by remember { mutableStateOf<TextRange?>(null) }
    val mark = remember { Animatable(Rect.Zero, Rect.VectorConverter) }

    LaunchedEffect(content) {
        snapshotFlow { content.words.getOrNull(segment.wordAt(player.positionMs)) to layout }
            .collectLatest { (word, lines) ->
                val before = marked
                marked = word
                if (word == null || lines == null || word.end > lines.layoutInput.text.length) return@collectLatest
                val target = lines.getBoundingBox(word.start).let {
                    Rect(it.left, it.top, lines.getBoundingBox(word.end - 1).right, it.bottom)
                }
                // Gliding from the end of one line to the start of the next would sweep over other words.
                if (before != null && mark.value.top == target.top) {
                    mark.animateTo(target, tween(120, easing = Settle))
                } else {
                    mark.snapTo(target)
                }
            }
    }

    Column(Modifier.fillMaxWidth()) {
        Text(
            formatTime(segment.startMs),
            Modifier.clickable(enabled = playable) { playFrom(segment.startMs) }.heightIn(min = 32.dp).padding(end = 24.dp),
            color = palette.accent,
            style = MaterialTheme.typography.labelLarge.tabular(),
        )
        Text(
            content.text,
            Modifier.drawBehind {
                val word = marked ?: return@drawBehind
                val lines = layout ?: return@drawBehind
                if (word.end > lines.layoutInput.text.length) return@drawBehind
                if (lines.getLineForOffset(word.start) != lines.getLineForOffset(word.end - 1)) {
                    // A Korean word can be split over two lines.
                    drawPath(lines.getPathForRange(word.start, word.end), palette.highlight)
                } else {
                    val box = mark.value.inflate(2.dp.toPx())
                    drawRoundRect(palette.highlight, box.topLeft, box.size, CornerRadius(6.dp.toPx()))
                }
            },
            onTextLayout = { layout = it },
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun PlayerDock(
    durationMs: Long,
    peaks: List<Float>?,
    player: PlayerUi,
    toggle: () -> Unit,
    seekTo: (Long) -> Unit,
    cycleSpeed: () -> Unit,
) {
    val palette = LocalPalette.current
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp)) {
        WaveformScrubber(peaks, player, durationMs, seekTo)
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlayedTime(player, durationMs, Modifier.weight(1f).padding(end = 12.dp))
            val label = stringResource(if (player.playing) R.string.pause else R.string.play)
            FilledIconButton(toggle, Modifier.size(56.dp).semantics { contentDescription = label }) {
                PlayPauseIcon(player.playing, Modifier.size(28.dp))
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                val speed = stringResource(R.string.speed_value, player.speed.toString().removeSuffix(".0"))
                TextButton(
                    cycleSpeed,
                    Modifier.heightIn(min = 48.dp).semantics { contentDescription = speed },
                    colors = ButtonDefaults.textButtonColors(contentColor = palette.ink),
                ) { Text("${player.speed.toString().removeSuffix(".0")}×") }
            }
        }
    }
}

/** Its own function, so the ticking second recomposes this text and nothing around it. */
@Composable
private fun PlayedTime(player: PlayerUi, durationMs: Long, modifier: Modifier) {
    val played by remember(player) { derivedStateOf { formatTime(player.positionMs) } }
    Text("$played / ${formatTime(durationMs)}", modifier, style = MaterialTheme.typography.labelLarge.tabular())
}

@Composable
private fun ProgressDock(peaks: List<Float>?, progress: Float) {
    Column(Modifier.padding(16.dp)) {
        ProgressWaveform(peaks) { progress }
        Text(
            stringResource(R.string.finalizing, (progress * 100).toInt()),
            Modifier.padding(top = 10.dp),
            style = MaterialTheme.typography.labelLarge.tabular(),
        )
    }
}
