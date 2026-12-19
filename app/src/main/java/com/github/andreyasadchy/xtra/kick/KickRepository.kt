package com.github.andreyasadchy.xtra.kick

import com.github.andreyasadchy.xtra.kick.api.KickWebApi
import com.github.andreyasadchy.xtra.kick.api.KickWebChannel
import com.github.andreyasadchy.xtra.kick.chat.KickChatListener
import com.github.andreyasadchy.xtra.kick.chat.KickChatTransport
import com.github.andreyasadchy.xtra.kick.player.KickPlayback
import com.github.andreyasadchy.xtra.kick.player.KickPlaybackRepository
import com.github.andreyasadchy.xtra.model.ui.User

/** Everything a channel screen needs from Kick in read-only mode (no login required). */
data class KickChannelView(
    val channel: KickWebChannel,
    val user: User,
    val playback: KickPlayback?,
    val chatroomId: Long?,
)

/**
 * Read-only facade over the verified Kick endpoints. Used by the UI layer to
 * open a channel, play it and read its chat without a Kick account.
 *
 * Sending chat and account features are intentionally absent here: they need an
 * OAuth client id and are provided by `KickChatClient`/`KickAuthRepository`.
 */
class KickRepository(
    private val webApi: KickWebApi,
    private val playbackRepository: KickPlaybackRepository,
    private val chatTransportFactory: () -> KickChatTransport,
) {
    suspend fun loadChannel(slug: String): KickChannelView? {
        val channel = webApi.getChannel(slug) ?: return null
        val playback = runCatching { playbackRepository.resolve(slug, allowWebFallback = true) }.getOrNull()
        return KickChannelView(
            channel = channel,
            user = KickUiMapper.toUser(channel),
            playback = playback,
            chatroomId = channel.chatroom?.id,
        )
    }

    suspend fun connectChat(chatroomId: Long, listener: KickChatListener): KickChatTransport =
        chatTransportFactory().also { it.connect(chatroomId, listener = listener) }

    /**
     * Channel card data (avatar, live status, viewers) of a slug from the public
     * web API, or null when Kick does not know the channel.
     */
    suspend fun loadChannelUser(slug: String): User? =
        webApi.getChannel(slug)?.let(KickUiMapper::toUser)
}
