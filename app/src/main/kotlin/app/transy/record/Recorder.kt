package app.transy.record

import android.util.Log
import app.transy.asr.AsrEvent
import app.transy.asr.AsrModel
import app.transy.core.AudioSource
import app.transy.core.CaptureEnd
import app.transy.core.Pcm
import app.transy.core.PcmTail
import app.transy.core.PcmWriter
import app.transy.core.SAMPLE_RATE
import app.transy.core.Word
import app.transy.core.capture
import app.transy.core.level
import app.transy.core.peaks
import app.transy.core.segmentsOf
import app.transy.data.Library
import app.transy.data.Recording
import app.transy.data.RecordingState
import app.transy.models.ModelStore
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

data class LiveState(
    val recordingId: Long,
    val elapsedMs: Long = 0,
    val paused: Boolean = false,
    /** Stop was pressed; the last audio is still being transcribed. */
    val stopping: Boolean = false,
    val committed: List<Word> = emptyList(),
    val partial: List<Word> = emptyList(),
    val storageFull: Boolean = false,
    val failed: Boolean = false,
    val language: String = "",
)

/** Records, transcribes live, and finalizes recordings. Transcription runs on one thread pinned to the fast cores. */
class Recorder(private val library: Library, private val models: ModelStore) {
    private var cores = 0
    private val asr = Executors.newSingleThreadExecutor { task ->
        Thread({ cores = AsrModel.pinFastCores(); task.run() }, "asr")
    }.asCoroutineDispatcher()

    private val _live = MutableStateFlow<LiveState?>(null)
    val live: StateFlow<LiveState?> = _live

    private val _levels = MutableStateFlow(emptyList<Float>())

    /** Loudness of the latest [LEVELS] tenths of a second, oldest first. */
    val levels: StateFlow<List<Float>> = _levels

    private val _progress = MutableStateFlow(emptyMap<Long, Float>())

    /** Final-pass progress from 0 to 1 for each recording being finalized. */
    val progress: StateFlow<Map<Long, Float>> = _progress

    private var capturing: Job? = null
    private val finalizing = Mutex()

    fun stop() {
        _live.update { it?.copy(stopping = true) }
        capturing?.cancel()
    }

    fun setPaused(paused: Boolean) = _live.update { it?.copy(paused = paused) }

    fun togglePause() = setPaused(_live.value?.paused == false)

