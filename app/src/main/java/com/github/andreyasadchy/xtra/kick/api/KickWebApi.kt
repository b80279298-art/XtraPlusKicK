package com.github.andreyasadchy.xtra.kick.api

import com.github.andreyasadchy.xtra.kick.KickConfig
import com.github.andreyasadchy.xtra.kick.model.KickBrowsePage
import com.github.andreyasadchy.xtra.kick.model.KickBrowseResponse
import com.github.andreyasadchy.xtra.kick.model.KickSubcategoriesResponse
import com.github.andreyasadchy.xtra.kick.model.KickSubcategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonNames
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class KickWebImage(val url: String? = null)

@Serializable
data class KickWebChatroom(val id: Long? = null)

/** Current livestream of a channel (GET /api/v2/channels/{slug}/livestream), {"data": null} when offline. */
@Serializable
data class KickWebLiveStreamResponse(val data: KickWebLiveStream? = null)

@Serializable
data class KickWebLiveStream(
    val id: Long? = null,
    @SerialName("session_title") val sessionTitle: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    val viewers: Int? = null,
    val language: String? = null,
    val category: KickWebCategory? = null,
    /** Fresh per session: the channel level playback_url can be a stale token. */
    @SerialName("playback_url") val playbackUrl: String? = null,
    val thumbnail: KickWebSrcImage? = null,
)

@Serializable
data class KickWebSrcImage(val src: String? = null)

@Serializable
@OptIn(ExperimentalSerializationApi::class)
data class KickWebUser(
    val id: Long? = null,
    val username: String? = null,
    // The channel endpoint sends profile_pic, the search results profilePic.
    @JsonNames("profilePic") @SerialName("profile_pic") val profilePic: String? = null,
)

@Serializable
data class KickWebCategory(
    val id: Long? = null,
    val name: String? = null,
)

@Serializable
data class KickWebLivestream(
    val id: Long? = null,
    @SerialName("is_live") val isLive: Boolean = false,
    @SerialName("viewer_count") val viewerCount: Int? = null,
    @SerialName("session_title") val sessionTitle: String? = null,
    val language: String? = null,
    val thumbnail: KickWebImage? = null,
    val categories: List<KickWebCategory> = emptyList(),
)

@Serializable
data class KickWebChannel(
    val id: Long? = null,
    val slug: String? = null,
    /** The channel endpoint sends this as a JSON string, the search results as a number. */
    @SerialName("followers_count") val followersCount: JsonElement? = null,
    @SerialName("playback_url") val playbackUrl: String? = null,
    @SerialName("banner_image") val bannerImage: KickWebImage? = null,
    @SerialName("chatroom") val chatroom: KickWebChatroom? = null,
    @SerialName("livestream") val livestream: KickWebLivestream? = null,
    @SerialName("user") val user: KickWebUser? = null,
    /** Search results carry only this flag, without the full livestream object. */
    @SerialName("isLive") val isLiveFlag: Boolean? = null,
) {
    val followerCount: Int?
        get() = (followersCount as? JsonPrimitive)?.content?.toIntOrNull()
}

/** Search response of the kick.com website. */
@Serializable
data class KickSearchResponse(
    val channels: List<KickWebChannel> = emptyList(),
    val categories: List<KickSubcategory> = emptyList(),
)

/** Realtime chat connection of the web API (Centrifugo provider). */
@Serializable
data class KickRealtimeConnectionResponse(val data: KickRealtimeConnectionData = KickRealtimeConnectionData())

@Serializable
data class KickRealtimeConnectionData(val connections: List<KickRealtimeConnection> = emptyList())

@Serializable
data class KickRealtimeConnection(
    val provider: String? = null,
    val credentials: KickRealtimeCredentials? = null,
)

@Serializable
data class KickRealtimeCredentials(val url: String? = null)

@Serializable
data class KickRealtimeTokenResponse(val data: KickRealtimeToken = KickRealtimeToken())

@Serializable
data class KickRealtimeToken(val token: String? = null)

/**
 * Client for the public web API used by kick.com itself (https://kick.com/api/v2).
 *
 * This is NOT part of the documented developer API: it can change or disappear
 * without notice. It is only used where the official API exposes no equivalent:
 * resolving an HLS playback URL as a fallback and finding a channel chatroom id.
 * Every caller must tolerate it failing.
 */
