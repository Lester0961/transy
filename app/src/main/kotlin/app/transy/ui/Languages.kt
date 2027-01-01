package app.transy.ui

import android.text.format.Formatter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.transy.R
import app.transy.core.DownloadException
import app.transy.models.ModelState

/** [name] is the language people look for; [also] names the others that come in the same download. */
data class PackUi(val id: String, val name: String, val also: String, val bytes: Long, val state: ModelState)

/** A check that is drawn in one stroke. */
@Composable
private fun Check(drawn: Float) {
    val color = LocalPalette.current.accent
    Canvas(Modifier.size(24.dp)) {
        val unit = size.width / 24f
        val (start, corner, end) = listOf(Offset(5f, 12.5f), Offset(10f, 17.5f), Offset(19.5f, 7f)).map { it * unit }
        val first = (drawn / 0.35f).coerceIn(0f, 1f)
        val second = ((drawn - 0.35f) / 0.65f).coerceIn(0f, 1f)
        fun stroke(from: Offset, to: Offset, part: Float) {
            if (part > 0f) drawLine(color, from, from + (to - from) * part, 2.5f * unit, StrokeCap.Round)
        }
        stroke(start, corner, first)
        stroke(corner, end, second)
    }
}

@Composable
private fun PackRow(pack: PackUi, onInstall: () -> Unit, onRemove: (() -> Unit)?) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val ready = pack.state == ModelState.Ready
    var wasReady by remember { mutableStateOf(ready) }
    val check = remember { Animatable(if (ready) 1f else 0f) }
    LaunchedEffect(ready) {
        if (ready && !wasReady) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        wasReady = ready
        check.animateTo(if (ready) 1f else 0f, tween(300, easing = Settle))
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Row(
            Modifier.heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(pack.name, style = MaterialTheme.typography.titleMedium)
                if (pack.also.isNotEmpty()) {
                    Text(
                        stringResource(R.string.also_languages, pack.also),
                        color = palette.muted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                val (status, color) = when (val state = pack.state) {
                    ModelState.Missing -> Formatter.formatShortFileSize(context, pack.bytes) to palette.muted
                    ModelState.Verifying -> stringResource(R.string.verifying) to palette.muted
                    ModelState.Ready -> stringResource(R.string.ready) to palette.accent
                    is ModelState.Downloading ->
                        stringResource(R.string.downloading, (state.fraction * 100).toInt()) to palette.muted
                    is ModelState.Failed -> stringResource(
                        when (state.reason) {
                            DownloadException.Reason.NETWORK -> R.string.download_failed_network
                            DownloadException.Reason.CORRUPT -> R.string.download_failed_corrupt
                            DownloadException.Reason.NO_SPACE -> R.string.download_failed_space
                        },
                    ) to palette.error
                }
                Text(status, color = color, style = MaterialTheme.typography.bodySmall.tabular())
            }
            if (ready) Check(check.value)
            when (pack.state) {
                ModelState.Missing -> TextButton(onInstall) { Text(stringResource(R.string.download)) }
                is ModelState.Failed -> TextButton(onInstall) { Text(stringResource(R.string.retry)) }
                ModelState.Ready -> if (onRemove != null) TextButton(onRemove) { Text(stringResource(R.string.remove)) }
                else -> if (onRemove != null) TextButton(onRemove) { Text(stringResource(R.string.cancel)) }
            }
        }
        val loading = pack.state is ModelState.Downloading || pack.state == ModelState.Verifying
        AnimatedVisibility(
            loading,
            enter = fadeIn(tween(200)) + expandVertically(tween(200)),
            exit = fadeOut(tween(300)) + shrinkVertically(tween(300, easing = Settle)),
        ) {
            val fraction = (pack.state as? ModelState.Downloading)?.fraction ?: 1f
            LinearProgressIndicator(
                progress = { fraction },
                Modifier.fillMaxWidth().padding(top = 6.dp),
                color = palette.accent,
                trackColor = palette.ink.copy(alpha = 0.16f),
                drawStopIndicator = {},
            )
        }
    }
}

/** First launch: pick at least one language. */
@Composable
fun OnboardingScreen(packs: List<PackUi>, onInstall: (String) -> Unit, onDone: () -> Unit) {
    Page(
        stringResource(R.string.app_name),
        dock = {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(R.string.more_languages),
                    Modifier.padding(horizontal = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
                PillButton(
                    stringResource(R.string.get_started), null, onDone, Modifier.fillMaxWidth(),
                    enabled = packs.any { it.state == ModelState.Ready },
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding)) {
            Column(
                Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    stringResource(R.string.choose_languages),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(stringResource(R.string.choose_languages_hint), color = LocalPalette.current.muted)
            }
            packs.forEach { pack -> PackRow(pack, { onInstall(pack.id) }, onRemove = null) }
        }
    }
}

@Composable
fun LanguagesScreen(packs: List<PackUi>, onInstall: (String) -> Unit, onRemove: (String) -> Unit, onBack: () -> Unit) {
    val list = rememberLazyListState()
    Page(stringResource(R.string.languages), onBack = onBack, scrolled = { list.canScrollBackward }) { padding ->
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = padding) {
            items(packs, key = { it.id }) { pack -> PackRow(pack, { onInstall(pack.id) }, { onRemove(pack.id) }) }
        }
    }
}

/** Bytes used, or null while they are being counted. */
data class StorageUi(val recordings: Long, val languages: Long)

@Composable
fun SettingsScreen(
    storage: StorageUi?,
    glass: Boolean,
    onGlass: (Boolean) -> Unit,
    onLanguages: () -> Unit,
    onLicenses: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scroll = rememberScrollState()
    fun size(bytes: Long?) = bytes?.let { Formatter.formatShortFileSize(context, it) } ?: "…"
    Page(stringResource(R.string.settings), onBack = onBack, scrolled = { scroll.canScrollBackward }) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(padding)) {
            Group(R.string.transcription)
            Setting(
                stringResource(R.string.languages), stringResource(R.string.manage_languages),
                Modifier.clickable(role = Role.Button, onClick = onLanguages),
            )
            Group(R.string.appearance)
            val replaced = glass && LocalGlassMode.current == GlassMode.SOLID
            Setting(
                stringResource(R.string.glass_effects),
                stringResource(if (replaced) R.string.glass_unavailable else R.string.glass_hint),
                Modifier.toggleable(glass, role = Role.Switch, onValueChange = onGlass),
            ) { Switch(glass, onCheckedChange = null) }
            Group(R.string.storage_used)
            Setting(stringResource(R.string.recordings), size(storage?.recordings))
            Setting(stringResource(R.string.languages), size(storage?.languages))
            Group(R.string.about)
            val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
            Setting(stringResource(R.string.version), version)
            Setting(
                stringResource(R.string.licenses), stringResource(R.string.licenses_hint),
                Modifier.clickable(role = Role.Button, onClick = onLicenses),
            )
        }
    }
}

@Composable
private fun Group(title: Int) = Text(
    stringResource(title),
    Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 4.dp).semantics { heading() },
    color = LocalPalette.current.accent,
    style = MaterialTheme.typography.labelLarge,
)

@Composable
private fun Setting(title: String, detail: String, modifier: Modifier = Modifier, control: @Composable () -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, color = LocalPalette.current.muted, style = MaterialTheme.typography.bodySmall)
        }
        control()
    }
}
