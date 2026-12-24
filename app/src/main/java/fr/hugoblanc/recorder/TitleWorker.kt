package fr.hugoblanc.recorder

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException

/** Gives a title to every transcript without one. Apart from the transcription, which must not fail with it. */
class TitleWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val apiKey = ApiKey(applicationContext).read() ?: return@withContext Result.failure()
        val recordings = Recordings(applicationContext)
        recordings.untitled().forEach { audio ->
            val text = recordings.transcript(audio)?.text.orEmpty()
            if (text.isEmpty()) return@forEach
            try {
                recordings.suggestTitle(audio, MistralClient().title(text, apiKey))
            } catch (e: RejectedException) {
                // The date is shown instead. The next opening of the app tries again.
                Log.w(TAG, "No title for ${audio.name}: ${e.javaClass.simpleName}")
            } catch (e: JSONException) {
                // Its message would quote the answer.
                Log.w(TAG, "Unexpected answer for ${audio.name}: ${e.javaClass.simpleName}")
            } catch (e: IOException) {
                Log.w(TAG, "Attempt $runAttemptCount failed", e)
                return@withContext if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
            }
        }
        Result.success()
    }

    companion object {
        private const val TAG = "TitleWorker"
        private const val NAME = "titles"
        private const val MAX_RETRIES = 5

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<TitleWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
