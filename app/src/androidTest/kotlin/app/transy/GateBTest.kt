package app.transy

import android.Manifest
import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import app.transy.core.AudioSource
import app.transy.core.WavSource
import app.transy.data.RecordingState
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A fresh install downloads Korean, goes offline, records from a clip, finishes, reopens and plays.
 * Downloads the real language pack, so it needs the network at the start.
 */
@RunWith(AndroidJUnit4::class)
class GateBTest {
    @get:Rule
    val permissions: GrantPermissionRule =
        GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)

    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as TransyApp

    private fun clip(): File = File(app.cacheDir, "clip.wav").also { out ->
        instrumentation.context.assets.open("clips/ko_kr_0.wav").use { it.copyTo(out.outputStream()) }
    }

    private fun shell(command: String) {
        instrumentation.uiAutomation.executeShellCommand(command).use { fd ->
            java.io.FileInputStream(fd.fileDescriptor).readBytes()
        }
    }

    private fun screenshot(name: String) {
        compose.waitForIdle()
        // Semantics can be ahead of what the display shows by a frame or two.
        Thread.sleep(700)
        saveScreenshot(name, instrumentation.uiAutomation.takeScreenshot())
    }

    private fun await(text: String, timeoutMs: Long = 30_000) = compose.waitUntil(timeoutMs) {
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun downloadRecordOfflineReopenAndPlay() {
        val source = clip()
        // Other tests share this installation; start as a fresh one.
        app.settings.edit().clear().commit()
        app.models.remove("ko")
        runBlocking { app.library.recordings.first().forEach { app.library.delete(it.id) } }
        app.audioSource = {
            object : AudioSource {
                // Twice real time, so the live screen can be observed.
                override fun frames() = WavSource(source).frames().onEach { delay(50) }
            }
        }
        try {
            val first = ActivityScenario.launch(MainActivity::class.java)
            await("Korean")
            screenshot("gate-1-first-launch")
            compose.onAllNodesWithText("Download")[1].performClick()
            await("Ready", timeoutMs = 240_000)
            compose.onNodeWithText("Get started").performClick()
            await("No recordings yet")

            shell("svc wifi disable")
            shell("svc data disable")
            compose.onNodeWithText("Record").performClick()
            await("재입국")
            screenshot("gate-2-recording")

            val recording = runBlocking {
                app.library.recordings.first { it.firstOrNull()?.state == RecordingState.READY }.first()
            }
            assertEquals("ko", recording.language)
            assertTrue(recording.audioPath.endsWith(".m4a"))
            assertTrue(app.library.peaks(recording.id)!!.any { it != 0.toByte() })
            assertFalse(File(recording.audioPath.removeSuffix(".m4a") + ".pcm").exists())
            val text = runBlocking { app.library.segments(recording.id).first { it.isNotEmpty() } }.joinToString { it.text }
            assertTrue(text, "재입국" in text && "문화" in text)
            await("재입국")
            screenshot("gate-3-transcript")
            first.close()

            ActivityScenario.launch(MainActivity::class.java).use {
                await(recording.title)
                screenshot("gate-4-home")
                compose.onNodeWithText(recording.title).performClick()
                compose.onNodeWithTag("scrubber").assertExists()
                await("0:00 /")
                compose.onNodeWithContentDescription("Play").performClick()
                compose.waitUntil(15_000) {
                    compose.onAllNodesWithText("0:00 /", substring = true).fetchSemanticsNodes().isEmpty()
                }
                screenshot("gate-5-playing")
                if (compose.onAllNodesWithContentDescription("Pause").fetchSemanticsNodes().isNotEmpty()) {
                    compose.onNodeWithContentDescription("Pause").performClick()
                }
            }

            recoversARecordingThatWasCutOff(source)
        } finally {
            shell("svc wifi enable")
            shell("svc data enable")
        }
    }

    /** What is on disk after the app is killed mid-recording: a row still RECORDING and raw audio. */
    private fun recoversARecordingThatWasCutOff(wav: File) = runBlocking {
        val cut = app.library.create("ko")
        File(cut.audioPath).apply { parentFile!!.mkdirs() }.writeBytes(wav.readBytes().drop(44).toByteArray() + 7)

        app.recorder.finalize(cut.id)

        val recovered = app.library.find(cut.id)!!
        assertEquals(RecordingState.READY, recovered.state)
        assertTrue(File(recovered.audioPath).length() > 0)
        assertTrue(app.library.segments(cut.id).first().isNotEmpty())
        app.library.delete(cut.id)
        assertFalse(File(recovered.audioPath).exists())
    }
}

/** Saved where the Android Gradle plugin collects files from the device. */
fun saveScreenshot(name: String, bitmap: Bitmap) {
    val directory = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
    File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
}
