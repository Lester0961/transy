package app.transy

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.DarkMode
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.Locales
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.then
import androidx.compose.ui.text.intl.LocaleList
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.transy.core.Segment
import app.transy.core.Word
import app.transy.data.Recording
import app.transy.data.RecordingState
import app.transy.models.ModelState
import app.transy.record.LiveState
import app.transy.ui.HomeScreen
import app.transy.ui.LanguagesScreen
import app.transy.ui.OnboardingScreen
import app.transy.ui.PackUi
import app.transy.ui.PlayerActions
import app.transy.ui.PlayerUi
import app.transy.ui.RecordingScreen
import app.transy.ui.SettingsScreen
import app.transy.ui.TranscriptScreen
import app.transy.ui.TransyTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Every screen with sample data, in light, dark, Korean and 200% text. The images are reviewed by a person. */
@RunWith(AndroidJUnit4::class)
class ScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val words = listOf("We'll", "move", "the", "date", "to", "Friday.")
        .mapIndexed { i, text -> Word(text, i * 400L, i * 400L + 350) }
    private val segments = listOf(
        Segment(1, 0, 2400, "We'll move the date to Friday.", words),
        Segment(2, 47_000, 52_000, "Ana will call the venue and confirm how many chairs we need."),
        Segment(3, 70_000, 74_000, "회의 장소는 다음 주에 다시 확인하겠습니다."),
    )
    // Enough text to run beneath the glass.
    private val live = LiveState(
        1, 75_000, language = "en",
        committed = List(9) { round ->
            "We'll move the date to Friday. Ana will call the venue and ask about chairs. 회의 장소는 다음 주에 확인하겠습니다."
                .split(' ').mapIndexed { i, text -> Word(text, round * 9_000L + i * 400, round * 9_000L + i * 400 + 350) }
        }.flatten(),
        partial = listOf(Word("and then we", 90_000, 90_400)),
    )
    private val levels = List(48) { (0.5f + 0.45f * kotlin.math.sin(it * 0.9f)) * if (it % 13 < 3) 0.05f else 1f }
    private val recordings = listOf(
        Recording(1, "Team meeting", "en", 0, 724_000, state = RecordingState.READY),
        Recording(2, "한국어 수업", "ko", 0, 2_890_000, state = RecordingState.READY),
    )
    private val packs = listOf(
        PackUi("en-ru-uk", "English, Russian, Ukrainian", 36_052_657, ModelState.Ready),
        PackUi("ko", "Korean", 40_423_368, ModelState.Downloading(0.4f)),
        PackUi("ja", "Japanese", 41_415_874, ModelState.Missing),
    )

    private val screens: Map<String, @androidx.compose.runtime.Composable () -> Unit> = mapOf(
        "first-launch" to { OnboardingScreen(packs.take(2), {}, {}) },
        "home" to { HomeScreen(recordings, "en", listOf("en", "ko"), {}, {}, {}, {}) },
        "recording" to {
            RecordingScreen(live, { levels }, {}, {})
        },
        "recording-paused" to { RecordingScreen(live.copy(paused = true), { levels }, {}, {}) },
        "recording-saving" to { RecordingScreen(live.copy(stopping = true), { levels }, {}, {}) },
        "recording-glass-off" to {
            TransyTheme(glass = false) { RecordingScreen(live, { levels }, {}, {}) }
        },
        "transcript" to {
            TranscriptScreen(
                recordings[0], segments, null, PlayerUi(positionMs = 900, playing = true),
                PlayerActions({}, {}, {}, {}), {}, {}, {}, {},
            )
        },
        "languages" to { LanguagesScreen(packs, {}, {}, {}) },
        "settings" to { SettingsScreen(118_000_000, {}, {}) },
    )

    @Test
    fun captureEveryScreen() {
        var screen by mutableStateOf(screens.keys.first())
        var variant by mutableStateOf(DeviceConfigurationOverride.DarkMode(false))
        compose.setContent {
            DeviceConfigurationOverride(variant) { TransyTheme { screens.getValue(screen)() } }
        }
        val light = DeviceConfigurationOverride.DarkMode(false)
        val variants = mapOf(
            "light" to light,
            "dark" to DeviceConfigurationOverride.DarkMode(true),
            "korean" to (light then DeviceConfigurationOverride.Locales(LocaleList("ko-KR"))),
            "large-text" to (light then DeviceConfigurationOverride.FontScale(2f)),
        )
        for (name in screens.keys) {
            for ((label, override) in variants) {
                screen = name
                variant = override
                compose.waitForIdle()
                val image: Bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
                saveScreenshot("$name-$label", image)
            }
        }
    }
}
