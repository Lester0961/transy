package app.transy.models

import android.content.Context
import android.os.SystemClock
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.transy.TransyApp
import app.transy.core.DownloadException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class DownloadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val store = (applicationContext as TransyApp).models
        val packId = inputData.getString(PACK) ?: return@withContext Result.failure()
        // Packs share files, so only one download writes at a time.
        lock.withLock {
            var finished = 0L
            var reported = 0L
            try {
                for (file in store.files(packId)) {
                    store.downloader.fetch(file, cancelled = { isStopped }) { done ->
                        val now = SystemClock.elapsedRealtime()
                        if (now - reported > 300 || done == file.size) {
                            reported = now
                            setProgressAsync(workDataOf(DONE to finished + done))
                        }
                    }
                    finished += file.size
                }
                Result.success()
            } catch (e: DownloadException) {
                if (e.reason == DownloadException.Reason.NETWORK && runAttemptCount < 5) {
                    Result.retry()
                } else {
                    Result.failure(workDataOf(REASON to e.reason.name))
                }
            }
        }
    }

    companion object {
        const val PACK = "pack"
        const val DONE = "done"
        const val REASON = "reason"
        private val lock = Mutex()
    }
}
