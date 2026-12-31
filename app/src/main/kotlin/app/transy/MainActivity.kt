package app.transy

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import app.transy.data.RecordingState
import app.transy.models.ModelState
import app.transy.record.LiveState
import app.transy.record.RecordingService
import app.transy.ui.HomeScreen
import app.transy.ui.LanguagesScreen
import app.transy.ui.LocalScreenChange
import app.transy.ui.OnboardingScreen
import app.transy.ui.Page
import app.transy.ui.PackUi
import app.transy.ui.PlayerActions
import app.transy.ui.PlayerUi
import app.transy.ui.RecordingScreen
import app.transy.ui.ScreenChange
import app.transy.ui.SettingsScreen
import app.transy.ui.TranscriptScreen
import app.transy.ui.TransyTheme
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
        setContent { TransyTheme { Transy(application as TransyApp) } }
    }
}

private const val ONBOARDING = "onboarding"
private const val RECORDING = "recording"
private const val HOME = "home"
private const val SETTINGS = "settings"
private const val LANGUAGES = "languages"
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
                Screen(app, screen, current = screen == target, lastLive, { route = it }) { onboarded = true }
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
            var bytes by remember { mutableStateOf(0L) }
            LaunchedEffect(Unit) { bytes = withContext(Dispatchers.IO) { sizeOf(app.filesDir) } }
            SettingsScreen(bytes, { go(LANGUAGES) }) { go(HOME) }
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
        screen.startsWith(TRANSCRIPT) -> {
            BackHandler(current) { go(HOME) }
            Transcript(app, screen.removePrefix(TRANSCRIPT).toLong()) { go(HOME) }
        }
        else -> Home(app, onOpen = { go(TRANSCRIPT + it) }, onSettings = { go(SETTINGS) })
    }
}

@Composable
private fun packs(app: TransyApp, ids: List<String>): List<PackUi> {
    val states by remember(ids) {
        combine(ids.map(app.models::state)) { it.toList() }
    }.collectAsState(List(ids.size) { ModelState.Missing })
    val locale = LocalConfiguration.current.locales[0]
    return ids.mapIndexed { index, id ->
        PackUi(id, app.models.catalog.pack(id).displayName(locale), app.models.size(id), states[index])
    }
}

@Composable
private fun Home(app: TransyApp, onOpen: (Long) -> Unit, onSettings: () -> Unit) {
    val context = LocalContext.current
    val recordings by app.library.recordings.collectAsState(emptyList())
    var language by remember { mutableStateOf(app.settings.getString("language", "en")!!) }
    val catalog = app.models.catalog
    val languages = remember {
        catalog.packs.filter { app.models.isReady(it.id) }.flatMap { it.languages }.distinct()
            .filter { catalog.packFor(it)?.let { pack -> app.models.isReady(pack.id) } == true }
    }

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
            language = it
            app.settings.edit().putString("language", it).apply()
        },
        onRecord = { request.launch(permissions.toTypedArray()) },
        onOpen = onOpen,
        onSettings = onSettings,
    )
}

@Composable
private fun Transcript(app: TransyApp, id: Long, onClose: () -> Unit) {
    val recording by remember(id) { app.library.recording(id) }.collectAsState(null)
    val segments by remember(id) { app.library.segments(id) }.collectAsState(emptyList())
    val progress by app.recorder.progress.collectAsState()
    val scope = rememberCoroutineScope()
    val shown = recording ?: run {
        Page("", onClose) {}
        return
    }

    var player by remember(id) { mutableStateOf<MediaPlayer?>(null) }
    var ui by remember(id) { mutableStateOf(PlayerUi()) }
    DisposableEffect(shown.audioPath, shown.state) {
        if (shown.state == RecordingState.READY) {
            player = MediaPlayer().apply {
                setDataSource(shown.audioPath)
                prepare()
                setOnCompletionListener { ui = ui.copy(playing = false, positionMs = 0) }
            }
        }
        onDispose {
            player?.release()
            player = null
        }
    }
    LaunchedEffect(ui.playing) {
        while (ui.playing) {
            player?.let { ui = ui.copy(positionMs = it.currentPosition.toLong()) }
            delay(100)
        }
    }

    fun play() = player?.let {
        it.playbackParams = it.playbackParams.setSpeed(ui.speed)
        it.start()
        ui = ui.copy(playing = true)
    }

    fun seek(ms: Long) = player?.let {
        it.seekTo(ms, MediaPlayer.SEEK_CLOSEST)
        ui = ui.copy(positionMs = ms)
    }

    val actions = PlayerActions(
        toggle = {
            if (ui.playing) {
                player?.pause()
                ui = ui.copy(playing = false)
            } else {
                play()
            }
        },
        playFrom = {
            seek(it)
            play()
        },
        seekTo = { seek(it) },
        cycleSpeed = {
            val speed = when (ui.speed) {
                1f -> 1.5f
                1.5f -> 2f
                2f -> 0.75f
                else -> 1f
            }
            ui = ui.copy(speed = speed)
            if (ui.playing) play()
        },
    )

    TranscriptScreen(
        shown, segments, progress[id], ui, actions,
        onRename = { scope.launch { app.library.rename(id, it) } },
        onDelete = {
            app.scope.launch { app.library.delete(id) }
            onClose()
        },
        onRetry = { app.scope.launch { app.recorder.finalize(id) } },
        onBack = onClose,
    )
}

private fun sizeOf(file: File): Long = file.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
