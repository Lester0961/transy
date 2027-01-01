package app.transy.ui

import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.transy.R
import app.transy.data.RecordingState
import app.transy.data.RecordingSummary
import java.util.Locale

/** TinyASR's own codes that are not standard language tags. */
private val TAGS = mapOf(
    "no-Bokmål" to "nb", "no-Nynorsk" to "nn", "ku-Kurmanji" to "kmr", "ku-Sorani" to "ckb", "sr_latn" to "sr-Latn",
)

/** A language in the phone's own language, with its script or region where the pack has several. */
fun languageName(code: String, locale: Locale): String = Locale.forLanguageTag(TAGS[code] ?: code).getDisplayName(locale)

@Composable
fun languageName(code: String): String = languageName(code, LocalConfiguration.current.locales[0])

/** [recordings] is null until they have been read, so the empty message never flashes. */
@Composable
fun HomeScreen(
    recordings: List<RecordingSummary>?,
    language: String,
    languages: List<String>,
    onLanguage: (String) -> Unit,
    onAddLanguage: () -> Unit,
    onRecord: () -> Unit,
    onOpen: (Long) -> Unit,
    onSettings: () -> Unit,
    list: LazyListState = rememberLazyListState(),
) {
    Page(
        title = stringResource(R.string.app_name),
        scrolled = { list.canScrollBackward },
        actions = { IconAction(R.drawable.ic_settings, R.string.settings, onSettings) },
        dock = {
            if (languages.isEmpty()) {
                PillButton(stringResource(R.string.add_language), null, onAddLanguage, Modifier.fillMaxWidth().padding(12.dp))
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LanguageButton(language, languages, onLanguage)
                    PillButton(
                        stringResource(R.string.record), R.drawable.ic_mic, onRecord,
                        Modifier.weight(1f).becomes("record", 420),
                    )
                }
            }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().testTag("recordings"), state = list, contentPadding = padding) {
            items(recordings.orEmpty(), key = { it.recording.id }) { item ->
                RecordingRow(
                    item,
                    Modifier.animateItem(
                        fadeOutSpec = tween(250),
                        placementSpec = tween(250, easing = Settle),
                    ).clickable { onOpen(item.recording.id) },
                )
            }
        }
        // Drawn after the list: what lies beneath it is hidden from screen readers.
        if (recordings != null && recordings.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                Text(stringResource(R.string.home_empty), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(if (languages.isEmpty()) R.string.home_no_language else R.string.home_empty_hint), color = LocalPalette.current.muted)
            }
        }
    }
}

@Composable
private fun LanguageButton(language: String, languages: List<String>, onLanguage: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val label = stringResource(R.string.record_in, languageName(language))
    Box {
        TextButton(
            { menu = true },
            Modifier.heightIn(min = 52.dp).semantics { contentDescription = label },
            colors = ButtonDefaults.textButtonColors(contentColor = LocalPalette.current.ink),
        ) {
            Text(languageName(language), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(painterResource(R.drawable.ic_expand), null, Modifier.padding(start = 4.dp).size(20.dp))
        }
        DropdownMenu(menu, onDismissRequest = { menu = false }) {
            languages.forEach { code ->
                DropdownMenuItem(
                    text = { Text(languageName(code)) },
                    onClick = {
                        onLanguage(code)
                        menu = false
                    },
                )
            }
        }
    }
}

@Composable
private fun RecordingRow(item: RecordingSummary, modifier: Modifier) {
    val palette = LocalPalette.current
    val recording = item.recording
    Column(
        modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // The title is as wide as its words, so it can travel to the top bar without stretching.
            Box(Modifier.weight(1f).alignByBaseline()) {
                Text(
                    recording.title,
                    Modifier.becomesText("title-${recording.id}", 350),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(
                formatTime(recording.durationMs),
                Modifier.alignByBaseline(),
                color = palette.muted,
                style = MaterialTheme.typography.labelLarge.tabular(),
            )
        }
        item.preview?.let {
            Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        }
        val (status, color) = when (recording.state) {
            RecordingState.READY -> languageName(recording.language) to palette.muted
            RecordingState.FAILED -> stringResource(R.string.not_processed) to palette.error
            else -> stringResource(R.string.processing) to palette.accent
        }
        Text(status, color = color, style = MaterialTheme.typography.bodySmall)
    }
}
