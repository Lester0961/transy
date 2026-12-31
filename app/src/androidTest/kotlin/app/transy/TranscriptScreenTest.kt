package app.transy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.transy.core.Segment
import app.transy.core.Word
import app.transy.data.Recording
import app.transy.data.RecordingState
import app.transy.ui.PlayerActions
import app.transy.ui.PlayerUi
import app.transy.ui.TranscriptScreen
import app.transy.ui.TransyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TranscriptScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val recording = Recording(1, "Meeting", "en", 0, 100_000, state = RecordingState.READY)
    private val segments = List(50) {
        Segment(it + 1L, it * 2_000L, it * 2_000L + 1_900, "Line$it.", listOf(Word("Line$it.", it * 2_000L, it * 2_000L + 1_900)))
    }
    private val player = PlayerUi()
    private val seeks = mutableListOf<Long>()
    private var compositions = 0

    @Composable
    private fun Screen(player: PlayerUi, peaks: List<Float>? = List(160) { 0.5f }) = TransyTheme {
        val actions = PlayerActions(
            toggle = { player.playing = !player.playing },
            playFrom = {
                player.positionMs = it
                player.playing = true
            },
            seekTo = {
                seeks += it
                player.positionMs = it
            },
            cycleSpeed = {},
        )
        TranscriptScreen(recording, segments, peaks, null, player, actions, {}, {}, {}, {})
        SideEffect { compositions++ }
    }

    @Test
    fun tappingAndDraggingTheWaveformSeeksOnce() {
        compose.setContent { Screen(player) }
        compose.onNodeWithTag("scrubber").performTouchInput { down(Offset(width * 0.5f, centerY)); up() }
        assertEquals(50_000.0, seeks.single().toDouble(), 1_000.0)

        compose.onNodeWithTag("scrubber").performTouchInput {
            down(Offset(width * 0.1f, centerY))
            repeat(5) { moveBy(Offset(width * 0.12f, 0f)) }
            up()
        }
        assertEquals(2, seeks.size)
        assertEquals(70_000.0, seeks.last().toDouble(), 3_000.0)
    }

    @Test
    fun talkBackCanMoveThePosition() {
        compose.setContent { Screen(player, peaks = null) }
        compose.onNodeWithTag("scrubber").performSemanticsAction(SemanticsActions.SetProgress) { it(30_000f) }
        assertEquals(listOf(30_000L), seeks)
    }

    @Test
    fun followsPlaybackUntilTheReaderScrolls() {
        compose.setContent { Screen(player) }
        compose.onNodeWithContentDescription("Play").performClick()
        player.positionMs = 60_500
        compose.waitForIdle()
        compose.onNodeWithText("Line30.").assertIsDisplayed()

        compose.onNodeWithTag("transcript").performTouchInput { swipeUp() }
        compose.onNodeWithText("Follow playback").assertIsDisplayed()
        player.positionMs = 2_500
        compose.waitForIdle()
        compose.onNodeWithText("Line1.").assertDoesNotExist()

        compose.onNodeWithText("Follow playback").performClick()
        compose.onNodeWithText("Line1.").assertIsDisplayed()
    }

    @Test
    fun playbackDoesNotRebuildTheScreen() {
        compose.setContent { Screen(player) }
        compose.onNodeWithContentDescription("Play").performClick()
        compose.waitForIdle()
        val before = compositions
        for (ms in 0L..5_000L step 100) {
            player.positionMs = ms
            compose.waitForIdle()
        }
        assertEquals(before, compositions)
    }

    @Test
    fun thePositionSurvivesRotation() {
        val restoration = StateRestorationTester(compose)
        var restored by mutableStateOf<PlayerUi?>(null)
        restoration.setContent {
            val saved = rememberSaveable(saver = PlayerUi.saver { true }) { PlayerUi() }
            restored = saved
            Screen(saved)
        }
        restored!!.positionMs = 42_000
        restored!!.playing = true
        val before = restored
        restoration.emulateSavedInstanceStateRestore()
        assertTrue(before !== restored)
        assertEquals(42_000L, restored!!.positionMs)
        assertTrue(restored!!.playing)
    }
}
