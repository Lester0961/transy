package app.transy.record

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.IBinder
import app.transy.MainActivity
import app.transy.R
import app.transy.TransyApp
import app.transy.data.Recording
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Keeps recording and finalizing alive with the screen off. */
class RecordingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var jobs = 0
    private var busy = false

    private val app get() = application as TransyApp

    private val focus by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            // A phone call takes audio focus; pause for it and carry on afterwards.
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) app.recorder.setPaused(true)
                if (change == AudioManager.AUDIOFOCUS_GAIN) app.recorder.setPaused(false)
            }
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> start(intent.getStringExtra(LANGUAGE)!!)
            ACTION_PAUSE -> app.recorder.togglePause()
            ACTION_STOP -> app.recorder.stop()
        }
        if (jobs == 0) stopSelf()
        return START_NOT_STICKY
    }

    private fun start(language: String) {
        startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        if (busy) return
        busy = true
        jobs++
        val audio = getSystemService(AudioManager::class.java)
        audio.requestAudioFocus(focus)
        scope.launch {
            var recording: Recording? = null
            try {
                recording = app.library.create(language)
                app.recorder.record(recording, app.audioSource())
            } finally {
                busy = false
                audio.abandonAudioFocusRequest(focus)
                try {
                    recording?.let { app.recorder.finalize(it.id) }
                } finally {
                    if (--jobs == 0) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        }
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.recording), NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(this, 1, intent(this, ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(getString(R.string.recording))
            .setContentIntent(open)
            .setOngoing(true)
            .setUsesChronometer(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.stop), stop).build())
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "recording"
        private const val NOTIFICATION = 1
        private const val LANGUAGE = "language"
        private const val ACTION_START = "app.transy.START"
        private const val ACTION_PAUSE = "app.transy.PAUSE"
        private const val ACTION_STOP = "app.transy.STOP"

        private fun intent(context: Context, action: String) =
            Intent(context, RecordingService::class.java).setAction(action)

        fun start(context: Context, language: String) {
            context.startForegroundService(intent(context, ACTION_START).putExtra(LANGUAGE, language))
        }

        fun togglePause(context: Context) {
            context.startService(intent(context, ACTION_PAUSE))
        }

        fun stop(context: Context) {
            context.startService(intent(context, ACTION_STOP))
        }
    }
}
