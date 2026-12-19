package com.example.dynalistwatch.companion

import android.content.Context
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await

class TokenSyncClient(private val context: Context) {
    suspend fun pushAuthorization(serverUrl: String, accessToken: String, expiresAtEpochMs: Long) {
        val request = PutDataMapRequest.create(DynalistConfig.AUTH_PATH).apply {
            dataMap.putString("server_url", serverUrl)
            dataMap.putString("access_token", accessToken)
            dataMap.putLong("expires_at", expiresAtEpochMs)
            dataMap.putLong("updated_at", System.currentTimeMillis())
        }.asPutDataRequest().setUrgent()

        Wearable.getDataClient(context).putDataItem(request).await()
    }

    suspend fun clearAuthorization() = pushAuthorization("", "", 0L)
}
