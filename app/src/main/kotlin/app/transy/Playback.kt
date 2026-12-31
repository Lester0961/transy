package app.transy

import android.media.MediaPlayer
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.transy.ui.PlayerActions
import app.transy.ui.PlayerUi
import kotlinx.coroutines.delay

/** Plays [audioPath] once it is known. The position survives rotation, and so does playing. */
@Composable
fun rememberPlayback(id: Long, audioPath: String?): Pair<PlayerUi, PlayerActions> {
    val activity = LocalActivity.current
    val ui = rememberSaveable(id, saver = PlayerUi.saver { activity?.isChangingConfigurations == true }) { PlayerUi() }
    var player by remember(id) { mutableStateOf<MediaPlayer?>(null) }

    fun play() {
        val media = player ?: return
        media.playbackParams = media.playbackParams.setSpeed(ui.speed)
        media.start()
        ui.playing = true
    }

    fun seek(ms: Long) {
        player?.seekTo(ms, MediaPlayer.SEEK_CLOSEST)
        ui.positionMs = ms
    }

    DisposableEffect(audioPath) {
        if (audioPath != null) {
            val media = MediaPlayer()
            try {
                media.setDataSource(audioPath)
                media.prepare()
                media.setOnCompletionListener {
                    ui.playing = false
                    ui.positionMs = 0
                }
                player = media
                if (ui.positionMs > 0) seek(ui.positionMs)
                if (ui.playing) play()
            } catch (e: Exception) {
                Log.e("Playback", "Cannot play recording $id", e)
                media.release()
                ui.playing = false
            }
        }
        onDispose {
            player?.release()
            player = null
        }
    }
    LaunchedEffect(ui.playing) {
        while (ui.playing) {
            if (!ui.scrubbing) player?.let { ui.positionMs = it.currentPosition.toLong() }
            delay(33)
        }
    }

    val actions = remember(id) {
        PlayerActions(
            toggle = {
                if (ui.playing) {
                    player?.pause()
                    ui.playing = false
                } else {
                    play()
                }
            },
            playFrom = {
                seek(it)
                play()
            },
            seekTo = ::seek,
            cycleSpeed = {
                ui.speed = when (ui.speed) {
                    1f -> 1.5f
                    1.5f -> 2f
                    2f -> 0.75f
                    else -> 1f
                }
                if (ui.playing) play()
            },
        )
    }
    return ui to actions
}
