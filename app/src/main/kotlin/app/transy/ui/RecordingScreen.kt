package app.transy.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.transy.R
import app.transy.core.Word
import app.transy.core.joinText
import app.transy.core.segmentsOf
import app.transy.record.LiveState
import kotlinx.coroutines.launch

/** Keeps the newest text in view until the reader scrolls back, and again once they return to the end. */
@Stable
class Follower(val list: LazyListState) {
    var following by mutableStateOf(true)
    private var last = 0

    suspend fun toEnd() {
        following = true
        list.scrollToItem(last, 100_000)
    }

    /** Call when text was added; [lastIndex] is the new last item. */
    suspend fun grew(lastIndex: Int) {
        last = lastIndex
        if (following) toEnd()
    }

    suspend fun watch() = snapshotFlow {
        Triple(list.isScrollInProgress, list.lastScrolledBackward, list.canScrollForward)
    }.collect { (moving, back, more) ->
        if (moving && back) following = false
        if (!moving && !more) following = true
    }
}

@Composable
fun rememberFollower(): Follower {
    val list = rememberLazyListState()
    val follower = remember(list) { Follower(list) }
    LaunchedEffect(follower) { follower.watch() }
    return follower
}

@Composable
fun RecordingScreen(state: LiveState, levels: () -> List<Float>, onPause: () -> Unit, onStop: () -> Unit) {
    val palette = LocalPalette.current
    val follower = rememberFollower()
    val scope = rememberCoroutineScope()
    Page(
        title = stringResource(
            when {
                state.stopping -> R.string.saving
                state.paused -> R.string.paused
                else -> R.string.recording
            },
        ),
        titleColor = if (state.paused || state.stopping) palette.ink else palette.recording,
        actions = {
            if (state.language.isNotEmpty()) {
                Text(
                    languageName(state.language),
                    Modifier.padding(end = 16.dp),
                    color = palette.muted,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        },
        floating = {
            AnimatedVisibility(!follower.following, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
                JumpToLatest { scope.launch { follower.toEnd() } }
            }
        },
        dock = {
            Column(Modifier.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)) {
                LiveWaveform(levels, state.paused, state.stopping)
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onPause,
                        Modifier.heightIn(min = 52.dp),
                        enabled = !state.stopping,
                        colors = ButtonDefaults.textButtonColors(contentColor = palette.ink),
                    ) {
                        PlayPauseIcon(playing = !state.paused, Modifier.padding(end = 6.dp))
                        Text(stringResource(if (state.paused) R.string.resume else R.string.pause))
                    }
                    PillButton(
                        stringResource(if (state.stopping) R.string.saving else R.string.stop),
                        R.drawable.ic_stop.takeUnless { state.stopping },
                        onStop,
                        Modifier.weight(1f).becomes("record", 420),
                        enabled = !state.stopping,
                        color = palette.recording,
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            Text(
                formatTime(state.elapsedMs),
                Modifier.padding(horizontal = 20.dp),
                style = MaterialTheme.typography.displayMedium,
            )
            for ((show, message) in listOf(
                state.storageFull to R.string.storage_full,
                state.failed to R.string.capture_failed,
            )) {
                if (show) {
                    Text(stringResource(message), Modifier.padding(horizontal = 20.dp), color = palette.error)
                }
            }
            LiveText(state.committed, state.partial, follower, padding.calculateBottomPadding(), Modifier.weight(1f))
        }
    }
}

@Composable
private fun JumpToLatest(onClick: () -> Unit) {
    GlassSurface(shape = CircleShape) {
        Row(
            Modifier.clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(start = 14.dp, end = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_down), null, Modifier.size(20.dp))
            Text(stringResource(R.string.jump_to_latest), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Sentences so far, then the words still being worked out. Only what is on screen is laid out. */
@Composable
private fun LiveText(
    committed: List<Word>,
    partial: List<Word>,
    follower: Follower,
    bottom: androidx.compose.ui.unit.Dp,
    modifier: Modifier,
) {
    val sentences = remember(committed) { segmentsOf(committed).map { it.text } }
    val unsettled = remember(partial) { partial.joinText() }
    // An unfinished sentence continues on the same line.
    val rows = if (sentences.isEmpty() || sentences.last().last() in ".?!。？！") sentences + "" else sentences
    LaunchedEffect(rows.size, rows.last(), unsettled) { follower.grew(rows.lastIndex) }
    LazyColumn(
        modifier.fillMaxWidth().fadeTop { follower.list.canScrollBackward }.testTag("live text"),
        state = follower.list,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = bottom + 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(rows, key = { index, _ -> index }) { index, text ->
            val newest = index == rows.lastIndex
            LiveSentence(text, if (newest) unsettled else "", fresh = index >= rows.lastIndex - 1, waiting = rows.size == 1)
        }
    }
}

@Composable
private fun LiveSentence(text: String, unsettled: String, fresh: Boolean, waiting: Boolean) {
    val palette = LocalPalette.current
    var settled by remember { mutableIntStateOf(if (fresh) 0 else text.length) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(text) {
        if (settled < text.length) {
            fade.snapTo(0f)
            fade.animateTo(1f, tween(200))
        }
        settled = text.length
    }
    val listening = stringResource(R.string.listening)
    Text(
        buildAnnotatedString {
            val from = settled.coerceAtMost(text.length)
            append(text.take(from))
            withStyle(SpanStyle(lerp(palette.muted, palette.ink, fade.value))) { append(text.drop(from)) }
            withStyle(SpanStyle(palette.muted)) {
                if (text.isNotEmpty() && unsettled.isNotEmpty()) append(' ')
                append(unsettled)
                if (waiting && text.isEmpty() && unsettled.isEmpty()) append(listening)
            }
        },
        style = MaterialTheme.typography.bodyLarge,
    )
}
