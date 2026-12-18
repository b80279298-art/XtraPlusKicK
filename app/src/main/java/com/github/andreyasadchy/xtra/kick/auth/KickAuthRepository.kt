package com.github.andreyasadchy.xtra.kick.auth

import com.github.andreyasadchy.xtra.kick.KickConfig
import com.github.andreyasadchy.xtra.kick.api.KickApiException
import com.github.andreyasadchy.xtra.kick.model.KickTokenResponse
import com.github.andreyasadchy.xtra.kick.model.KickTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Non-secret OAuth settings. The client id is public; the client secret must never be here. */
data class KickAuthConfig(
    val clientId: String,
    val redirectUri: String,
    val scopes: List<String> = KickConfig.DEFAULT_SCOPES,
    val authorizeEndpoint: String = KickConfig.OAUTH_AUTHORIZE_URL,
) {
    fun authorizeUrl(state: String, codeChallenge: String): String =
        authorizeEndpoint.toHttpUrl().newBuilder()
            .addQueryParameter("response_type", "code")
            .addQueryParameter("client_id", clientId)
            .addQueryParameter("redirect_uri", redirectUri)
            .addQueryParameter("scope", scopes.joinToString(" "))
            .addQueryParameter("code_challenge", codeChallenge)
            .addQueryParameter("code_challenge_method", "S256")
            .addQueryParameter("state", state)
            .build()
            .toString()
}

data class KickAuthRequest(val url: String, val state: String)

/**
 * Exchanges OAuth codes and refresh tokens. Kick requires the client secret on its
 * token endpoint, so the shipped app delegates that step to a confidential backend
 * (see docs/kick-migration.md for the contract). A test or a desktop build can
 * provide another implementation.
 */
interface KickTokenExchanger {
    suspend fun exchangeCode(code: String, codeVerifier: String, redirectUri: String): KickTokenResponse
    suspend fun refresh(refreshToken: String): KickTokenResponse
    suspend fun revoke(token: String)
}

/** Talks to the companion backend that holds the Kick client secret. */
class KickBackendTokenExchanger(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    backendBaseUrl: String,
) : KickTokenExchanger {
    private val base = backendBaseUrl.trimEnd('/')

    override suspend fun exchangeCode(code: String, codeVerifier: String, redirectUri: String): KickTokenResponse =
        post(
            "/kick/oauth/token",
            ExchangeBody(
                grantType = "authorization_code",
                code = code,
                codeVerifier = codeVerifier,
                redirectUri = redirectUri,
            ),
            ExchangeBody.serializer(),
        )

    override suspend fun refresh(refreshToken: String): KickTokenResponse =
        post(
            "/kick/oauth/refresh",
            RefreshBody(grantType = "refresh_token", refreshToken = refreshToken),
            RefreshBody.serializer(),
        )

    override suspend fun revoke(token: String) {
        val request = Request.Builder()
            .url(base.toHttpUrl().newBuilder().addPathSegments("kick/oauth/revoke").build())
            .post(json.encodeToString(RevokeBody.serializer(), RevokeBody(token)).toRequestBody(JSON))
            .build()
        execute(request)
    }

    private suspend fun <T> post(path: String, body: T, serializer: kotlinx.serialization.KSerializer<T>): KickTokenResponse {
        val url: HttpUrl = base.toHttpUrl().newBuilder().addPathSegments(path.trimStart('/')).build()
        val request = Request.Builder()
            .url(url)
            .post(json.encodeToString(serializer, body).toRequestBody(JSON))
            .build()
        return json.decodeFromString(KickTokenResponse.serializer(), execute(request))
    }

    private suspend fun execute(request: Request): String = withContext(Dispatchers.IO) {
        try {
            okHttpClient.newCall(request).execute().use { response ->
                val body = response.body.string()
                if (!response.isSuccessful) {
                    throw KickApiException("Kick auth backend error (${response.code})", response.code)
                }
                body
            }
        } catch (e: java.io.IOException) {
            throw KickApiException("Kick auth backend unreachable", cause = e)
        }
    }

    @Serializable
    private data class ExchangeBody(
        @SerialName("grant_type") val grantType: String,
        val code: String,
        @SerialName("code_verifier") val codeVerifier: String,
        @SerialName("redirect_uri") val redirectUri: String,
    )

    @Serializable
    private data class RefreshBody(
        @SerialName("grant_type") val grantType: String,
        @SerialName("refresh_token") val refreshToken: String,
    )

    @Serializable
    private data class RevokeBody(val token: String)

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}

/**
 * Owns the OAuth 2.1 (PKCE) lifecycle: authorize URL, code completion, refresh,
 * revocation and logout. Tokens are persisted encrypted by [KickTokenStore].
 */
class KickAuthRepository(
    private val config: KickAuthConfig,
    private val exchanger: KickTokenExchanger?,
    private val tokenStore: KickTokenStore,
    private val clock: () -> Long = { System.currentTimeMillis() / 1000 },
) {
    private data class PendingAuth(val state: String, val codeVerifier: String)

    private var pending: PendingAuth? = null

    fun createAuthRequest(): KickAuthRequest {
        val verifier = KickPkce.generateCodeVerifier()
        val state = KickPkce.generateState()
        pending = PendingAuth(state, verifier)
        return KickAuthRequest(config.authorizeUrl(state, KickPkce.codeChallenge(verifier)), state)
    }

    suspend fun completeAuth(code: String, state: String): KickTokens {
        val current = pending ?: throw IllegalStateException("Kick: no pending authorization")
        require(current.state == state) { "Kick: OAuth state mismatch" }
        val exchange = exchanger ?: throw IllegalStateException("Kick: token backend not configured")
        val tokens = exchange.exchangeCode(code, current.codeVerifier, config.redirectUri).toTokens(clock())
        pending = null
        tokenStore.save(tokens)
        return tokens
    }

    fun currentTokens(): KickTokens? = tokenStore.load()

    /** Returns tokens guaranteed to be valid for a while, refreshing them if needed. */
    suspend fun validTokens(): KickTokens? {
        val tokens = tokenStore.load() ?: return null
        if (!tokens.isExpired(clock())) return tokens
        return refresh(tokens)
    }

    suspend fun refresh(tokens: KickTokens? = tokenStore.load()): KickTokens? {
        val refreshToken = tokens?.refreshToken ?: return null
        val exchange = exchanger ?: return null
        val refreshed = exchange.refresh(refreshToken).toTokens(clock())
        tokenStore.save(refreshed)
        return refreshed
    }

    suspend fun logout(revoke: Boolean = true) {
        val tokens = tokenStore.load()
        if (revoke && tokens != null) {
            runCatching { exchanger?.revoke(tokens.accessToken) }
        }
        tokenStore.clear()
        pending = null
    }

    private fun KickTokenResponse.toTokens(now: Long) = KickTokens(
        accessToken = accessToken,
        refreshToken = refreshToken,
        expiresAtEpochSeconds = if (expiresIn > 0) now + expiresIn else 0,
        scope = scope,
        tokenType = tokenType,
    )
}
