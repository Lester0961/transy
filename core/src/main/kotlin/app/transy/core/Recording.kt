package app.transy.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.takeWhile

const val SAMPLE_RATE = 16_000
private const val BYTES_PER_SAMPLE = 2

/** Mono 16 kHz 16-bit audio. The flow ends when the source has nothing more to give. */
interface AudioSource {
    fun frames(): Flow<ShortArray>
}

/** Raw PCM files: 16-bit little-endian, no header, so whatever reached the disk is always usable. */
object Pcm {
    fun samples(file: File): Long = file.length() / BYTES_PER_SAMPLE

    fun durationMs(file: File): Long = samples(file) * 1000 / SAMPLE_RATE

    /** Drops a half-written sample left by a crash. */
    fun repair(file: File) {
        if (file.length() % BYTES_PER_SAMPLE != 0L) {
            RandomAccessFile(file, "rw").use { it.setLength(samples(file) * BYTES_PER_SAMPLE) }
        }
    }

    /** Up to [count] samples starting at sample [from]; empty when there are none. */
    fun read(file: File, from: Long, count: Int): ShortArray {
        val available = minOf(count.toLong(), samples(file) - from).coerceAtLeast(0).toInt()
        if (available == 0) return ShortArray(0)
        val bytes = ByteArray(available * BYTES_PER_SAMPLE)
        RandomAccessFile(file, "r").use {
            it.seek(from * BYTES_PER_SAMPLE)
            it.readFully(bytes)
        }
        return ShortArray(available).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
    }

    fun toFloats(samples: ShortArray) = FloatArray(samples.size) { samples[it] / 32768f }
}

/** Reads a PCM file that may still be growing, returning only what was not returned before. */
class PcmTail(private val file: File) {
    var position = 0L
        private set

    fun next(maxSamples: Int): ShortArray = Pcm.read(file, position, maxSamples).also { position += it.size }
}

/**
 * Appends audio to [file], straight to the operating system so an app crash loses nothing already written.
 * Stops while there is still [reserve] space left, so the recording can be finished and saved.
 */
class PcmWriter(
    private val file: File,
    private val freeSpace: () -> Long = { file.absoluteFile.parentFile!!.usableSpace },
    private val reserve: Long = 50L * 1024 * 1024,
) : AutoCloseable {
    private val output: FileOutputStream

    var samples: Long
        private set

    init {
        file.absoluteFile.parentFile!!.mkdirs()
        if (file.isFile) Pcm.repair(file)
        samples = Pcm.samples(file)
        output = FileOutputStream(file, true)
    }

    /** False when the audio could not be stored because the disk is full. */
    fun write(frame: ShortArray): Boolean {
        if (freeSpace() < reserve) return false
        val buffer = ByteBuffer.allocate(frame.size * BYTES_PER_SAMPLE).order(ByteOrder.LITTLE_ENDIAN)
        buffer.asShortBuffer().put(frame)
        return try {
            output.write(buffer.array())
            samples += frame.size
            true
        } catch (_: IOException) {
            runCatching { Pcm.repair(file) }
            samples = Pcm.samples(file)
            false
        }
    }

    override fun close() = output.close()
}

enum class CaptureEnd { SOURCE_ENDED, STORAGE_FULL }

/** Stores everything [source] produces until it ends or the disk fills. Cancel the coroutine to stop. */
suspend fun capture(
    source: AudioSource,
    writer: PcmWriter,
    paused: () -> Boolean = { false },
    onWritten: (frame: ShortArray, samples: Long) -> Unit = { _, _ -> },
): CaptureEnd {
    var end = CaptureEnd.SOURCE_ENDED
    source.frames().takeWhile { end == CaptureEnd.SOURCE_ENDED }.collect { frame ->
        if (paused()) return@collect
        if (writer.write(frame)) onWritten(frame, writer.samples) else end = CaptureEnd.STORAGE_FULL
    }
    return end
}

/** Replays a 16-bit mono 16 kHz WAV file as if it came from a microphone; used by tests. */
class WavSource(private val wav: File, private val frameSize: Int = SAMPLE_RATE / 10) : AudioSource {
    override fun frames(): Flow<ShortArray> = flow {
        val bytes = wav.readBytes()
        val data = ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        while (data.hasRemaining()) {
            emit(ShortArray(minOf(frameSize, data.remaining())).also { data.get(it) })
        }
    }
}
