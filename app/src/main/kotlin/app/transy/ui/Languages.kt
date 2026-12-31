package app.transy.ui

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.transy.R
import app.transy.core.DownloadException
import app.transy.models.ModelState

data class PackUi(val id: String, val name: String, val bytes: Long, val state: ModelState)

@Composable
private fun PackRow(pack: PackUi, onInstall: () -> Unit, onRemove: (() -> Unit)?) {
    val context = LocalContext.current
    ListItem(
        headlineContent = { Text(pack.name) },
        supportingContent = {
            Column {
                when (val state = pack.state) {
                    ModelState.Missing -> Text(Formatter.formatShortFileSize(context, pack.bytes))
                    ModelState.Verifying -> Text(stringResource(R.string.verifying))
                    ModelState.Ready -> Text(stringResource(R.string.ready))
                    is ModelState.Downloading -> {
                        Text(stringResource(R.string.downloading, (state.fraction * 100).toInt()))
                        LinearProgressIndicator(progress = { state.fraction }, Modifier.fillMaxWidth())
                    }
                    is ModelState.Failed -> Text(
                        stringResource(
                            when (state.reason) {
                                DownloadException.Reason.NETWORK -> R.string.download_failed_network
                                DownloadException.Reason.CORRUPT -> R.string.download_failed_corrupt
                                DownloadException.Reason.NO_SPACE -> R.string.download_failed_space
                            },
                        ),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        trailingContent = {
            when (pack.state) {
                ModelState.Missing -> TextButton(onInstall) { Text(stringResource(R.string.download)) }
                is ModelState.Failed -> TextButton(onInstall) { Text(stringResource(R.string.retry)) }
                else -> if (onRemove != null) TextButton(onRemove) { Text(stringResource(R.string.remove)) }
            }
        },
    )
}

/** First launch: pick at least one language. */
@Composable
fun OnboardingScreen(packs: List<PackUi>, onInstall: (String) -> Unit, onDone: () -> Unit) {
    Page(stringResource(R.string.app_name)) { padding ->
        Column(Modifier.fillMaxSize().padding(padding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.choose_languages),
                Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(stringResource(R.string.choose_languages_hint), Modifier.padding(horizontal = 16.dp))
            LazyColumn(Modifier.weight(1f)) {
                items(packs, key = { it.id }) { pack -> PackRow(pack, { onInstall(pack.id) }, onRemove = null) }
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.more_languages),
                    Modifier.weight(1f).padding(end = 16.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(onDone, enabled = packs.any { it.state == ModelState.Ready }) {
                    Text(stringResource(R.string.get_started))
                }
            }
        }
    }
}

@Composable
fun LanguagesScreen(packs: List<PackUi>, onInstall: (String) -> Unit, onRemove: (String) -> Unit, onBack: () -> Unit) {
    Page(stringResource(R.string.languages), onBack) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            items(packs, key = { it.id }) { pack -> PackRow(pack, { onInstall(pack.id) }, { onRemove(pack.id) }) }
        }
    }
}

@Composable
fun SettingsScreen(storageBytes: Long, onLanguages: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    Page(stringResource(R.string.settings), onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.languages)) },
                supportingContent = { Text(stringResource(R.string.manage_languages)) },
                modifier = Modifier.clickable(onClick = onLanguages),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.storage_used)) },
                supportingContent = { Text(Formatter.formatShortFileSize(context, storageBytes)) },
            )
        }
    }
}
