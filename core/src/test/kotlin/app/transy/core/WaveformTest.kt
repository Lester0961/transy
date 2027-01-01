package app.transy.core

import java.io.File
import java.io.RandomAccessFile
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WaveformTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun tone(samples: Int, amplitude: Int) =
        ShortArray(samples) { (amplitude * sin(2 * PI * 440 * it / SAMPLE_RATE)).toInt().toShort() }

    private fun pcm(vararg parts: ShortArray): File = File(folder.root, "a.pcm").also { file ->
        PcmWriter(file, reserve = 0).use { writer -> parts.forEach(writer::write) }
    }

    @Test
    fun levelRunsFromSilenceToLoud() {
        assertEquals(0f, level(ShortArray(1600)))
        assertEquals(0f, level(ShortArray(0)))
        assertEquals(0f, level(tone(1600, 30)))
        assertEquals(1f, level(tone(1600, 32_000)))
        val speech = level(tone(1600, 2_000))
        assertTrue("$speech", speech in 0.4f..0.8f)
    }

    @Test
    fun peaksFollowTheRecording() {
        val heights = peaks(pcm(ShortArray(16_000), tone(16_000, 8_000)), count = 10).toHeights()
        assertEquals(List(5) { 0f }, heights.take(5))
        assertTrue("$heights", heights.drop(5).all { it > 0.95f })
    }

    @Test
    fun quietRecordingsAreRaisedButSilenceIsNot() {
        assertTrue(peaks(pcm(tone(16_000, 150)), count = 4).toHeights().all { it > level(tone(16_000, 150)) * 2 })
        folder.root.listFiles()!!.forEach { it.delete() }
        assertTrue(peaks(pcm(ShortArray(16_000)), count = 4).all { it == 0.toByte() })
    }

    /** Speech far from the microphone can sit below the live meter's floor and still be recognised. */
    @Test
    fun veryFaintSpeechStillShowsItsShape() {
        val heights = peaks(pcm(ShortArray(16_000), tone(16_000, 12), tone(16_000, 40)), count = 3).toHeights()
        assertEquals(0f, heights[0])
        assertTrue("$heights", heights[1] > 0.1f && heights[2] > heights[1] + 0.1f)
    }

    @Test
    fun handlesEmptyAndVeryShortAudio() {
        assertEquals(PEAK_COUNT, peaks(pcm()).size)
        val short = peaks(pcm(tone(40, 20_000)))
        assertEquals(PEAK_COUNT, short.size)
        assertTrue(short.any { it != 0.toByte() })
    }

    @Test
    fun anHourOfAudioUsesLittleMemory() {
        val file = File(folder.root, "hour.pcm")
        RandomAccessFile(file, "rw").use { it.setLength(3600L * SAMPLE_RATE * 2) }
        fun used() = Runtime.getRuntime().let { System.gc(); it.totalMemory() - it.freeMemory() }
        val before = used()
        assertEquals(PEAK_COUNT, peaks(file).size)
        assertTrue(used() - before < 8L * 1024 * 1024)
    }
}
