package com.example.dynalistwatch.wear.sync

import android.content.Context
import androidx.work.*
import java.util.concurrent.TimeUnit

object InboxRefreshScheduler {
    private const val LEGACY_WORK_NAME = "dynalist_inbox_refresh"
    private const val PERIODIC_WORK_NAME = "dynalist_inbox_periodic_refresh"
    private const val IMMEDIATE_WORK_NAME = "dynalist_inbox_token_refresh"
    private val constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(true)
        .build()

    fun schedule(context: Context) {
        val manager = WorkManager.getInstance(context)
        manager.cancelUniqueWork(LEGACY_WORK_NAME)
        manager.enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<InboxRefreshWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .setInitialDelay(15, TimeUnit.MINUTES)
                .build()
        )
    }

    fun refreshNow(context: Context) {
        schedule(context)
        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WORK_NAME, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<InboxRefreshWorker>().setConstraints(constraints).build()
        )
    }
}
