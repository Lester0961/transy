package app.transy.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.transy.R
import app.transy.data.Recording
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
        dock = {
            FlowRow(
                Modifier.fillMaxWidth().padding(12.dp),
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
                PillButton(
                    stringResource(R.string.record), R.drawable.ic_mic, onRecord,
                    Modifier.becomes("record", 420), enabled = language in languages,
                )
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
