package com.personal.lifeos.sync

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
import com.personal.lifeos.LifeOsApp
import java.util.concurrent.TimeUnit

class SupabaseSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? LifeOsApp ?: return Result.failure()
        if (!app.preferences.supabaseConfigured.value || !app.preferences.autoCloudSyncEnabled.value) {
            return Result.success()
        }
        val res = SupabaseSyncManager.syncNow(app)
        return if (res.isSuccess) Result.success() else Result.retry()
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "life_os_supabase_periodic_sync"
        private const val ONESHOT_WORK_NAME = "life_os_supabase_mutation_sync"

        fun schedulePeriodic(context: Context) {
            val app = context.applicationContext as? LifeOsApp ?: return
            if (!app.preferences.supabaseConfigured.value || !app.preferences.autoCloudSyncEnabled.value) {
                cancelPeriodic(context)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<SupabaseSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                req
            )
        }

        fun enqueueDebouncedOneShot(context: Context) {
            val app = context.applicationContext as? LifeOsApp ?: return
            if (!app.preferences.supabaseConfigured.value || !app.preferences.autoCloudSyncEnabled.value) {
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = OneTimeWorkRequestBuilder<SupabaseSyncWorker>()
                .setInitialDelay(4, TimeUnit.SECONDS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                ONESHOT_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                req
            )
        }

        fun cancelPeriodic(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK_NAME)
        }
    }
}
