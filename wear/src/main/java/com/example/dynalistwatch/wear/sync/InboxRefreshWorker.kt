package com.example.dynalistwatch.wear.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.dynalistwatch.wear.data.DynalistServiceFactory
import com.example.dynalistwatch.wear.storage.TokenStore
import kotlinx.coroutines.CancellationException

class InboxRefreshWorker(context: Context, workerParams: WorkerParameters) : CoroutineWorker(context, workerParams) {
    override suspend fun doWork(): Result = try {
        val authorization = TokenStore(applicationContext).getAuthorization()
        if (!authorization.isConfigured) {
            Result.success()
        } else {
            val refreshed = DynalistServiceFactory.repository(applicationContext)
                .refreshFromNetwork(authorization)
            if (refreshed.isSuccess) Result.success() else Result.retry()
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        Result.retry()
    }
}