    /** Returns when [stop] is called, the source ends, or storage fills. */
    suspend fun record(recording: Recording, source: AudioSource) = coroutineScope {
        _levels.value = emptyList()
        _live.value = LiveState(recording.id, language = recording.language)
        val pcm = File(recording.audioPath)
        val writer = PcmWriter(pcm)
        var done = false
        val job = launch(Dispatchers.IO) {
            try {
                val end = capture(source, writer, paused = { _live.value?.paused == true }) { frame, samples ->
                    _levels.update { (it + level(frame)).takeLast(LEVELS) }
                    _live.update { it?.copy(elapsedMs = samples * 1000 / SAMPLE_RATE) }
                }
                if (end == CaptureEnd.STORAGE_FULL) _live.update { it?.copy(storageFull = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Capture failed", e)
                _live.update { it?.copy(failed = true) }
            }
        }
        capturing = job
        val transcribing = launch(asr) {
            // Live text is a convenience: if it fails, the audio is still recorded and finalized afterwards.
            try {
                transcribeLive(recording.language, pcm) { done }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Live transcription failed", e)
            }
        }
        job.join()
        _live.update { it?.copy(stopping = true) }
        done = true
        transcribing.join()
        writer.close()
        capturing = null
        val state = _live.value!!
        library.setDuration(recording.id, Pcm.durationMs(pcm))
        library.replaceTranscript(recording.id, segmentsOf(state.committed + state.partial))
        library.setState(recording.id, RecordingState.FINALIZING)
        _live.value = null
    }

    private suspend fun transcribeLive(language: String, pcm: File, done: () -> Boolean) = withModel(language) { model ->
        model.live(language).use { session ->
            val tail = PcmTail(pcm)
            while (!done()) {
                val samples = tail.next(SAMPLE_RATE / 2)
                if (samples.isEmpty()) {
                    delay(100)
                    continue
                }
                for (event in session.push(Pcm.toFloats(samples))) {
                    _live.update { state ->
                        when (event) {
                            is AsrEvent.Commit -> state?.copy(committed = state.committed + event.words, partial = emptyList())
                            is AsrEvent.Replace -> state?.copy(committed = event.words, partial = emptyList())
                            is AsrEvent.Partial -> state?.copy(partial = event.words)
                            is AsrEvent.EndOfTurn -> state
                        }
                    }
                }
                yield()
            }
        }
    }

    /**
     * The accurate second pass, then compression. Safe to run again after a crash: the raw audio is only
     * deleted once the compressed copy has been verified.
     */
    suspend fun finalize(id: Long) = finalizing.withLock {
        val recording = library.find(id) ?: return@withLock
        if (recording.state == RecordingState.READY) return@withLock
        val pcm = File(recording.audioPath.removeSuffix(".m4a").removeSuffix(".pcm") + ".pcm")
        val compressed = File(pcm.path.removeSuffix(".pcm") + ".m4a")
        try {
            if (!pcm.isFile) {
                // Crashed between deleting the raw audio and marking the recording ready.
                check(compressed.isFile) { "No audio was saved" }
            } else {
                Pcm.repair(pcm)
                library.setState(id, RecordingState.FINALIZING)
                library.setDuration(id, Pcm.durationMs(pcm))
                // Playback works without the waveform, so failing to save it must not fail the recording.
                withContext(Dispatchers.IO) { runCatching { library.savePeaks(id, peaks(pcm)) } }
                val words = transcribeFile(id, recording.language, pcm)
                library.replaceTranscript(id, segmentsOf(words))
                withContext(Dispatchers.IO) { Aac.encode(pcm, compressed) }
            }
            library.setAudio(id, compressed.absolutePath)
            pcm.delete()
            library.setState(id, RecordingState.READY)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Could not finalize recording $id", e)
            library.setState(id, RecordingState.FAILED)
        } finally {
            _progress.update { it - id }
            // Deleted while being processed: remove whatever was written since.
            withContext(NonCancellable) { if (library.find(id) == null) library.delete(id) }
        }
    }

    private suspend fun transcribeFile(id: Long, language: String, pcm: File): List<Word> = withContext(asr) {
        val words = mutableListOf<Word>()
        withModel(language) { model ->
            model.file(language).use { session ->
                fun drain() {
                    while (true) words += session.next() ?: break
                }
                val tail = PcmTail(pcm)
                val total = Pcm.samples(pcm).coerceAtLeast(1)
                while (isActive) {
                    val samples = tail.next(SAMPLE_RATE)
                    if (samples.isEmpty()) break
                    session.push(Pcm.toFloats(samples))
                    drain()
                    _progress.update { it + (id to tail.position.toFloat() / total) }
                    // Lets live transcription of a new recording take turns on this thread.
                    yield()
                }
                session.finish()
                drain()
            }
        }
        words
    }

    private suspend fun withModel(language: String, block: suspend (AsrModel) -> Unit) {
        val pack = checkNotNull(models.packFor(language)) { "No model for $language" }
        models.leases.acquire(pack.id).use {
            check(models.isReady(pack.id)) { "The language pack for $language is not downloaded" }
            AsrModel.load(
                models.file(pack.file.name), models.file("silero_vad.onnx"), models.file("tinypar.tpar"), cores,
            ).use { block(it) }
        }
    }

    companion object {
        const val LEVELS = 48
        private const val TAG = "Recorder"
    }
}
