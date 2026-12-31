package app.transy.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.transy.R
import app.transy.core.joinText
import app.transy.data.Recording
import app.transy.record.LiveState
import java.util.Locale

@Composable
fun languageName(code: String): String =
    Locale.forLanguageTag(code).getDisplayLanguage(LocalConfiguration.current.locales[0])

@Composable
fun HomeScreen(
    recordings: List<Recording>,
    language: String,
    languages: List<String>,
    onLanguage: (String) -> Unit,
    onRecord: () -> Unit,
    onOpen: (Long) -> Unit,
    onSettings: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Page(
        title = stringResource(R.string.app_name),
        actions = { IconAction(R.drawable.ic_settings, R.string.settings, onSettings) },
        bottomBar = {
            FlowRow(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    val description = stringResource(R.string.record_in, languageName(language))
                    OutlinedButton({ menu = true }) { Text(description) }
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
                Button(onRecord, enabled = language in languages) {
                    Icon(painterResource(R.drawable.ic_mic), null, Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.record))
                }
            }
        },
    ) { padding ->
        if (recordings.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.home_empty))
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                items(recordings, key = { it.id }) { recording ->
                    ListItem(
                        headlineContent = { Text(recording.title) },
                        supportingContent = { Text(languageName(recording.language)) },
                        trailingContent = { Text(formatTime(recording.durationMs)) },
                        modifier = Modifier.clickable { onOpen(recording.id) },
                    )
                }
            }
        }
    }
}

@Composable
fun RecordingScreen(state: LiveState, onPause: () -> Unit, onStop: () -> Unit) {
    val status = stringResource(if (state.paused) R.string.paused else R.string.recording)
    Page(
        title = status,
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            ) {
                TextButton(onPause) { Text(stringResource(if (state.paused) R.string.resume else R.string.pause)) }
                Button(onStop) {
                    Icon(painterResource(R.drawable.ic_stop), null, Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.stop))
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            Text(formatTime(state.elapsedMs), style = MaterialTheme.typography.displayMedium)
            if (state.storageFull) Text(stringResource(R.string.storage_full), color = MaterialTheme.colorScheme.error)
            if (state.failed) Text(stringResource(R.string.capture_failed), color = MaterialTheme.colorScheme.error)
            val scroll = rememberScrollState()
            LaunchedEffect(state.committed.size, state.partial.size) { scroll.scrollTo(scroll.maxValue) }
            val committed = state.committed.joinText()
            val partial = state.partial.joinText()
            val faded = MaterialTheme.colorScheme.onSurfaceVariant
            Text(
                buildAnnotatedString {
                    append(committed)
                    if (partial.isNotEmpty()) {
                        if (committed.isNotEmpty()) append(' ')
                        withStyle(SpanStyle(color = faded)) { append(partial) }
                    }
                    if (committed.isEmpty() && partial.isEmpty()) {
                        withStyle(SpanStyle(color = faded)) { append(stringResource(R.string.listening)) }
                    }
                },
                Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(vertical = 16.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}
