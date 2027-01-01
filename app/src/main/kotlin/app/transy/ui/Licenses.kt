package app.transy.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.transy.R

/** The licences and notices from `assets/notices.txt`, one paragraph per blank line. */
@Composable
fun LicensesScreen(notices: String, onBack: () -> Unit) {
    val list = rememberLazyListState()
    val paragraphs = remember(notices) { notices.trim().split("\n\n") }
    Page(stringResource(R.string.licenses), onBack = onBack, scrolled = { list.canScrollBackward }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding = padding.around(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(paragraphs) { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
