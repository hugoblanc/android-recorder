package fr.hugoblanc.recorder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

sealed interface RecorderState {
    data class Idle(val error: String? = null) : RecorderState

    /**
     * [startedAt] is on the [SystemClock.elapsedRealtime] clock.
     * [silenced]: Android feeds us silence, because of a call or another app.
     */
    data class Recording(
        val file: File,
        val startedAt: Long,
        val silenced: Boolean = false,
    ) : RecorderState
}

/**
 * Owns the microphone. A foreground service, so that recording goes on with the
 * screen off or another app in front.
 */
class RecorderService : Service() {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val scope = MainScope()
    private var meter: Job? = null

    // Losing the microphone raises no error: the file just fills up with silence.
    private val silenceCallback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
            checkSilenced()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> if (recorder == null) start()
            ACTION_STOP -> finish()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        finish()
        scope.cancel()
        super.onDestroy()
    }

    private fun start() {
        try {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "recorder:recording")
                .apply { acquire(MAX_WAKE_MS) }

            val target = Recordings(this).newFile()
            file = target
            recorder = MediaRecorder(this).apply {
                record(target)
                setOnErrorListener { _, what, extra -> finish("Enregistrement interrompu ($what, $extra)") }
                prepare()
                start()
            }
            mutableState.value = RecorderState.Recording(target, SystemClock.elapsedRealtime())
            RecordWidget.refresh(this)
            recorder?.registerAudioRecordingCallback(mainExecutor, silenceCallback)
            // The microphone may already be taken when the recording starts.
            checkSilenced()
            meter = scope.launch { measureLevel() }
        } catch (e: Exception) {
            Log.e(TAG, "Could not start recording", e)
            finish("Impossible de démarrer : ${e.message}")
        }
    }

    private suspend fun measureLevel() {
        var lastSound = SystemClock.elapsedRealtime()
        var alerted = false
        while (true) {
            // Nobody looking, for instance with the screen off: measure from time to time.
            // Each measure is the loudest since the previous one, so no sound is missed.
            withTimeoutOrNull(IDLE_LEVEL_PERIOD_MS) { mutableLevel.subscriptionCount.first { it > 0 } }
            val level = recorder?.let { toLevel(it.maxAmplitude) } ?: return
            mutableLevel.tryEmit(level)

            val now = SystemClock.elapsedRealtime()
            if (level > SOUND_LEVEL) {
                lastSound = now
                if (alerted) getSystemService(NotificationManager::class.java).cancel(FORGOTTEN_ID)
                alerted = false
            } else if (!alerted && now - lastSound > FORGOTTEN_AFTER_MS) {
                getSystemService(NotificationManager::class.java).notify(FORGOTTEN_ID, forgottenAlert())
                alerted = true
            }
            delay(LEVEL_PERIOD_MS)
        }
    }

    private fun checkSilenced() {
        val current = mutableState.value as? RecorderState.Recording ?: return
        val silenced = recorder?.activeRecordingConfiguration?.isClientSilenced ?: return
        if (silenced == current.silenced) return
        Log.i(TAG, "Microphone silenced: $silenced")
        mutableState.value = current.copy(silenced = silenced)
        RecordWidget.refresh(this)
        val manager = getSystemService(NotificationManager::class.java)
        if (silenced) {
            manager.notify(ALERT_ID, silencedAlert())
        } else {
            manager.cancel(ALERT_ID)
        }
    }

    /**
     * Also sends the recording to be transcribed.
     * Safe to call twice: the second call finds nothing left to release.
     */
    private fun finish(error: String? = null) {
        var failure = error
        meter?.cancel()
        meter = null
        recorder?.let {
            it.unregisterAudioRecordingCallback(silenceCallback)
            try {
                it.stop()
                file?.let { audio -> TranscribeWorker.enqueue(this, audio) }
            } catch (e: RuntimeException) {
                // Thrown when stopped before any audio was written.
                Log.w(TAG, "Recorder stopped without a valid file", e)
                failure = failure ?: "Enregistrement trop court"
            }
            it.release()
        }
        recorder = null
        // Whatever holds audio is kept, even after an error.
        file?.let { if (it.length() == 0L) it.delete() }
        file = null
        // Already released by the system if the recording outlasted MAX_WAKE_MS.
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null

        if (failure != null || mutableState.value is RecorderState.Recording) {
            mutableState.value = RecorderState.Idle(failure)
        }
        RecordWidget.refresh(this)
        getSystemService(NotificationManager::class.java).cancel(ALERT_ID)
        getSystemService(NotificationManager::class.java).cancel(FORGOTTEN_ID)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Enregistrement en cours", NotificationManager.IMPORTANCE_LOW),
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Enregistrement en cours")
            .setUsesChronometer(true)
            .setShowWhen(true)
            .setOngoing(true)
            .setContentIntent(openApp())
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(stopAction())
            .build()
    }

    private fun silencedAlert(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(ALERT_CHANNEL_ID, "Micro coupé", NotificationManager.IMPORTANCE_HIGH),
        )
        return Notification.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Micro coupé")
            .setContentText("Un appel ou une autre app l'utilise : rien n'est enregistré.")
            .setContentIntent(openApp())
            .build()
    }

    private fun forgottenAlert(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(FORGOTTEN_CHANNEL_ID, "Enregistrement oublié", NotificationManager.IMPORTANCE_HIGH),
        )
        return Notification.Builder(this, FORGOTTEN_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Toujours en réunion ?")
            .setContentText("Rien entendu depuis 10 minutes, et l'enregistrement continue.")
            .setContentIntent(openApp())
            .addAction(stopAction())
            .build()
    }

    private fun stopAction(): Notification.Action =
        Notification.Action.Builder(null as Icon?, "Arrêter", stopIntent(this)).build()

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        private const val TAG = "RecorderService"
        private const val ACTION_START = "start"
        private const val ACTION_STOP = "stop"
        private const val CHANNEL_ID = "recording"
        private const val ALERT_CHANNEL_ID = "silenced"
        private const val NOTIFICATION_ID = 1
        private const val ALERT_ID = 2
        private const val FORGOTTEN_ID = 3
        private const val FORGOTTEN_CHANNEL_ID = "forgotten"
        private const val FORGOTTEN_AFTER_MS = 10 * 60 * 1000L

        /** About -40 dB: above a quiet room, below someone talking. */
        private const val SOUND_LEVEL = 0.3f
        private const val LEVEL_PERIOD_MS = 50L
        private const val IDLE_LEVEL_PERIOD_MS = 30_000L
        private const val MAX_WAKE_MS = 12 * 60 * 60 * 1000L

        private val mutableState = MutableStateFlow<RecorderState>(RecorderState.Idle())
        val state: StateFlow<RecorderState> = mutableState.asStateFlow()

        private val mutableLevel =
            MutableSharedFlow<Float>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

        /** What the microphone hears while recording, from 0 (silence) to 1. */
        val level: Flow<Float> = mutableLevel

        private fun intent(context: Context, action: String) =
            Intent(context, RecorderService::class.java).setAction(action)

        /** Must be called while the app is visible: Android refuses the microphone otherwise. */
        fun start(context: Context) {
            context.startForegroundService(intent(context, ACTION_START))
        }

        fun stopIntent(context: Context): PendingIntent =
            PendingIntent.getService(context, 0, intent(context, ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)

        fun stop(context: Context) {
            context.startService(intent(context, ACTION_STOP))
        }
    }
}

/** What to record and how, for meetings and dictations alike. */
fun MediaRecorder.record(target: File) {
    setAudioSource(MediaRecorder.AudioSource.MIC)
    // Ogg/Opus: accepted by the Mistral API, unlike Android's usual M4A.
    setOutputFormat(MediaRecorder.OutputFormat.OGG)
    setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
    setAudioChannels(1)
    setAudioSamplingRate(48_000)
    setAudioEncodingBitRate(32_000)
    setOutputFile(target)
}
