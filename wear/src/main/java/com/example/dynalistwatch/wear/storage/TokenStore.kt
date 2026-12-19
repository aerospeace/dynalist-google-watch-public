package com.example.dynalistwatch.wear.storage

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "watch_prefs")

data class WatchAuthorization(
    val serverUrl: String,
    val accessToken: String,
    val expiresAtEpochMs: Long
) {
    val isConfigured: Boolean get() = serverUrl.isNotBlank() && accessToken.isNotBlank()
}

class TokenStore(private val context: Context) {
    private val serverUrlKey = stringPreferencesKey("server_url")
    private val accessTokenKey = stringPreferencesKey("oauth_access_token")
    private val expiresAtKey = androidx.datastore.preferences.core.longPreferencesKey("oauth_expires_at")

    val authorizationFlow: Flow<WatchAuthorization> = context.dataStore.data.map { prefs ->
        WatchAuthorization(
            prefs[serverUrlKey].orEmpty(),
            prefs[accessTokenKey].orEmpty(),
            prefs[expiresAtKey] ?: 0L
        )
    }

    suspend fun getAuthorization(): WatchAuthorization = authorizationFlow.first()

    suspend fun setAuthorization(authorization: WatchAuthorization) {
        context.dataStore.edit { prefs ->
            prefs[serverUrlKey] = authorization.serverUrl
            prefs[accessTokenKey] = authorization.accessToken
            prefs[expiresAtKey] = authorization.expiresAtEpochMs
            prefs.remove(stringPreferencesKey("dynalist_token"))
        }
    }

    suspend fun clear() {
        context.dataStore.edit { prefs ->
            prefs.remove(serverUrlKey)
            prefs.remove(accessTokenKey)
            prefs.remove(expiresAtKey)
            prefs.remove(stringPreferencesKey("dynalist_token"))
        }
    }
}