class KickWebApi(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val baseUrl: String = KickConfig.WEB_API_BASE_URL,
) {
    suspend fun getChannel(slug: String): KickWebChannel? {
        val url = baseUrl.toHttpUrl().newBuilder().addPathSegments("channels/$slug").build()
        val body = requestBody(url) ?: return null
        return json.decodeFromString(KickWebChannel.serializer(), body)
    }

    /**
     * Current livestream of a channel, or null when it is offline or unknown.
     * Its playback_url is the one of the running session (the channel level one
     * can be a stale token that never plays again).
     */
    suspend fun getLivestream(slug: String): KickWebLiveStream? {
        val url = baseUrl.toHttpUrl().newBuilder().addPathSegments("channels/$slug/livestream").build()
        val body = requestBody(url) ?: return null
        return json.decodeFromString(KickWebLiveStreamResponse.serializer(), body).data
    }

    /**
     * Live streams of the web directory, most viewed first. The API requires
     * both [limit] and [sort]; [after] is the `pagination.next_cursor` of the
     * previous page, [categoryId] and [languages] filter the list.
     */
    suspend fun getLivestreams(
        categoryId: String? = null,
        languages: List<String> = emptyList(),
        after: String? = null,
        limit: Int = KickConfig.DEFAULT_PAGE_SIZE,
        sort: String = "viewer_count_desc",
    ): KickBrowsePage {
        val url = KickConfig.BROWSE_API_BASE_URL.toHttpUrl().newBuilder()
            .addPathSegments("livestreams")
            .addQueryParameter("limit", limit.coerceIn(1, 100).toString())
            .addQueryParameter("sort", sort)
            .apply {
                categoryId?.takeIf { it.isNotBlank() }?.let { addQueryParameter("category_id", it) }
                languages.forEach { addQueryParameter("language", it) }
                after?.takeIf { it.isNotBlank() }?.let { addQueryParameter("after", it) }
            }
            .build()
        val body = requestBody(url) ?: return KickBrowsePage()
        return json.decodeFromString(KickBrowseResponse.serializer(), body).data
    }

    /**
     * Categories of the directory (legacy paginated endpoint, most viewed
     * first), as used by the kick.com category list.
     */
    suspend fun getSubcategories(page: Int = 1, limit: Int = KickConfig.DEFAULT_PAGE_SIZE): KickSubcategoriesResponse {
        val url = KickConfig.LEGACY_API_BASE_URL.toHttpUrl().newBuilder()
            .addPathSegments("subcategories")
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", limit.coerceIn(1, 100).toString())
            .build()
        val body = requestBody(url) ?: return KickSubcategoriesResponse(currentPage = page)
        return json.decodeFromString(KickSubcategoriesResponse.serializer(), body)
    }

    /**
     * Channels and categories matching [query] on the kick.com website search.
     * The website requires 3 characters or more; shorter queries are empty.
     */
    suspend fun search(query: String): KickSearchResponse {
        val trimmed = query.trim()
        if (trimmed.length < 3) return KickSearchResponse()
        val url = KickConfig.WEB_SEARCH_URL.toHttpUrl().newBuilder()
            .addQueryParameter("searched_word", trimmed)
            .build()
        val body = requestBody(url) ?: return KickSearchResponse()
        return json.decodeFromString(KickSearchResponse.serializer(), body)
    }

    /**
     * Websocket URL of the realtime chat of a channel (Centrifugo), for an
     * anonymous client [clientId]. Null when the server lists no Centrifugo.
     */
    suspend fun getChatConnectionUrl(channelId: String?, clientId: String): String? {
        val id = channelId?.takeIf { it.isNotBlank() } ?: return null
        val url = KickConfig.BROWSE_API_BASE_URL.toHttpUrl().newBuilder()
            .addPathSegments("realtime/channels/$id/chat/connection")
            .build()
        val body = buildJsonObject {
            put("client", buildJsonObject {
                put("id", clientId)
                put("type", "web")
            })
            put("capabilities", buildJsonObject {
                put("accepted_providers", buildJsonArray {
                    add(buildJsonObject { put("provider", "centrifugo") })
                })
            })
        }.toString()
        val raw = requestBody(url, body) ?: return null
        return runCatching {
            json.decodeFromString(KickRealtimeConnectionResponse.serializer(), raw)
                .data.connections.firstOrNull { it.provider.equals("centrifugo", ignoreCase = true) }
                ?.credentials?.url
        }.getOrNull()
    }

    /** Anonymous realtime connection token, bound to the [clientId] of the connection request. */
    suspend fun getRealtimeConnectionToken(clientId: String): String? {
        val url = KickConfig.BROWSE_API_BASE_URL.toHttpUrl().newBuilder()
            .addPathSegments("realtime/auth/connection")
            .build()
        val body = buildJsonObject { put("client_id", clientId) }.toString()
        val raw = requestBody(url, body) ?: return null
        return runCatching {
            json.decodeFromString(KickRealtimeTokenResponse.serializer(), raw).data.token
        }.getOrNull()
    }

    private suspend fun requestBody(url: HttpUrl, body: String? = null): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            // The web API expects a browser-like agent; keep it generic, no personal data.
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) XtraPlusKick")
            .apply {
                if (body != null) {
                    post(body.toRequestBody("application/json".toMediaType()))
                }
            }
            .build()
        try {
            okHttpClient.newCall(request).execute().use { response ->
                when {
                    response.code == 404 -> null
                    response.isSuccessful -> response.body.string()
                    else -> throw KickApiException("Kick web API error (${response.code})", response.code)
                }
            }
        } catch (e: java.io.IOException) {
            throw KickNetworkException(e)
        }
    }
}
