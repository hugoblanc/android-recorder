package fr.hugoblanc.recorder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONException

/** Sends one recording to Mistral. Waits for the network, and survives the app being closed. */
class TranscribeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val audio = File(inputData.getString(KEY_AUDIO)!!)
        val apiKey = ApiKey(applicationContext).read() ?: return failure("Clé Mistral manquante")
        try {
            // Past ten minutes, Android stops a worker that is not in the foreground.
            setForeground(foregroundInfo())
        } catch (e: IllegalStateException) {
            // Refused to a retry that starts in the background: try within ten minutes.
            Log.w(TAG, "Running without a foreground service", e)
        }
        return try {
            withContext(Dispatchers.IO) {
                val transcript = MistralClient().transcribe(
                    audio = audio,
                    apiKey = apiKey,
                    voices = Voices(applicationContext).toSend(),
                    vocabulary = Vocabulary(applicationContext).read(),
                )
                Recordings(applicationContext).saveTranscript(audio, transcript)
                TitleWorker.enqueue(applicationContext)
            }
            Result.success()
        } catch (e: RejectedException) {
            failure(e.message)
        } catch (e: JSONException) {
            // Its message would quote the transcript.
            Log.e(TAG, "Unexpected answer: ${e.javaClass.simpleName}")
            failure("Réponse de Mistral illisible")
        } catch (e: IOException) {
            Log.w(TAG, "Attempt $runAttemptCount failed", e)
            if (runAttemptCount < MAX_RETRIES) Result.retry() else failure("Envoi impossible : ${e.message}")
        }
    }

    private fun failure(message: String?) = Result.failure(workDataOf(KEY_ERROR to message))

    private fun foregroundInfo(): ForegroundInfo {
        applicationContext.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Transcription", NotificationManager.IMPORTANCE_LOW),
        )
        val notification = Notification.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Transcription en cours")
            .setOngoing(true)
            .build()
        // One notification per recording: two can be transcribed at once.
        return ForegroundInfo(id.hashCode(), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        private const val TAG = "TranscribeWorker"
        private const val CHANNEL_ID = "transcription"
        private const val KEY_AUDIO = "audio"
        private const val KEY_ERROR = "error"
        private const val MAX_RETRIES = 5

        /** Does nothing if this recording is already waiting or being sent. */
        fun enqueue(context: Context, audio: File) {
            val request = OneTimeWorkRequestBuilder<TranscribeWorker>()
                .setInputData(workDataOf(KEY_AUDIO to audio.path))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(audio.name, ExistingWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context, audio: File) {
            WorkManager.getInstance(context).cancelUniqueWork(audio.name)
        }

        fun status(context: Context, audio: File): Flow<TranscriptionStatus> =
            WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(audio.name).map { infos ->
                val info = infos.lastOrNull()
                when (info?.state) {
                    WorkInfo.State.RUNNING -> TranscriptionStatus.Running
                    WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> TranscriptionStatus.Waiting
                    WorkInfo.State.FAILED -> TranscriptionStatus.Failed(info.outputData.getString(KEY_ERROR))
                    // Success is read from the transcript file, the only lasting proof.
                    else -> TranscriptionStatus.None
                }
            }
    }
}

sealed interface TranscriptionStatus {
    data object None : TranscriptionStatus
    data object Waiting : TranscriptionStatus
    data object Running : TranscriptionStatus
    data class Failed(val error: String?) : TranscriptionStatus
}
