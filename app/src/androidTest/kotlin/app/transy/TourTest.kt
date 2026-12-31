package app.transy

import android.Manifest
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import app.transy.core.AudioSource
import app.transy.core.WavSource
import java.io.File
import java.io.FileInputStream
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Films the main flow at real speed. It drives the app through accessibility, because Compose's test rule
 * replaces the animation clock and nothing would move as it does for a person.
 */
@RunWith(AndroidJUnit4::class)
class TourTest {
    @get:Rule
    val permissions: GrantPermissionRule =
        GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation = instrumentation.uiAutomation
    private val app = instrumentation.targetContext.applicationContext as TransyApp

    private fun waitUntil(what: String, timeoutMs: Long = 30_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (condition()) return
            Thread.sleep(100)
        }
        throw AssertionError("Timed out waiting for $what")
    }

    // Compose does not answer findAccessibilityNodeInfosByText, so walk the tree.
    private fun find(text: String, node: AccessibilityNodeInfo? = automation.rootInActiveWindow): AccessibilityNodeInfo? {
        if (node == null || node.text?.toString() == text || node.contentDescription?.toString() == text) return node
        return (0 until node.childCount).firstNotNullOfOrNull { i -> node.getChild(i)?.let { find(text, it) } }
    }

    private fun tap(text: String) {
        waitUntil(text) { find(text) != null }
        var node = find(text)
        while (node != null && !node.isClickable) node = node.parent
        assertTrue("$text can be tapped", node!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun clip(name: String): File = File(app.cacheDir, "$name.wav").also { out ->
        instrumentation.context.assets.open("clips/$name.wav").use { input -> out.outputStream().use(input::copyTo) }
    }

    @Test
    fun recordAtRealSpeed() {
        app.models.install("en-ru-uk")
        waitUntil("the English pack", 240_000) { app.models.isReady("en-ru-uk") }
        app.settings.edit().putBoolean("onboarded", true).putString("language", "en").commit()
        val clips = listOf(clip("en_us_0"), clip("en_us_1"))
        app.audioSource = {
            object : AudioSource {
                override fun frames() = flow {
                    clips.forEach { emitAll(WavSource(it).frames().onEach { delay(100) }) }
                    // Keep the source open so the Stop button ends the recording.
                    while (true) {
                        delay(100)
                        emit(ShortArray(1600))
                    }
                }
            }
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            waitUntil("home") { find("Record") != null }
            val film = automation.executeShellCommand("screenrecord --time-limit 60 --size 720x1600 /sdcard/Movies/tour.mp4")
            Thread.sleep(2_000)
            tap("Record")
            Thread.sleep(14_000)
            tap("Pause")
            Thread.sleep(1_500)
            tap("Resume")
            Thread.sleep(3_000)
            tap("Stop")
            waitUntil("the finished transcript", 60_000) { find("Play") != null }
            Thread.sleep(1_000)
            tap("Play")
            Thread.sleep(5_000)
            val title = runBlocking { app.library.recordings.first() }.first().title
            tap("Back")
            Thread.sleep(1_500)
            tap(title)
            Thread.sleep(1_500)
            tap("Delete")
            Thread.sleep(700)
            tap("Delete")
            Thread.sleep(2_000)
            // Reading to the end waits for the recorder to finish writing the film.
            film.use { FileInputStream(it.fileDescriptor).readBytes() }
        }
    }
}
