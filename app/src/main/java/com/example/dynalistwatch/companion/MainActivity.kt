package com.example.dynalistwatch.companion

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.openid.appauth.AuthState

private data class CompanionUiState(
    val serverUrl: String = "",
    val connected: Boolean = false,
    val busy: Boolean = false,
    val status: String? = null
)

class MainActivity : ComponentActivity() {
    private lateinit var tokenStore: TokenStore
    private lateinit var syncClient: TokenSyncClient
    private lateinit var oauthManager: OAuthManager
    private val uiState = MutableStateFlow(CompanionUiState())

    private val authorizationLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            lifecycleScope.launch {
                uiState.update { it.copy(busy = true, status = "Completing sign-in…") }
                try {
                    val authorization = oauthManager.completeAuthorization(result.data ?: Intent())
                    syncAuthorization(authorization)
                    AuthRefreshScheduler.schedule(applicationContext)
                    uiState.update {
                        it.copy(
                            serverUrl = authorization.serverUrl,
                            connected = true,
                            busy = false,
                            status = "Signed in with Authelia. Access was synced to the paired watch."
                        )
                    }
                    Toast.makeText(this@MainActivity, "Signed in and synced", Toast.LENGTH_SHORT).show()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    uiState.update {
                        it.copy(busy = false, status = error.message ?: "Authorization failed.")
                    }
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tokenStore = TokenStore(applicationContext)
        syncClient = TokenSyncClient(applicationContext)
        oauthManager = OAuthManager(applicationContext, tokenStore)

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val state by uiState.collectAsStateWithLifecycle()
                    CompanionScreen(state, ::startSignIn, ::refreshAndSync, ::disconnect)
                }
            }
        }

        lifecycleScope.launch {
            tokenStore.authorizationFlow.first()?.let { stored ->
                val authorized = runCatching {
                    AuthState.jsonDeserialize(stored.authStateJson).isAuthorized
                }.getOrDefault(false)
                uiState.value = CompanionUiState(stored.serverUrl, authorized)
                if (authorized) {
                    AuthRefreshScheduler.schedule(applicationContext)
                    refreshAndSync()
                }
            }
        }
    }

    private fun startSignIn(rawServerUrl: String) {
        lifecycleScope.launch {
            uiState.update {
                it.copy(serverUrl = rawServerUrl, busy = true, status = "Discovering Authelia…")
            }
            try {
                val intent = oauthManager.createAuthorizationIntent(rawServerUrl)
                uiState.update { it.copy(busy = false, status = "Continue in your browser.") }
                authorizationLauncher.launch(intent)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                uiState.update {
                    it.copy(busy = false, status = error.message ?: "Could not start sign-in.")
                }
            }
        }
    }

    private fun refreshAndSync() {
        lifecycleScope.launch {
            uiState.update { it.copy(busy = true, status = "Refreshing access and syncing watch…") }
            try {
                val authorization = oauthManager.freshAuthorization()
                syncAuthorization(authorization)
                uiState.update {
                    it.copy(
                        serverUrl = authorization.serverUrl,
                        connected = true,
                        busy = false,
                        status = "Access is current and synced to the paired watch."
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                uiState.update {
                    it.copy(
                        connected = false,
                        busy = false,
                        status = "${error.message ?: "Refresh failed"} Sign in again if this continues."
                    )
                }
            }
        }
    }

    private fun disconnect() {
        lifecycleScope.launch {
            uiState.update { it.copy(busy = true, status = "Disconnecting…") }
            try {
                tokenStore.clear()
                syncClient.clearAuthorization()
                AuthRefreshScheduler.cancel(applicationContext)
                uiState.value = CompanionUiState(
                    status = "Disconnected locally and cleared the watch session."
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                uiState.update {
                    it.copy(busy = false, status = error.message ?: "Could not disconnect.")
                }
            }
        }
    }

    private suspend fun syncAuthorization(authorization: FreshAuthorization) {
        syncClient.pushAuthorization(
            authorization.serverUrl,
            authorization.accessToken,
            authorization.expiresAtEpochMs
        )
    }

    override fun onDestroy() {
        oauthManager.close()
        super.onDestroy()
    }
}

@Composable
private fun CompanionScreen(
    state: CompanionUiState,
    onSignIn: (String) -> Unit,
    onSync: () -> Unit,
    onDisconnect: () -> Unit
) {
    var serverUrl by remember { mutableStateOf(state.serverUrl) }
    LaunchedEffect(state.serverUrl) {
        if (state.serverUrl.isNotBlank()) serverUrl = state.serverUrl
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Dynalist Companion", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Enter your Dynalist Toolkit URL. Sign-in opens Authelia in the browser and uses " +
                "authorization code with PKCE; no Dynalist API token is entered or stored."
        )
        OutlinedTextField(
            value = serverUrl,
            onValueChange = { serverUrl = it },
            enabled = !state.busy,
            singleLine = true,
            label = { Text("Toolkit URL") },
            placeholder = { Text("https://dynalist.example.com") },
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            onClick = { onSignIn(serverUrl) },
            enabled = !state.busy && serverUrl.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (state.connected) "Sign in again" else "Sign in with Authelia")
        }
        if (state.connected) {
            Button(onClick = onSync, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                Text("Refresh and sync watch")
            }
            TextButton(onClick = onDisconnect, enabled = !state.busy) { Text("Disconnect") }
        }
        if (state.busy) Text("Working…")
        state.status?.let { Text(it) }
    }
}
