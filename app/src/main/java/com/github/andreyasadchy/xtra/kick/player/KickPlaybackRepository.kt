package com.github.andreyasadchy.xtra.kick.player

import com.github.andreyasadchy.xtra.kick.api.KickApi
import com.github.andreyasadchy.xtra.kick.api.KickPlaybackUnavailableException
import com.github.andreyasadchy.xtra.kick.api.KickWebApi
import com.github.andreyasadchy.xtra.kick.api.KickWebChannel
import com.github.andreyasadchy.xtra.kick.model.KickChannel

enum class KickPlaybackSource {
    /** stream.url returned by the official public API. */
    OFFICIAL_API,

    /** playback_url from the public web API (unofficial, may change). */
    PUBLIC_WEB,
}

data class KickPlayback(
    val hlsUrl: String,
    val source: KickPlaybackSource,
    val channel: KickChannel? = null,
    val webChannel: KickWebChannel? = null,
)

/**
 * Resolves the HLS playback URL of a live Kick channel for the existing
 * ExoPlayer (Media3 + HLS) player.
 *
 * - Official first: `stream.url` of GET /public/v1/channels.
 * - Optional fallback: `playback_url` of the public web API (unofficial).
 *
 * No quality list is exposed by Kick: ExoPlayer reads the variants from the HLS
 * master playlist itself. No DRM or access control is bypassed.
 */
class KickPlaybackRepository(
    private val api: KickApi,
    private val webApi: KickWebApi,
) {
    suspend fun resolve(slug: String, allowWebFallback: Boolean = true): KickPlayback {
        // Without a Kick token the official call fails (401); read-only mode falls back to the web API.
        val channel = runCatching { api.getChannels(slugs = listOf(slug)).firstOrNull() }.getOrNull()
        val officialUrl = channel?.stream?.url
        if (channel?.stream?.isLive == true && !officialUrl.isNullOrBlank()) {
            return KickPlayback(officialUrl, KickPlaybackSource.OFFICIAL_API, channel = channel)
        }
        if (allowWebFallback) {
            val web = webApi.getChannel(slug)
            // The channel level playback_url can be a stale token (403/404 forever):
            // the livestream endpoint returns the URL of the current session.
            val liveResult = runCatching { webApi.getLivestream(slug) }
            val liveUrl = liveResult.getOrNull()?.playbackUrl
            if (!liveUrl.isNullOrBlank()) {
                return KickPlayback(liveUrl, KickPlaybackSource.PUBLIC_WEB, channel = channel, webChannel = web)
            }
            val webUrl = web?.playbackUrl
            if (liveResult.isFailure && !webUrl.isNullOrBlank()) {
                // Could not ask for the current livestream: the channel URL is the last resort.
                return KickPlayback(webUrl, KickPlaybackSource.PUBLIC_WEB, channel = channel, webChannel = web)
            }
        }
        throw KickPlaybackUnavailableException(slug)
    }

    /** Chatroom id used by the chat transport, or null when the web API does not know the channel. */
    suspend fun chatroomId(slug: String): Long? = webApi.getChannel(slug)?.chatroom?.id
}
