package app.transy

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.transy.core.PEAK_COUNT
import app.transy.core.Segment
import app.transy.core.Word
import app.transy.data.Library
import app.transy.data.TransyDatabase
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "library-test").apply { mkdirs() }
    private val library =
        Library(Room.inMemoryDatabaseBuilder(context, TransyDatabase::class.java).build().dao(), directory)

    private fun segment(text: String) = Segment(0, 100, 900, text, listOf(Word(text, 100, 900, join = true)))

    @Test
    fun koreanTextSurvivesStorageUnchanged() = runBlocking {
        val id = library.create("ko").id
        library.replaceTranscript(id, listOf(segment("회의는 \"내일\" 🎙 입니다.")))

        val stored = library.segments(id).first().single()

        assertEquals("회의는 \"내일\" 🎙 입니다.", stored.text)
        assertEquals(segment(stored.text).words, stored.words)
    }

    @Test
    fun theFinalTranscriptReplacesTheLiveOne() = runBlocking {
        val id = library.create("en").id
        library.replaceTranscript(id, listOf(segment("live one"), segment("live two")))
        library.replaceTranscript(id, listOf(segment("final")))

        assertEquals(listOf("final"), library.segments(id).first().map { it.text })
    }

    @Test
    fun aDamagedWaveformIsIgnored() = runBlocking {
        val id = library.create("en").id
        library.savePeaks(id, ByteArray(PEAK_COUNT))
        assertEquals(PEAK_COUNT, library.peaks(id)!!.size)
        library.savePeaks(id, ByteArray(3))
        assertNull(library.peaks(id))
    }

    @Test
    fun deletingARecordingRemovesItsFilesAndTranscript() = runBlocking {
        val recording = library.create("en")
        val pcm = File(recording.audioPath).apply { writeBytes(ByteArray(10)) }
        library.savePeaks(recording.id, ByteArray(PEAK_COUNT))
        library.replaceTranscript(recording.id, listOf(segment("gone")))

        library.delete(recording.id)

        assertFalse(pcm.exists())
        assertNull(library.peaks(recording.id))
        assertNull(library.find(recording.id))
        assertEquals(emptyList<Segment>(), library.segments(recording.id).first())
    }
}
