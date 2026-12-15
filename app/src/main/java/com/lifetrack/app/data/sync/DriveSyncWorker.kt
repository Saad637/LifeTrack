package com.lifetrack.app.data.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lifetrack.app.LifeTrackApp
import java.util.concurrent.TimeUnit

/** Backs up to Google Drive once a day (and shortly after changes when requested) while sync is on. */
class DriveSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as LifeTrackApp).container
        return try {
            c.driveSync.syncInBackground()
            Result.success()
        } catch (e: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val PERIODIC = "lifetrack-drive-sync"
        private const val SOON = "lifetrack-drive-sync-soon"
        private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) {
                wm.cancelUniqueWork(PERIODIC); wm.cancelUniqueWork(SOON); return
            }
            wm.enqueueUniquePeriodicWork(
                PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<DriveSyncWorker>(24, TimeUnit.HOURS).setConstraints(network).build()
            )
        }

        /** Debounced sync: called when the app goes to the background so the latest data reaches Drive. */
        fun syncSoon(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                SOON, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<DriveSyncWorker>().setConstraints(network).setInitialDelay(30, TimeUnit.SECONDS).build()
            )
        }
    }
}
