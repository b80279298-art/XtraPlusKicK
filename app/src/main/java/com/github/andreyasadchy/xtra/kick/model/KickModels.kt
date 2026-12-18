package com.github.andreyasadchy.xtra.kick.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Envelope used by every Kick public API response: {"data": ..., "message": "OK"}. */
@Serializable
data class KickEnvelope<T>(
    val data: T? = null,
    val message: String? = null,
    val pagination: KickPagination? = null,
)

@Serializable
data class KickPagination(
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class KickUser(
    @SerialName("user_id") val id: Long,
    val name: String,
    val email: String? = null,
    @SerialName("profile_picture") val profilePicture: String? = null,
)

@Serializable
data class KickCategory(
    val id: Long,
    val name: String,
    val thumbnail: String? = null,
    val tags: List<String> = emptyList(),
    @SerialName("viewer_count") val viewerCount: Int? = null,
)

/**
 * Live stream state of a channel.
 *
 * The API also returns a `key` field; it is deliberately not modelled so it can
 * never be logged or persisted by mistake.
 */
@Serializable
data class KickStream(
    @SerialName("is_live") val isLive: Boolean = false,
    @SerialName("is_mature") val isMature: Boolean = false,
    val language: String? = null,
    @SerialName("start_time") val startTime: String? = null,
    val thumbnail: String? = null,
    val url: String? = null,
    @SerialName("viewer_count") val viewerCount: Int? = null,
    @SerialName("custom_tags") val customTags: List<String> = emptyList(),
)

@Serializable
data class KickChannel(
    @SerialName("broadcaster_user_id") val broadcasterUserId: Long,
    val slug: String,
    @SerialName("channel_description") val description: String? = null,
    @SerialName("stream_title") val streamTitle: String? = null,
    @SerialName("banner_picture") val bannerPicture: String? = null,
    val category: KickCategory? = null,
    val stream: KickStream? = null,
    @SerialName("active_subscribers_count") val activeSubscribersCount: Int? = null,
)

@Serializable
data class KickLivestreamUser(
    val id: Long,
    val username: String,
    @SerialName("profile_picture") val profilePicture: String? = null,
)

@Serializable
data class KickLivestreamChannel(
    val slug: String,
)

@Serializable
data class KickLivestream(
    val id: String,
    val title: String = "",
    @SerialName("viewer_count") val viewerCount: Int = 0,
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("language_code") val languageCode: String? = null,
    val thumbnail: String? = null,
    val tags: List<String> = emptyList(),
    @SerialName("has_mature_content") val hasMatureContent: Boolean = false,
    @SerialName("broadcaster_user") val broadcasterUser: KickLivestreamUser? = null,
    val category: KickCategory? = null,
    val channel: KickLivestreamChannel? = null,
)

@Serializable
data class KickChatBadge(
    val type: String = "",
    val text: String = "",
    val count: Int? = null,
)

@Serializable
data class KickChatIdentity(
    val color: String? = null,
    @SerialName("username_color") val usernameColor: String? = null,
    val badges: List<KickChatBadge> = emptyList(),
)

@Serializable
data class KickChatSender(
    @SerialName("user_id") val userId: Long? = null,
    val id: Long? = null,
    val username: String = "",
    @SerialName("profile_picture") val profilePicture: String? = null,
    @SerialName("channel_slug") val channelSlug: String? = null,
    val identity: KickChatIdentity? = null,
)

@Serializable
data class KickChatReply(
    @SerialName("message_id") val messageId: String? = null,
    val content: String = "",
    val sender: KickChatSender? = null,
)

@Serializable
data class KickChatEmotePosition(val s: Int = 0, val e: Int = 0)

@Serializable
data class KickChatEmote(
    @SerialName("emote_id") val emoteId: String = "",
    val positions: List<KickChatEmotePosition> = emptyList(),
)

/**
 * A chat message from either the official `chat.message.sent` webhook or the
 * Pusher transport used by the web player. Both shapes are accepted: the webhook
 * uses `message_id`, Pusher uses `id`.
 */
@Serializable
data class KickChatMessage(
    @SerialName("message_id") val messageId: String? = null,
    val id: String? = null,
    val content: String = "",
    @SerialName("created_at") val createdAt: String? = null,
    val sender: KickChatSender? = null,
    @SerialName("replies_to") val repliesTo: KickChatReply? = null,
    val emotes: List<KickChatEmote> = emptyList(),
    val type: String? = null,
) {
    val stableId: String? get() = messageId ?: id
}

@Serializable
data class KickTokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("token_type") val tokenType: String = "Bearer",
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Long = 0,
    val scope: String? = null,
)

@Serializable
data class KickTokens(
    val accessToken: String,
    val refreshToken: String? = null,
    val expiresAtEpochSeconds: Long = 0,
    val scope: String? = null,
    val tokenType: String = "Bearer",
) {
    fun isExpired(nowEpochSeconds: Long, marginSeconds: Long = 60): Boolean =
        expiresAtEpochSeconds > 0 && nowEpochSeconds >= expiresAtEpochSeconds - marginSeconds
}

@Serializable
data class KickTokenInfo(
    val active: Boolean = false,
    @SerialName("client_id") val clientId: String? = null,
    @SerialName("token_type") val tokenType: String? = null,
    val scope: String? = null,
    val exp: Long? = null,
)

@Serializable
data class KickSentMessage(
    @SerialName("is_sent") val isSent: Boolean = false,
    @SerialName("message_id") val messageId: String? = null,
)

/** A parsed piece of chat text: plain text or a Kick emote placeholder. */
sealed interface KickChatSegment {
    data class Text(val text: String) : KickChatSegment
    data class Emote(val id: String, val name: String) : KickChatSegment
}

private val EMOTE_PLACEHOLDER = Regex("\\[emote:(\\d+):([^\\]]+)]")

/** Splits `hello [emote:1234:KEKW]` into text and emote segments. */
fun parseKickChatContent(content: String): List<KickChatSegment> {
    val segments = mutableListOf<KickChatSegment>()
    var last = 0
    for (match in EMOTE_PLACEHOLDER.findAll(content)) {
        if (match.range.first > last) {
            segments += KickChatSegment.Text(content.substring(last, match.range.first))
        }
        segments += KickChatSegment.Emote(match.groupValues[1], match.groupValues[2])
        last = match.range.last + 1
    }
    if (last < content.length) {
        segments += KickChatSegment.Text(content.substring(last))
    }
    return segments
}
