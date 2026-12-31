package app.transy

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.transy.core.Word
import app.transy.record.LiveState
import app.transy.ui.LocalReducedMotion
import app.transy.ui.RecordingScreen
import app.transy.ui.TransyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecordingScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun sentences(count: Int) = List(count) { Word("Sentence$it.", it * 1000L, it * 1000L + 500) }

    private var state by mutableStateOf(LiveState(1, 75_000, committed = sentences(40)))
    private var stops = 0

    private fun show(reduced: Boolean = false) = compose.setContent {
        CompositionLocalProvider(LocalReducedMotion provides reduced) {
            TransyTheme { RecordingScreen(state, { listOf(0.5f) }, {}, { stops++; state = state.copy(stopping = true) }) }
        }
    }

    @Test
    fun scrollingBackStopsFollowingUntilAsked() {
        show()
        compose.onNodeWithText("Sentence39.").assertIsDisplayed()
        compose.onNodeWithText("Jump to latest").assertDoesNotExist()

        compose.onNodeWithTag("live text").performTouchInput { swipeDown() }
        compose.onNodeWithText("Jump to latest").assertIsDisplayed()
        state = state.copy(committed = sentences(45))
        compose.waitForIdle()
        compose.onNodeWithText("Sentence44.").assertDoesNotExist()

        compose.onNodeWithText("Jump to latest").performClick()
        compose.onNodeWithText("Sentence44.").assertIsDisplayed()
        compose.onNodeWithText("Jump to latest").assertDoesNotExist()

        state = state.copy(committed = sentences(60))
        compose.onNodeWithText("Sentence59.").assertIsDisplayed()
    }

    @Test
    fun stopCanOnlyBePressedOnce() {
        show()
        compose.onNodeWithText("Stop").performClick()
        compose.onNodeWithText("Pause").assertIsNotEnabled()
        compose.onNodeWithText("Stop").assertDoesNotExist()
        assertEquals(1, stops)
    }

    @Test
    fun withoutAnimationsTheWaveformIsALevelBar() {
        show(reduced = true)
        compose.onNodeWithTag("level bar").assertExists()
        compose.onNodeWithTag("waveform").assertDoesNotExist()
    }
}
