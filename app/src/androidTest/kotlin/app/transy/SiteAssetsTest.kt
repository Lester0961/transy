package app.transy

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.transy.core.WavSource
import app.transy.data.RecordingState
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Makes what the website shows, with the real app: two public FLEURS sentences recorded and transcribed, their
 * audio, waveform and word times, and a screenshot with the position of the scrubber.
 */
@RunWith(AndroidJUnit4::class)
class SiteAssetsTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as TransyApp
    private val output = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let(::File)

    private fun clip(name: String): File = File(app.cacheDir, "$name.wav").also { out ->
        instrumentation.context.assets.open("clips/$name.wav").use { input -> out.outputStream().use(input::copyTo) }
    }

    private fun install(pack: String) {
        app.models.install(pack)
        val end = System.currentTimeMillis() + 240_000
        while (!app.models.isReady(pack)) {
            assertTrue("$pack did not download", System.currentTimeMillis() < end)
            Thread.sleep(500)
        }
    }

    private fun clear() = runBlocking { app.library.recordings.first().forEach { app.library.delete(it.id) } }

    @After
    fun tidy() {
        clear()
        app.settings.edit().clear().commit()
    }

    private fun await(text: String) = compose.waitUntil(30_000) {
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun makeSiteAssets() {
        assumeTrue("needs an output folder", output != null)
        clear()
        app.settings.edit().putBoolean("onboarded", true).commit()
        val samples = JSONObject()

        for ((language, pack, name, title) in listOf(
            listOf("ko", "ko", "ko_kr_0", "샘플 녹음"),
            listOf("en", "en-ru-uk", "en_us_1", "Sample recording"),
        )) {
            install(pack)
            runBlocking {
                val recording = app.library.create(language)
                app.recorder.record(recording, WavSource(clip(name)))
                app.recorder.finalize(recording.id)
                app.library.rename(recording.id, title)

                val done = app.library.find(recording.id)!!
                assertEquals(RecordingState.READY, done.state)
                val segments = app.library.segments(recording.id).first()
                val words = JSONArray()
                segments.flatMap { it.words }.forEach {
                    words.put(JSONObject().put("text", it.text).put("start", it.startMs).put("end", it.endMs).put("join", it.join))
                }
                val peaks = JSONArray()
                app.library.peaks(recording.id)!!.forEach { peaks.put(it.toInt() and 0xFF) }
                File(done.audioPath).copyTo(File(output, "site-$language.m4a"), overwrite = true)
                samples.put(
                    language,
                    JSONObject().put("clip", name).put("durationMs", done.durationMs).put("peaks", peaks).put("words", words),
                )
            }
        }

        ActivityScenario.launch(MainActivity::class.java).use {
            await("Sample recording")
            compose.onNodeWithText("Sample recording").performClick()
            await("0:00 /")
            compose.waitForIdle()
            Thread.sleep(1_000)
            val bounds = compose.onNodeWithTag("scrubber").fetchSemanticsNode().boundsInWindow
            val image = instrumentation.uiAutomation.takeScreenshot()
            saveScreenshot("site-transcript", image)
            samples.put(
                "screen",
                JSONObject().put("width", image.width).put("height", image.height).put(
                    "scrubber",
                    JSONObject().put("left", bounds.left).put("top", bounds.top)
                        .put("width", bounds.width).put("height", bounds.height),
                ),
            )
        }
        File(output, "site-samples.json").writeText(samples.toString(1))
    }
}
