package com.example.dynalistwatch.companion

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "companion_prefs")

data class StoredAuthorization(
    val serverUrl: String,
    val authStateJson: String
)

class TokenStore(private val context: Context) {
    private val serverUrlKey = stringPreferencesKey("server_url")
    private val authStateKey = stringPreferencesKey("oauth_auth_state")
    private val pendingServerUrlKey = stringPreferencesKey("pending_server_url")

    val authorizationFlow: Flow<StoredAuthorization?> = context.dataStore.data.map { prefs ->
        val serverUrl = prefs[serverUrlKey].orEmpty()
        val authState = prefs[authStateKey].orEmpty()
        if (serverUrl.isBlank() || authState.isBlank()) null
        else StoredAuthorization(serverUrl, authState)
    }

    val pendingServerUrlFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[pendingServerUrlKey].orEmpty()
    }

    suspend fun save(serverUrl: String, authStateJson: String) {
        context.dataStore.edit { prefs ->
            prefs[serverUrlKey] = serverUrl
            prefs[authStateKey] = authStateJson
            prefs.remove(pendingServerUrlKey)
            prefs.remove(stringPreferencesKey("dynalist_token"))
        }
    }

    suspend fun savePendingServerUrl(serverUrl: String) {
        context.dataStore.edit { prefs -> prefs[pendingServerUrlKey] = serverUrl }
    }

    suspend fun clearPendingServerUrl() {
        context.dataStore.edit { prefs -> prefs.remove(pendingServerUrlKey) }
    }

    suspend fun clear() {
        context.dataStore.edit { prefs ->
            prefs.remove(serverUrlKey)
            prefs.remove(authStateKey)
            prefs.remove(pendingServerUrlKey)
            prefs.remove(stringPreferencesKey("dynalist_token"))
        }
    }
}
