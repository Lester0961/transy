package app.transy.asr

import app.transy.core.Word
import java.io.File

/**
 * A loaded TinyASR language pack. Audio is mono 16 kHz floats in [-1, 1].
 *
 * All calls on a model and its sessions are serialized, so [close] is safe from any thread.
 */
class AsrModel private constructor(private var handle: Long) : AutoCloseable {
    private val lock = Any()
    private val sessions = mutableSetOf<Session>()

    val languages: List<String> = Native.languages(handle).toList()

    /** Live transcription. [context] is free text whose names and terms get favoured. */
    fun live(language: String, context: String? = null): LiveSession = synchronized(lock) {
        LiveSession(Native.sessionNew(open(), language, context?.encodeToByteArray())).also { sessions += it }
    }

    /** The more accurate full-context pass over a finished recording. */
    fun file(language: String, context: String? = null): FileSession = synchronized(lock) {
        FileSession(Native.fileNew(open(), language, context?.encodeToByteArray())).also { sessions += it }
    }

    override fun close() = synchronized(lock) {
        sessions.toList().forEach { it.close() }
        if (handle != 0L) Native.free(handle)
        handle = 0
    }

    private fun open(): Long = handle.also { check(it != 0L) { "AsrModel is closed" } }

    abstract inner class Session internal constructor(
        private var session: Long,
        private val free: (Long) -> Unit,
    ) : AutoCloseable {
        internal fun <T> withHandle(block: (Long) -> T): T = synchronized(lock) {
            check(session != 0L) { "Session is closed" }
            block(session)
        }

        override fun close() = synchronized(lock) {
            if (session != 0L) free(session)
            session = 0
            sessions -= this
            Unit
        }
    }

    inner class LiveSession internal constructor(handle: Long) : Session(handle, Native::sessionFree) {
        fun push(pcm: FloatArray, count: Int = pcm.size): List<AsrEvent> =
            withHandle { AsrJson.events(Native.sessionPush(it, pcm, count).decodeToString()) }

        fun finish(): List<AsrEvent> = withHandle { AsrJson.events(Native.sessionFinish(it).decodeToString()) }
    }

    inner class FileSession internal constructor(handle: Long) : Session(handle, Native::fileFree) {
        val progress: Float get() = withHandle { Native.fileProgress(it) }

        fun push(pcm: FloatArray, count: Int = pcm.size) = withHandle { Native.filePush(it, pcm, count) }

        fun finish() = withHandle { Native.fileFinish(it) }

        /** The next finished piece, or null when more audio is needed or everything has been returned. */
        fun next(): List<Word>? = withHandle { Native.fileNext(it)?.let { json -> AsrJson.words(json.decodeToString()) } }
    }

    companion object {
        /** Loads uncompressed model files. Throws [IllegalArgumentException] if they are unusable. */
        fun load(asr: File, vad: File, paragraphs: File? = null, threads: Int = 1): AsrModel =
            AsrModel(Native.load(asr.absolutePath, vad.absolutePath, paragraphs?.absolutePath, threads))

        /**
         * Pins the calling thread to the fast CPU cores and returns how many there are (0 if unknown).
         * Call on the transcription thread before [load] and pass the result as `threads`.
         */
        fun pinFastCores(): Int = Native.pinFastCores()
    }
}
