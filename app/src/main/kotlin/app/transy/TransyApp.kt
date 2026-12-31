package app.transy

import android.app.Application
import android.content.Context
import androidx.compose.runtime.mutableStateOf
import app.transy.core.AudioSource
import app.transy.data.Library
import app.transy.models.ModelStore
import app.transy.record.MicSource
import app.transy.record.Recorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class TransyApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val library by lazy { Library.open(this) }
    val models by lazy { ModelStore(this) }
    val recorder by lazy { Recorder(library, models) }
    val settings by lazy { getSharedPreferences("settings", Context.MODE_PRIVATE) }

    private val glassState by lazy { mutableStateOf(settings.getBoolean("glass", true)) }
    var glass: Boolean
        get() = glassState.value
        set(value) {
            glassState.value = value
            settings.edit().putBoolean("glass", value).apply()
        }

    /** Replaced by device tests with a recorded clip. */
    var audioSource: () -> AudioSource = { MicSource() }

    override fun onCreate() {
        super.onCreate()
        // Finish anything that was interrupted by the app being closed.
        val startedAt = System.currentTimeMillis()
        scope.launch { library.unfinished(startedAt).forEach { recorder.finalize(it) } }
    }
}
