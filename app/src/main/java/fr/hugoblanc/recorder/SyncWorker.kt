package fr.hugoblanc.recorder

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Sends the Mac every transcript it does not have yet. Tries again until the Mac is reachable. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val mac = MacLink.read(applicationContext) ?: return@withContext Result.success()
        val permission = applicationContext.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK)
        if (permission != PackageManager.PERMISSION_GRANTED) {
            return@withContext failure("Android bloque l'accès au réseau local : relance scripts/pair-mac.sh")
        }
        val recordings = Recordings(applicationContext)
        try {
            recordings.unsent().forEach { audio -> recordings.send(audio, mac::send) }
            Result.success()
        } catch (e: RejectedException) {
            failure(e.message)
        } catch (e: IOException) {
            Log.i(TAG, "Mac not reachable, attempt $runAttemptCount", e)
            Result.retry()
        }
    }

    private fun failure(message: String?) = Result.failure(workDataOf(KEY_ERROR to message))

    companion object {
        private const val TAG = "SyncWorker"
        private const val NAME = "mac"
        private const val KEY_ERROR = "error"

        /** Starts over at once, even while waiting for the next attempt. */
        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, Duration.ofMinutes(5))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request)
        }

        fun status(context: Context): Flow<SyncStatus> =
            WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(NAME).map { infos ->
                val info = infos.lastOrNull()
                when {
                    info?.state == WorkInfo.State.FAILED -> SyncStatus.Failed(info.outputData.getString(KEY_ERROR))
                    info == null || info.state.isFinished -> SyncStatus.Done
                    else -> SyncStatus.Waiting
                }
            }
    }
}

sealed interface SyncStatus {
    data object Done : SyncStatus
    data object Waiting : SyncStatus
    data class Failed(val error: String?) : SyncStatus
}
