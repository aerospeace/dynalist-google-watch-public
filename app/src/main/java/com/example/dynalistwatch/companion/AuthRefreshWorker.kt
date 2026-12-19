package com.example.dynalistwatch.companion

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

class AuthRefreshWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val manager = OAuthManager(applicationContext)
        return try {
            val authorization = manager.freshAuthorization()
            TokenSyncClient(applicationContext).pushAuthorization(
                authorization.serverUrl,
                authorization.accessToken,
                authorization.expiresAtEpochMs
            )
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        } finally {
            manager.close()
        }
    }
}

object AuthRefreshScheduler {
    private const val WORK_NAME = "dynalist_oauth_refresh"

    fun schedule(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<AuthRefreshWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}
