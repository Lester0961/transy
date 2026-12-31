package app.transy.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import app.transy.R
import app.transy.core.Segment
import app.transy.data.Recording
import app.transy.data.RecordingState

data class PlayerUi(val positionMs: Long = 0, val playing: Boolean = false, val speed: Float = 1f)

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
    progress: Float?,
    player: PlayerUi,
    actions: PlayerActions,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf<String?>(null) }
    val playable = recording.state == RecordingState.READY

    Page(
        title = recording.title,
        onBack = onBack,
        actions = {
            TextButton({ newTitle = recording.title }) { Text(stringResource(R.string.rename)) }
            IconAction(R.drawable.ic_delete, R.string.delete) { confirmDelete = true }
        },
        bottomBar = { if (playable) PlayerBar(recording.durationMs, player, actions) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when (recording.state) {
                RecordingState.FINALIZING, RecordingState.RECORDING -> {
                    val done = progress ?: 0f
                    Text(stringResource(R.string.finalizing, (done * 100).toInt()), Modifier.padding(16.dp))
                    LinearProgressIndicator(progress = { done }, Modifier.fillMaxWidth())
                }
                RecordingState.FAILED -> {
                    Text(
                        stringResource(R.string.failed),
                        Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onRetry, Modifier.padding(horizontal = 8.dp)) { Text(stringResource(R.string.retry)) }
                }
                RecordingState.READY ->
                    if (segments.isEmpty()) Text(stringResource(R.string.no_speech), Modifier.padding(16.dp))
            }
            LazyColumn(Modifier.weight(1f)) {
                items(segments, key = { it.id }) { segment ->
                    SegmentRow(segment, player.positionMs, playable, actions.playFrom)
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            text = { Text(stringResource(R.string.delete_question)) },
            confirmButton = { TextButton(onDelete) { Text(stringResource(R.string.delete)) } },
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

/** The timestamp plays the segment; tapping a word plays from that word. The word being spoken is highlighted. */
@Composable
private fun SegmentRow(segment: Segment, positionMs: Long, playable: Boolean, playFrom: (Long) -> Unit) {
    val highlight = SpanStyle(background = MaterialTheme.colorScheme.primaryContainer)
    val current = if (positionMs in segment.startMs..<segment.endMs) {
        segment.words.indexOfLast { it.startMs <= positionMs }
    } else {
        -1
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(
            formatTime(segment.startMs),
            Modifier.clickable(enabled = playable) { playFrom(segment.startMs) }.heightIn(min = 32.dp).padding(end = 24.dp),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge,
        )
        val text = if (segment.words.isEmpty() || !playable) {
            buildAnnotatedString { append(segment.text) }
        } else {
            buildAnnotatedString {
                segment.words.forEachIndexed { index, word ->
                    if (index > 0 && !word.join) append(' ')
                    val styles = TextLinkStyles(style = if (index == current) highlight else SpanStyle())
                    withLink(LinkAnnotation.Clickable("$index", styles) { playFrom(word.startMs) }) { append(word.text) }
                }
            }
        }
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun PlayerBar(durationMs: Long, player: PlayerUi, actions: PlayerActions) {
    Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Slider(
            value = player.positionMs.toFloat().coerceAtMost(durationMs.toFloat()),
            onValueChange = { actions.seekTo(it.toLong()) },
            valueRange = 0f..durationMs.coerceAtLeast(1).toFloat(),
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("${formatTime(player.positionMs)} / ${formatTime(durationMs)}")
            IconAction(
                if (player.playing) R.drawable.ic_pause else R.drawable.ic_play,
                if (player.playing) R.string.pause else R.string.play,
                actions.toggle,
            )
            val speed = stringResource(R.string.speed)
            TextButton(actions.cycleSpeed) { Text("$speed ${player.speed}x") }
        }
    }
}
