package app.transy

import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.transy.core.Segment
import app.transy.data.RecordingState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The real app with a full library: opening, going back, deleting and changing settings. */
@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as TransyApp

    private fun clear() = runBlocking { app.library.recordings.first().forEach { app.library.delete(it.id) } }

    @Before
    fun fill() {
        clear()
        app.settings.edit().putBoolean("onboarded", true).commit()
        runBlocking {
            repeat(100) { index ->
                val id = app.library.create("en", now = 1_000_000L + index).id
                app.library.rename(id, "Recording $index")
                app.library.replaceTranscript(id, listOf(Segment(0, 0, 900, "First line $index."), Segment(0, 1_000, 1_900, "Second.")))
                app.library.setState(id, RecordingState.FAILED)
            }
        }
    }

    @After
    fun empty() {
        clear()
        app.glass = true
        app.settings.edit().clear().commit()
    }

    private fun await(text: String) = compose.waitUntil(10_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    /** Reads the tree TalkBack reads, which leaves out anything covered by something drawn later. */
    @Test
    fun screenReadersCanReadTheEmptyHome() {
        clear()
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        fun reads(text: String, node: AccessibilityNodeInfo? = automation.rootInActiveWindow): Boolean =
            node != null && (node.text?.toString() == text || (0 until node.childCount).any { reads(text, node.getChild(it)) })
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitUntil(10_000) { reads("No recordings yet") }
        }
    }

    @Test
    fun opensDeletesAndReturnsToTheSamePlace() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            await("Recording 99")
            compose.onNodeWithText("First line 99.").assertIsDisplayed()
            compose.onNodeWithTag("recordings").performScrollToIndex(60)
            compose.onNodeWithText("Recording 39").performClick()
            await("Second.")
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            await("Recording 38")
            compose.onNodeWithText("Recording 39").assertIsDisplayed()

            compose.onNodeWithText("Recording 39").performClick()
            await("Second.")
            compose.onNodeWithContentDescription("Delete").performClick()
            compose.onNodeWithText("Delete").performClick()
            await("Recording 38")
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Recording 39").fetchSemanticsNodes().isEmpty() }
        }
    }

    @Test
    fun everySettingsScreenLeadsBackHome() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun back() = scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            await("Recording 99")
            compose.onNodeWithContentDescription("Settings").performClick()
            await("Glass effects")
            compose.onNode(isToggleable()).assertIsOn().performClick()
            compose.onNode(isToggleable()).assertIsOff()
            compose.onNodeWithText("Add or remove language packs").performClick()
            await("Korean")
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(25)
            await("Also Swedish, Norwegian Bokmål, Norwegian Nynorsk, Danish, Icelandic, Afrikaans")
            back()
            await("Glass effects")
            compose.onNodeWithText("Open-source licenses").performScrollTo().performClick()
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("TinyASR", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            back()
            await("Glass effects")
            back()
            await("Recording 99")
        }
    }
}
