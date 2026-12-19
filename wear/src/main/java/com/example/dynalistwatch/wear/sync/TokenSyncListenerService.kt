package com.example.dynalistwatch.wear.sync

import com.example.dynalistwatch.wear.DynalistConfig
import com.example.dynalistwatch.wear.storage.TokenStore
import com.example.dynalistwatch.wear.storage.WatchAuthorization
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class TokenSyncListenerService : WearableListenerService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        val tokenStore = TokenStore(this)

        for (event in dataEvents) {
            val item = event.dataItem
            if (event.type == DataEvent.TYPE_CHANGED && item.uri.path == DynalistConfig.AUTH_PATH) {
                val dataMap = DataMapItem.fromDataItem(item).dataMap
                val authorization = WatchAuthorization(
                    dataMap.getString("server_url").orEmpty().trimEnd('/'),
                    dataMap.getString("access_token").orEmpty().trim(),
                    dataMap.getLong("expires_at", 0L)
                )
                serviceScope.launch {
                    if (authorization.isConfigured) {
                        tokenStore.setAuthorization(authorization)
                        InboxRefreshScheduler.refreshNow(applicationContext)
                    } else {
                        tokenStore.clear()
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
