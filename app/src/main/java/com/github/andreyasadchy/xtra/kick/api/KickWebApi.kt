package com.github.andreyasadchy.xtra.kick.api

import com.github.andreyasadchy.xtra.kick.KickConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
data class KickWebImage(val url: String? = null)

@Serializable
data class KickWebChatroom(val id: Long? = null)

@Serializable
data class KickWebUser(
    val id: Long? = null,
    val username: String? = null,
    @SerialName("profile_pic") val profilePic: String? = null,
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
    val verified: Boolean? = null,
    /** The web API sends this as a JSON string, not a number. */
    @SerialName("followers_count") val followersCount: String? = null,
    @SerialName("playback_url") val playbackUrl: String? = null,
    @SerialName("banner_image") val bannerImage: KickWebImage? = null,
    @SerialName("chatroom") val chatroom: KickWebChatroom? = null,
    @SerialName("livestream") val livestream: KickWebLivestream? = null,
    @SerialName("user") val user: KickWebUser? = null,
)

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
    suspend fun getChannel(slug: String): KickWebChannel? = withContext(Dispatchers.IO) {
        val url = baseUrl.toHttpUrl().newBuilder().addPathSegments("channels/$slug").build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            // The web API expects a browser-like agent; keep it generic, no personal data.
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) XtraPlusKick")
            .build()
        try {
            okHttpClient.newCall(request).execute().use { response ->
                when {
                    response.code == 404 -> null
                    response.isSuccessful -> json.decodeFromString(KickWebChannel.serializer(), response.body.string())
                    else -> throw KickApiException("Kick web API error (${response.code})", response.code)
                }
            }
        } catch (e: java.io.IOException) {
            throw KickNetworkException(e)
        }
    }
}
