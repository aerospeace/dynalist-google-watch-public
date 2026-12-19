package com.example.dynalistwatch.companion

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class FreshAuthorization(
    val serverUrl: String,
    val accessToken: String,
    val expiresAtEpochMs: Long
)

class OAuthManager(
    context: Context,
    private val store: TokenStore = TokenStore(context.applicationContext)
) : AutoCloseable {
    private val service = AuthorizationService(context.applicationContext)

    suspend fun createAuthorizationIntent(rawServerUrl: String): Intent {
        val serverUrl = normalizeServerUrl(rawServerUrl)
        val resource = "$serverUrl/api"
        val issuer = discoverAuthorizationServer(serverUrl, resource)
        val configuration = fetchConfiguration(issuer)
        val request = AuthorizationRequest.Builder(
            configuration,
            DynalistConfig.CLIENT_ID,
            ResponseTypeValues.CODE,
            Uri.parse(DynalistConfig.REDIRECT_URI)
        )
            .setScopes("openid", "profile", "offline_access", DynalistConfig.API_SCOPE)
            .setAdditionalParameters(oauthResourceParameters(resource))
            .build()

        store.savePendingServerUrl(serverUrl)
        return service.getAuthorizationRequestIntent(request)
    }

    suspend fun completeAuthorization(intent: Intent): FreshAuthorization {
        val response = AuthorizationResponse.fromIntent(intent)
        val exception = AuthorizationException.fromIntent(intent)
        if (response == null) {
            store.clearPendingServerUrl()
            throw IllegalStateException(exception?.errorDescription ?: "Authorization was cancelled.")
        }
        val serverUrl = store.pendingServerUrlFlow.first()
        check(serverUrl.isNotBlank()) { "The pending authorization configuration was lost." }
        val resource = "$serverUrl/api"
        val state = AuthState(response, null)
        val tokenResponse = suspendCancellableCoroutine { continuation ->
            service.performTokenRequest(
                response.createTokenExchangeRequest(oauthResourceParameters(resource))
            ) { token, error ->
                if (!continuation.isActive) return@performTokenRequest
                if (token == null) {
                    continuation.resumeWithException(
                        IllegalStateException(error?.errorDescription ?: "Token exchange failed.")
                    )
                } else {
                    continuation.resume(token)
                }
            }
        }
        state.update(tokenResponse, null)
        store.save(serverUrl, state.jsonSerializeString())
        return state.toFreshAuthorization(serverUrl)
    }

    suspend fun freshAuthorization(): FreshAuthorization {
        val stored = store.authorizationFlow.first()
            ?: throw IllegalStateException("Sign in with Authelia first.")
        val state = try {
            AuthState.jsonDeserialize(stored.authStateJson)
        } catch (error: Exception) {
            throw IllegalStateException("Saved authorization is invalid. Sign in again.", error)
        }
        val resource = "${stored.serverUrl}/api"
        suspendCancellableCoroutine<Unit> { continuation ->
            state.performActionWithFreshTokens(service, oauthResourceParameters(resource)) {
                    accessToken, _, error ->
                if (!continuation.isActive) return@performActionWithFreshTokens
                if (error != null || accessToken.isNullOrBlank()) {
                    continuation.resumeWithException(
                        IllegalStateException(error?.errorDescription ?: "Access token refresh failed.")
                    )
                } else {
                    continuation.resume(Unit)
                }
            }
        }
        store.save(stored.serverUrl, state.jsonSerializeString())
        return state.toFreshAuthorization(stored.serverUrl)
    }

    private fun AuthState.toFreshAuthorization(serverUrl: String): FreshAuthorization {
        val token = accessToken ?: throw IllegalStateException("Authelia did not return an access token.")
        return FreshAuthorization(serverUrl, token, accessTokenExpirationTime ?: 0L)
    }

    private suspend fun discoverAuthorizationServer(serverUrl: String, expectedResource: String): Uri =
        withContext(Dispatchers.IO) {
            val connection = URL("$serverUrl/.well-known/oauth-protected-resource/api")
                .openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            try {
                check(connection.responseCode == 200) {
                    "Protected-resource discovery failed with HTTP ${connection.responseCode}."
                }
                val metadata = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
                check(metadata.optString("resource") == expectedResource) {
                    "The server metadata describes a different API resource."
                }
                val issuer = metadata.optJSONArray("authorization_servers")?.optString(0).orEmpty()
                val uri = Uri.parse(issuer)
                check(uri.scheme == "https" && !uri.host.isNullOrBlank()) {
                    "The server did not advertise a secure authorization server."
                }
                uri
            } finally {
                connection.disconnect()
            }
        }

    private suspend fun fetchConfiguration(issuer: Uri): AuthorizationServiceConfiguration =
        suspendCancellableCoroutine { continuation ->
            AuthorizationServiceConfiguration.fetchFromIssuer(issuer) { configuration, error ->
                if (!continuation.isActive) return@fetchFromIssuer
                if (configuration == null) {
                    continuation.resumeWithException(
                        IllegalStateException(error?.errorDescription ?: "Authelia discovery failed.")
                    )
                } else {
                    continuation.resume(configuration)
                }
            }
        }

    override fun close() = service.dispose()

    companion object {
        /**
         * RFC 8707 uses `resource`; Authelia 4.38 uses `audience` when its client
         * is configured with requested_audience_mode=explicit. Send both with
         * the same exact protected-resource URL so either server behavior mints
         * a token for the intended API and neither parameter broadens access.
         */
        internal fun oauthResourceParameters(resource: String): Map<String, String> =
            mapOf("resource" to resource, "audience" to resource)

        fun normalizeServerUrl(raw: String): String {
            val uri = java.net.URI(raw.trim())
            require(uri.scheme == "https") { "Enter an HTTPS server URL." }
            require(!uri.host.isNullOrBlank()) { "Enter a complete server URL." }
            require(uri.userInfo == null && uri.query == null && uri.fragment == null) {
                "The server URL cannot contain credentials, a query, or a fragment."
            }
            require(uri.path.isNullOrBlank() || uri.path == "/") {
                "Enter the server origin without a path."
            }
            val port = if (uri.port == -1) "" else ":${uri.port}"
            return "https://${uri.host}$port"
        }
    }
}
