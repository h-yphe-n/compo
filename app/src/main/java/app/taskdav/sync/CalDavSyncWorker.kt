package app.taskdav.sync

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
import app.taskdav.TaskDavApp
import app.taskdav.data.SyncSettings
import java.util.concurrent.TimeUnit

class CalDavSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as TaskDavApp
        return try {
            runCatching { app.refreshFeeds() }
            if (!app.repository.isCalDavMode() || !app.repository.accountConfigured()) {
                return Result.success()
            }
            app.repository.syncNow(onlyIfChanged = true)
            app.notifyWidgetsChanged()
            Result.success()
        } catch (e: Exception) {
            app.accountStore.setLastSync(
                System.currentTimeMillis(),
                "Sync failed: ${e.message ?: e.javaClass.simpleName}",
            )
            Result.retry()
        }
    }

    companion object {
        const val UNIQUE_PERIODIC = "taskdav_periodic_sync"
        const val UNIQUE_ONCE = "taskdav_once_sync"

        private fun constraints(context: Context): Constraints {
            val wifiOnly = SyncSettings(context).wifiOnly()
            return Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .build()
        }

        /** (Re)schedules the periodic sync from the saved interval / Wi-Fi settings. */
        fun enqueuePeriodic(context: Context) {
            val minutes = SyncSettings(context).intervalMinutes()
            val wm = WorkManager.getInstance(context)
            if (minutes <= 0) {
                wm.cancelUniqueWork(UNIQUE_PERIODIC)
                return
            }
            val request = PeriodicWorkRequestBuilder<CalDavSyncWorker>(minutes.toLong(), TimeUnit.MINUTES)
                .setConstraints(constraints(context))
                .build()
            wm.enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        fun enqueueNow(context: Context) {
            val app = context.applicationContext
            if (app is TaskDavApp && !app.repository.isCalDavMode()) return
            val request = OneTimeWorkRequestBuilder<CalDavSyncWorker>()
                .setConstraints(constraints(context))
                .build()
            // APPEND_OR_REPLACE: don't cancel an in-flight sync (REPLACE could drop a push)
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_ONCE,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )
        }

        fun cancelAll(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(UNIQUE_ONCE)
            wm.cancelUniqueWork(UNIQUE_PERIODIC)
        }
    }
}
