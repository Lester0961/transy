package app.transy

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import app.transy.core.toHeights
import app.transy.data.Recording
import app.transy.data.RecordingState
import app.transy.data.RecordingSummary
import app.transy.models.ModelState
import app.transy.record.LiveState
import app.transy.record.RecordingService
import app.transy.ui.HomeScreen
import app.transy.ui.LanguagesScreen
import app.transy.ui.LicensesScreen
import app.transy.ui.LocalScreenChange
import app.transy.ui.OnboardingScreen
import app.transy.ui.PackUi
import app.transy.ui.Page
import app.transy.ui.RecordingScreen
import app.transy.ui.ScreenChange
import app.transy.ui.SettingsScreen
import app.transy.ui.StorageUi
import app.transy.ui.TranscriptScreen
import app.transy.ui.TransyTheme
import app.transy.ui.languageName
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as TransyApp
        setContent { TransyTheme(app.glass) { Transy(app) } }
    }
}

private const val ONBOARDING = "onboarding"
private const val RECORDING = "recording"
private const val HOME = "home"
private const val SETTINGS = "settings"
private const val LANGUAGES = "languages"
private const val LICENSES = "licenses"
private const val TRANSCRIPT = "transcript:"

/** Packs offered on first launch. The rest are in Settings. */
private val FIRST_PACKS = listOf("en-ru-uk", "ko")

/** Also keeps the last state, so the recording screen can still be drawn while it leaves. */
private class LastLive(var state: LiveState? = null)

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun Transy(app: TransyApp) {
    var onboarded by remember { mutableStateOf(app.settings.getBoolean("onboarded", false)) }
    var route by rememberSaveable { mutableStateOf(HOME) }
    val live by app.recorder.live.collectAsState()
    val lastLive = remember { LastLive() }
    live?.let { lastLive.state = it }
    // Kept here so both ends of the title's journey have it from their first frame.
    val recordings by app.library.summaries.collectAsState(null)
    val saved = rememberSaveableStateHolder()

    val target = when {
        !onboarded -> ONBOARDING
        live != null -> RECORDING
        else -> route
    }
    // Show the new recording once it stops.
    LaunchedEffect(live?.recordingId) { live?.let { route = TRANSCRIPT + it.recordingId } }

    SharedTransitionLayout {
        AnimatedContent(
            target,
            transitionSpec = {
                fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(160)) using null
            },
            label = "screen",
        ) { screen ->
            CompositionLocalProvider(LocalScreenChange provides ScreenChange(this@SharedTransitionLayout, this)) {
                // Remembers where each list was when it is opened again.
                saved.SaveableStateProvider(screen) {
                    Screen(app, screen, current = screen == target, lastLive, recordings, { route = it }) { onboarded = true }
                }
            }
        }
    }
}

@Composable
private fun Screen(
    app: TransyApp,
    screen: String,
    current: Boolean,
    lastLive: LastLive,
    recordings: List<RecordingSummary>?,
    go: (String) -> Unit,
    onOnboarded: () -> Unit,
) {
    val context = LocalContext.current
    when {
        screen == ONBOARDING -> {
            val packs = packs(app, FIRST_PACKS)
            OnboardingScreen(packs, app.models::install) {
                val first = packs.first { it.state == ModelState.Ready }.id
                app.settings.edit().putBoolean("onboarded", true)
                    .putString("language", app.models.catalog.pack(first).languages.first()).apply()
                onOnboarded()
            }
        }
        screen == RECORDING -> {
            val live by app.recorder.live.collectAsState()
            val levels = app.recorder.levels.collectAsState()
            val state = live ?: lastLive.state ?: return
            RecordingScreen(
                state, { levels.value }, { RecordingService.togglePause(context) }, { RecordingService.stop(context) },
            )
        }
        screen == SETTINGS -> {
            BackHandler(current) { go(HOME) }
            var storage by remember { mutableStateOf<StorageUi?>(null) }
            LaunchedEffect(Unit) {
                storage = withContext(Dispatchers.IO) {
                    StorageUi(sizeOf(File(app.filesDir, "recordings")), sizeOf(app.models.directory))
                }
            }
            SettingsScreen(storage, app.glass, { app.glass = it }, { go(LANGUAGES) }, { go(LICENSES) }) { go(HOME) }
        }
        screen == LANGUAGES -> {
            BackHandler(current) { go(SETTINGS) }
            LanguagesScreen(
                packs(app, app.models.catalog.packs.map { it.id }),
                app.models::install,
                onRemove = { id ->
                    if (!app.models.remove(id)) Toast.makeText(context, R.string.in_use, Toast.LENGTH_SHORT).show()
                },
            ) { go(SETTINGS) }
        }
        screen == LICENSES -> {
            BackHandler(current) { go(SETTINGS) }
            val notices = remember { context.assets.open("notices.txt").use { it.readBytes().decodeToString() } }
            LicensesScreen(notices) { go(SETTINGS) }
        }
        screen.startsWith(TRANSCRIPT) -> {
            BackHandler(current) { go(HOME) }
            val id = screen.removePrefix(TRANSCRIPT).toLong()
            Transcript(app, id, recordings?.firstOrNull { it.recording.id == id }?.recording) { go(HOME) }
        }
        else -> Home(app, recordings, go)
    }
}

