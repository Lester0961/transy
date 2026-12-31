package app.transy.asr

import app.transy.core.Word
import android.os.Debug
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Needs the models and FLEURS clips fetched by `tools/fetch_test_assets.py`. */
@RunWith(AndroidJUnit4::class)
class AsrModelTest {
    private val context = InstrumentationRegistry.getInstrumentation().context

    private fun asset(path: String): File = File(context.cacheDir, path).also { out ->
        out.parentFile!!.mkdirs()
        context.assets.open(path).use { input -> out.outputStream().use(input::copyTo) }
    }

    private fun model(name: String) =
        AsrModel.load(asset("models/$name.tzf"), asset("models/silero_vad.onnx"), asset("models/tinypar.tpar"))

    /** 16-bit mono 16 kHz WAV with a 44-byte header, as written by the fetch script. */
    private fun clip(name: String): FloatArray {
        val bytes = context.assets.open("clips/$name.wav").use { it.readBytes() }
        val pcm = ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return FloatArray(pcm.remaining()) { pcm.get() / 32768f }
    }

    private fun reference(name: String) = context.assets.open("clips/$name.txt").use { it.readBytes().decodeToString() }

    private fun FloatArray.blocks(size: Int) = asList().chunked(size).map { it.toFloatArray() }

    private fun List<Word>.text() =
        mapIndexed { i, w -> if (i == 0 || w.join) w.text else " ${w.text}" }.joinToString("")

    private fun AsrModel.transcribeFile(language: String, pcm: FloatArray): String = file(language).use { session ->
        val words = mutableListOf<Word>()
        fun drain() {
            while (true) words += session.next() ?: break
        }
        pcm.blocks(16_000).forEach {
            session.push(it)
            drain()
        }
        session.finish()
        drain()
        words.text()
    }

    private fun AsrModel.transcribeLive(language: String, pcm: FloatArray): String = live(language).use { session ->
        val events = pcm.blocks(1_600).flatMap { session.push(it) } + session.finish()
        var words = emptyList<Word>()
        events.forEach {
            when (it) {
                is AsrEvent.Commit -> words = words + it.words
                is AsrEvent.Replace -> words = it.words
                else -> Unit
            }
        }
        words.text()
    }

    /** Edit distance over words or characters, as a share of the reference length. */
    private fun errorRate(expected: String, actual: String, byCharacter: Boolean): Double {
        fun units(s: String): List<String> {
            val clean = s.lowercase().filter { it.isLetterOrDigit() || it.isWhitespace() || it == '\'' }
            return if (byCharacter) {
                clean.filterNot { it.isWhitespace() }.map { it.toString() }
            } else {
                clean.split(Regex("\\s+")).filter { it.isNotEmpty() }
            }
        }
        val a = units(expected)
        val b = units(actual)
        var row = IntArray(b.size + 1) { it }
        for (i in 1..a.size) {
            val next = IntArray(b.size + 1)
            next[0] = i
            for (j in 1..b.size) {
                next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            row = next
        }
        return row[b.size].toDouble() / a.size
    }

    private fun assertTranscribes(model: String, language: String, clips: List<String>, byCharacter: Boolean, limit: Double) {
        model(model).use { loaded ->
            assertTrue(language in loaded.languages)
            for (name in clips) {
                val passes = mapOf(
                    "file" to loaded.transcribeFile(language, clip(name)),
                    "live" to loaded.transcribeLive(language, clip(name)),
                )
                for ((pass, text) in passes) {
                    val rate = errorRate(reference(name), text, byCharacter)
                    println("ASR $name $pass rate=$rate text=$text")
                    assertTrue("$name $pass: $rate\nexpected ${reference(name)}\nactual   $text", rate <= limit)
                }
            }
        }
    }

    @Test
    fun transcribesEnglish() =
        assertTranscribes("en-ru-uk", "en", listOf("en_us_0", "en_us_1"), byCharacter = false, limit = 0.35)

    @Test
    fun transcribesKorean() =
        assertTranscribes("ko", "ko", listOf("ko_kr_0", "ko_kr_1"), byCharacter = true, limit = 0.25)

    @Test
    fun rejectsAnInvalidModel() {
        val garbage = File(context.cacheDir, "garbage.tzf").apply { writeText("not a model") }
        val error = assertThrows(IllegalArgumentException::class.java) {
            AsrModel.load(garbage, asset("models/silero_vad.onnx"))
        }
        assertTrue(error.message!!.isNotBlank())
    }

    @Test
    fun rejectsAnUnknownLanguageAndUseAfterClose() {
        val model = model("ko")
        assertThrows(IllegalArgumentException::class.java) { model.live("xx") }
        val session = model.live("ko")
        model.close()
        assertThrows(IllegalStateException::class.java) { session.push(FloatArray(160)) }
        assertThrows(IllegalStateException::class.java) { model.live("ko") }
        session.close()
        model.close()
    }

    @Test
    fun pinningCoresNeverFails() {
        var cores = -1
        Thread { cores = AsrModel.pinFastCores() }.apply { start(); join() }
        assertTrue(cores >= 0)
    }

    @Test
    fun repeatedOpenAndCloseDoesNotGrowMemory() {
        val asr = asset("models/ko.tzf")
        val vad = asset("models/silero_vad.onnx")
        fun cycle() = AsrModel.load(asr, vad).use { model -> model.live("ko").use { it.push(FloatArray(16_000)) } }
        repeat(3) { cycle() }
        val before = Debug.getNativeHeapAllocatedSize()
        repeat(15) { cycle() }
        val growth = Debug.getNativeHeapAllocatedSize() - before
        assertTrue("native heap grew by $growth bytes", growth < 20L * 1024 * 1024)
    }
}
