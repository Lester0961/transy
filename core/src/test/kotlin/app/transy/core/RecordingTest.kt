package app.transy.core

import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecordingTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun source(frames: Int, size: Int = 1600) = object : AudioSource {
        override fun frames(): Flow<ShortArray> = flow {
            repeat(frames) { i -> emit(ShortArray(size) { ((i * size + it) % 30_000).toShort() }) }
        }
    }

    private fun pcm() = File(folder.root, "a.pcm")

    @Test
    fun aReaderThatFallsBehindStillGetsEverySample() = runBlocking {
        val tail = PcmTail(pcm())
        PcmWriter(pcm()).use { writer -> capture(source(100), writer) }

        var total = 0
        while (true) {
            val chunk = tail.next(4_000)
            if (chunk.isEmpty()) break
            chunk.forEachIndexed { i, sample -> assertEquals(((total + i) % 30_000).toShort(), sample) }
            total += chunk.size
        }
        assertEquals(160_000, total)
    }

    @Test
    fun audioSurvivesWithoutClosingAndAHalfSampleIsDropped() {
        // The writer is never closed, as when the process is killed.
        PcmWriter(pcm()).write(shortArrayOf(1, 2, 3))
        pcm().appendBytes(byteArrayOf(9))

        Pcm.repair(pcm())

        assertArrayEquals(shortArrayOf(1, 2, 3), Pcm.read(pcm(), 0, 10))
    }

    @Test
    fun aFullDiskStopsCleanlyAndKeepsTheAudio() = runBlocking {
        var free = 3L
        val writer = PcmWriter(pcm(), freeSpace = { free--; free * 100 }, reserve = 1)
        val end = writer.use { capture(source(10), it) }

        assertEquals(CaptureEnd.STORAGE_FULL, end)
        assertEquals(2 * 1600L, Pcm.samples(pcm()))
    }

    @Test
    fun pausedAudioIsNotStored() = runBlocking {
        var frame = 0
        PcmWriter(pcm()).use { capture(source(10), it, paused = { frame++ % 2 == 1 }) }
        assertEquals(5 * 1600L, Pcm.samples(pcm()))
    }

    @Test
    fun anHourOfAudioDoesNotAccumulateInMemory() = runBlocking {
        fun used() = Runtime.getRuntime().let { System.gc(); it.totalMemory() - it.freeMemory() }
        val before = used()
        PcmWriter(pcm(), reserve = 0).use { capture(source(36_000), it) }

        assertEquals(3_600_000L, Pcm.durationMs(pcm()))
        assertTrue("memory grew", used() - before < 16L * 1024 * 1024)
    }
}
