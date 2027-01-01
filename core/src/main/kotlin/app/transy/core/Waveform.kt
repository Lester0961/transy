package app.transy.core

import java.io.File
import kotlin.math.log10
import kotlin.math.sqrt

const val PEAK_COUNT = 160

private const val FLOOR_DB = -55f
private const val TOP_DB = -10f
private const val CHUNK = 32_000
/** Quiet recordings are first turned up until their loudest part reaches this, by at most [MAX_GAIN_DB]. */
private const val LOUDEST_DB = -18f
private const val MAX_GAIN_DB = 30f

/** Loudness as the ear judges it: 0 is silence or room noise, 1 is loud speech close to the microphone. */
fun level(frame: ShortArray): Float = level(decibels(frame.sumOf { it.toDouble() * it }, frame.size))

private fun decibels(squares: Double, count: Int): Float =
    if (count == 0 || squares == 0.0) Float.NEGATIVE_INFINITY else 20 * log10(sqrt(squares / count) / 32768).toFloat()

private fun level(db: Float): Float = ((db - FLOOR_DB) / (TOP_DB - FLOOR_DB)).coerceIn(0f, 1f)

/**
 * The shape of a whole recording as [count] levels from 0 to 255. A quiet recording is turned up so distant speech
 * still shows; digital silence stays flat.
 */
fun peaks(pcm: File, count: Int = PEAK_COUNT): ByteArray {
    val total = Pcm.samples(pcm)
    if (total == 0L) return ByteArray(count)
    val loudness = FloatArray(count) { i ->
        val start = total * i / count
        val end = (total * (i + 1) / count).coerceAtLeast(start + 1)
        var squares = 0.0
        var at = start
        while (at < end) {
            val chunk = Pcm.read(pcm, at, minOf(CHUNK.toLong(), end - at).toInt())
            if (chunk.isEmpty()) break
            squares += chunk.sumOf { it.toDouble() * it }
            at += chunk.size
        }
        decibels(squares, (at - start).toInt())
    }
    val gain = (LOUDEST_DB - loudness.max()).coerceIn(0f, MAX_GAIN_DB)
    val levels = FloatArray(count) { level(loudness[it] + gain) }
    val scale = minOf(3f, 1f / levels.max().coerceAtLeast(0.01f))
    return ByteArray(count) { (levels[it] * scale * 255).toInt().coerceAtMost(255).toByte() }
}

/** Bytes from [peaks] as heights from 0 to 1. */
fun ByteArray.toHeights(): List<Float> = map { (it.toInt() and 0xFF) / 255f }
