package com.github.andreyasadchy.xtra.kick.api

import com.github.andreyasadchy.xtra.kick.KickConfig
import com.github.andreyasadchy.xtra.kick.model.KickCategory
import com.github.andreyasadchy.xtra.kick.model.KickChannel
import com.github.andreyasadchy.xtra.kick.model.KickChatMessage
import com.github.andreyasadchy.xtra.kick.model.KickEnvelope
import com.github.andreyasadchy.xtra.kick.model.KickLivestream
import com.github.andreyasadchy.xtra.kick.model.KickSentMessage
import com.github.andreyasadchy.xtra.kick.model.KickTokenInfo
import com.github.andreyasadchy.xtra.kick.model.KickUser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Thin client for the official Kick public API (https://api.kick.com/public/v1).
 *
 * - No SDK or extra dependency: OkHttp + kotlinx.serialization, already used by the app.
 * - Rate limits (HTTP 429 + Retry-After) are retried at most twice.
 * - Errors are mapped to [KickApiException] subtypes instead of leaking HTTP details.
 */
class KickApi(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val baseUrl: String = KickConfig.API_BASE_URL,
    private val accessTokenProvider: () -> String? = { null },
) {
    private val cache = TimedLruCache(ttlMillis = 60_000, maxEntries = 64)

    suspend fun getUsers(ids: List<Long> = emptyList(), token: String? = accessTokenProvider()): List<KickUser> {
        val url = apiUrl("/public/v1/users") {
            ids.take(KickConfig.MAX_IDS_PER_REQUEST).forEach { addQueryParameter("id", it.toString()) }
        }
        return parseData<List<KickUser>>(fetchText(url, token)).orEmpty()
    }

    /**
     * Channels by slug or by broadcaster id (never both, as required by the API).
     * The response includes the live stream state and, when available, its playback URL.
     */
    suspend fun getChannels(
        slugs: List<String> = emptyList(),
        broadcasterIds: List<Long> = emptyList(),
        token: String? = accessTokenProvider(),
    ): List<KickChannel> {
        require(slugs.isEmpty() || broadcasterIds.isEmpty()) { "Kick: cannot mix slug and broadcaster_user_id" }
        val url = apiUrl("/public/v1/channels") {
            slugs.take(KickConfig.MAX_IDS_PER_REQUEST).forEach { addQueryParameter("slug", it) }
            broadcasterIds.take(KickConfig.MAX_IDS_PER_REQUEST).forEach { addQueryParameter("broadcaster_user_id", it.toString()) }
        }
        return parseData<List<KickChannel>>(fetchText(url, token)).orEmpty()
    }

    suspend fun getCategories(
        cursor: String? = null,
        limit: Int = KickConfig.DEFAULT_PAGE_SIZE,
        names: List<String> = emptyList(),
        tags: List<String> = emptyList(),
        ids: List<Long> = emptyList(),
    ): KickPage<KickCategory> {
        val url = apiUrl("/public/v2/categories") {
            cursor?.let { addQueryParameter("cursor", it) }
            addQueryParameter("limit", limit.toString())
            if (names.isNotEmpty()) addQueryParameter("name", names.joinToString(","))
            if (tags.isNotEmpty()) addQueryParameter("tag", tags.joinToString(","))
            if (ids.isNotEmpty()) addQueryParameter("id", ids.joinToString(","))
        }
        return parsePage(fetchText(url, null, cacheKey = url.toString()))
    }

    /** Category search by word (`GET /public/v1/categories?q=&page=`). */
    suspend fun searchCategories(query: String, page: Int = 1): KickPage<KickCategory> {
        val url = apiUrl("/public/v1/categories") {
            addQueryParameter("q", query)
            addQueryParameter("page", page.toString())
        }
        return parsePage(fetchText(url, null, cacheKey = url.toString()))
    }

    suspend fun getLivestreams(
        categoryIds: List<Long> = emptyList(),
        languages: List<String> = emptyList(),
        cursor: String? = null,
        limit: Int = KickConfig.DEFAULT_PAGE_SIZE,
    ): KickPage<KickLivestream> {
        val url = apiUrl("/public/v2/livestreams") {
            categoryIds.take(25).forEach { addQueryParameter("category_id", it.toString()) }
            languages.forEach { addQueryParameter("language", it) }
            cursor?.let { addQueryParameter("cursor", it) }
            addQueryParameter("limit", limit.toString())
        }
        return parsePage(fetchText(url, null))
    }

    suspend fun sendChatMessage(
        broadcasterUserId: Long,
        content: String,
        replyToMessageId: String? = null,
        asBot: Boolean = false,
        token: String? = accessTokenProvider(),
    ): KickSentMessage {
        require(content.isNotEmpty() && content.length <= 500) { "Kick chat message must be 1..500 characters" }
        val body = json.encodeToString(
            PostChatBody.serializer(),
            PostChatBody(
                type = if (asBot) "bot" else "user",
                content = content,
                broadcasterUserId = if (asBot) null else broadcasterUserId,
                replyToMessageId = replyToMessageId,
            ),
        )
        val text = executeWithRetry(request(apiUrl("/public/v1/chat"), token, "POST", body))
        return parseData<KickSentMessage>(text) ?: KickSentMessage()
    }

    suspend fun deleteChatMessage(messageId: String, token: String? = accessTokenProvider()) {
        executeWithRetry(request(apiUrl("/public/v1/chat/$messageId"), token, "DELETE", null))
    }

    suspend fun introspect(token: String): KickTokenInfo {
        val text = executeWithRetry(request(apiUrl("/public/v1/token/introspect"), token, "POST", null))
        return parseData<KickTokenInfo>(text) ?: KickTokenInfo()
    }

    /** Maps an official `chat.message.sent` webhook payload received through a backend. */
    fun parseChatWebhook(body: String): KickChatMessage = json.decodeFromString(KickChatMessage.serializer(), body)

    // --- internals -------------------------------------------------------------------------

    private fun apiUrl(path: String, block: HttpUrl.Builder.() -> Unit = {}): HttpUrl =
        baseUrl.toHttpUrl().newBuilder().addPathSegments(path.trimStart('/')).apply(block).build()

    private fun request(url: HttpUrl, token: String?, method: String, body: String?): Request {
        val payload: RequestBody? = body?.toRequestBody(JSON_MEDIA_TYPE)
        return Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .apply { token?.takeIf { it.isNotBlank() }?.let { header("Authorization", "Bearer $it") } }
            .method(method, payload)
            .build()
    }

    private suspend fun fetchText(url: HttpUrl, token: String?, cacheKey: String? = null): String {
        if (cacheKey != null) cache.get(cacheKey)?.let { return it }
        val text = executeWithRetry(request(url, token, "GET", null))
        if (cacheKey != null) cache.put(cacheKey, text)
        return text
    }

    private suspend fun executeWithRetry(request: Request): String {
        var attempt = 0
        while (true) {
            try {
                return executeOnce(request)
            } catch (e: KickRateLimitedException) {
                if (attempt >= 2) throw e
                delay(e.retryAfterSeconds.coerceIn(1, 30) * 1000)
                attempt++
            }
        }
    }

    private suspend fun executeOnce(request: Request): String = withContext(Dispatchers.IO) {
        val response = try {
            okHttpClient.newCall(request).execute()
        } catch (e: java.io.IOException) {
            throw KickNetworkException(e)
        }
        response.use {
            val body = it.body.string()
            if (it.isSuccessful) return@withContext body
            val detail = errorMessage(body)
            when (it.code) {
                401 -> throw KickUnauthorizedException(detail.ifBlank { "Kick token missing or expired" })
                403 -> throw KickForbiddenException(detail.ifBlank { "Kick app lacks the required scope" })
                404 -> throw KickNotFoundException(detail.ifBlank { "Kick resource not found" })
                429 -> throw KickRateLimitedException(it.header("Retry-After")?.toLongOrNull() ?: 1L)
                in 500..599 -> throw KickServerException(it.code, detail.ifBlank { "Kick server error ${it.code}" })
                else -> throw KickApiException(detail.ifBlank { "Kick request failed (${it.code})" }, it.code)
            }
        }
    }

    private fun errorMessage(body: String): String = runCatching {
        json.parseToJsonElement(body).jsonObject["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
    }.getOrDefault("")

    private inline fun <reified T> parseData(text: String): T? =
        json.decodeFromString<KickEnvelope<T>>(text).data

    private inline fun <reified T> parsePage(text: String): KickPage<T> {
        val envelope = json.decodeFromString<KickEnvelope<List<T>>>(text)
        return KickPage(envelope.data ?: emptyList(), envelope.pagination?.nextCursor)
    }

    @Serializable
    private data class PostChatBody(
        @SerialName("type") val type: String,
        @SerialName("content") val content: String,
        @SerialName("broadcaster_user_id") val broadcasterUserId: Long? = null,
        @SerialName("reply_to_message_id") val replyToMessageId: String? = null,
    )

    private companion object {
        val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}

/** One page of a cursor paginated Kick endpoint. */
data class KickPage<T>(val items: List<T>, val nextCursor: String?)

private class TimedLruCache(private val ttlMillis: Long, private val maxEntries: Int) {
    private data class Entry(val expiresAt: Long, val value: String)

    private val map = object : LinkedHashMap<String, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean = size > maxEntries
    }

    @Synchronized
    fun get(key: String): String? {
        val entry = map[key] ?: return null
        if (System.currentTimeMillis() > entry.expiresAt) {
            map.remove(key)
            return null
        }
        return entry.value
    }

    @Synchronized
    fun put(key: String, value: String) {
        map[key] = Entry(System.currentTimeMillis() + ttlMillis, value)
    }
}