@Composable
private fun packs(app: TransyApp, ids: List<String>): List<PackUi> {
    val states by remember(ids) {
        combine(ids.map(app.models::state)) { it.toList() }
    }.collectAsState(ids.map { if (app.models.isReady(it)) ModelState.Ready else ModelState.Missing })
    val locale = LocalConfiguration.current.locales[0]
    return ids.mapIndexed { index, id ->
        val names = app.models.catalog.pack(id).languages.map { languageName(it, locale) }
        PackUi(id, names.first(), names.drop(1).joinToString(), app.models.size(id), states[index])
    }
}

@Composable
private fun Home(app: TransyApp, recordings: List<RecordingSummary>?, go: (String) -> Unit) {
    val context = LocalContext.current
    var chosen by remember { mutableStateOf(app.settings.getString("language", "en")!!) }
    val languages by app.models.languages.collectAsState(remember { app.models.readyLanguages() })
    val language = if (chosen in languages) chosen else languages.firstOrNull() ?: chosen

    val permissions = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        // Recording works without it; it only shows the Stop button in the notification.
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            RecordingService.start(context, language)
        } else {
            Toast.makeText(context, R.string.mic_needed, Toast.LENGTH_LONG).show()
        }
    }

    HomeScreen(
        recordings, language, languages,
        onLanguage = {
            chosen = it
            app.settings.edit().putString("language", it).apply()
        },
        onAddLanguage = { go(LANGUAGES) },
        onRecord = { request.launch(permissions.toTypedArray()) },
        onOpen = { go(TRANSCRIPT + it) },
        onSettings = { go(SETTINGS) },
    )
}

@Composable
private fun Transcript(app: TransyApp, id: Long, known: Recording?, onClose: () -> Unit) {
    val recording by remember(id) { app.library.recording(id) }.collectAsState(known)
    val segments by remember(id) { app.library.segments(id) }.collectAsState(emptyList())
    val progress by app.recorder.progress.collectAsState()
    val scope = rememberCoroutineScope()
    val shown = recording ?: run {
        Page("", onBack = onClose) {}
        return
    }
    val (player, actions) = rememberPlayback(id, shown.audioPath.takeIf { shown.state == RecordingState.READY })
    var peaks by remember(id) { mutableStateOf<List<Float>?>(null) }
    // They are saved just before the first progress is reported.
    LaunchedEffect(id, shown.state, progress[id] != null) {
        peaks = withContext(Dispatchers.IO) { app.library.peaks(id)?.toHeights() }
    }

    TranscriptScreen(
        shown, segments, peaks, progress[id], player, actions,
        onRename = { scope.launch { app.library.rename(id, it) } },
        onDelete = {
            app.scope.launch {
                // Let the list arrive first, so the row is seen leaving it.
                delay(400)
                app.library.delete(id)
            }
            onClose()
        },
        onRetry = { app.scope.launch { app.recorder.finalize(id) } },
        onBack = onClose,
    )
}

private fun sizeOf(file: File): Long = file.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
