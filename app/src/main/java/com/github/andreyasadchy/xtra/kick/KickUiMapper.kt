package com.github.andreyasadchy.xtra.kick

import com.github.andreyasadchy.xtra.kick.api.KickWebChannel
import com.github.andreyasadchy.xtra.kick.model.KickBrowseLivestream
import com.github.andreyasadchy.xtra.kick.model.KickCategory
import com.github.andreyasadchy.xtra.kick.model.KickChannel
import com.github.andreyasadchy.xtra.kick.model.KickLivestream
import com.github.andreyasadchy.xtra.kick.model.KickSubcategory
import com.github.andreyasadchy.xtra.model.ui.Game
import com.github.andreyasadchy.xtra.model.ui.Stream
import com.github.andreyasadchy.xtra.model.ui.User

/**
 * Translates Kick payloads into the platform-neutral UI models the existing
 * XtraPlus screens already consume, so the interface does not need to be rebuilt.
 *
 * Fields with no official Kick equivalent stay null (for example the category
 * slug) instead of being filled with made-up values.
 */
object KickUiMapper {

    /** Value of [Stream.source] for streams coming from Kick. */
    const val SOURCE_KICK = "kick"

    fun toStream(item: KickLivestream): Stream = Stream(
        id = item.id,
        channelId = item.broadcasterUser?.id?.toString(),
        channelLogin = item.channel?.slug,
        channelName = item.broadcasterUser?.username,
        channelImageURL = item.broadcasterUser?.profilePicture,
        gameId = item.category?.id?.toString(),
        gameSlug = null,
        gameName = item.category?.name,
        title = item.title,
        thumbnailURL = item.thumbnail,
        createdAt = item.startedAt,
        viewerCount = item.viewerCount,
        tags = item.tags,
        language = item.languageCode,
        source = SOURCE_KICK,
    )

    /** A livestream of the web directory (unofficial browse API). */
    fun toStream(item: KickBrowseLivestream): Stream = Stream(
        id = item.id,
        channelId = item.channel?.id?.toString(),
        channelLogin = item.channel?.slug,
        channelName = item.channel?.username ?: item.channel?.slug,
        channelImageURL = item.channel?.profilePic,
        gameId = item.category?.id?.toString(),
        gameName = item.category?.name,
        title = item.title,
        thumbnailURL = item.thumbnail?.src,
        viewerCount = item.viewerCount?.takeIf { item.showViewCount },
        tags = item.tags,
        language = item.language,
        source = SOURCE_KICK,
    )

    fun toGame(category: KickCategory): Game = Game(
        id = category.id.toString(),
        slug = null,
        name = category.name,
        boxArtURL = category.thumbnail,
        viewerCount = category.viewerCount,
    )

    /** A category of the web directory (legacy subcategories endpoint). */
    fun toGame(item: KickSubcategory): Game = Game(
        id = item.id?.toString(),
        slug = item.slug,
        name = item.name,
        boxArtURL = item.banner?.url,
        viewerCount = item.viewers,
    )

    fun toUser(channel: KickChannel): User = User(
        id = channel.broadcasterUserId.toString(),
        login = channel.slug,
        name = channel.slug,
        profileImageURL = null,
        bannerImageURL = channel.bannerPicture,
        isLive = channel.stream?.isLive == true,
        liveGame = channel.category?.name,
        liveViewers = channel.stream?.viewerCount,
        broadcastTitle = channel.streamTitle,
    )

    /** Live stream of a web channel payload, or null when the channel is offline. */
    fun toStream(channel: KickWebChannel): Stream? {
        val live = channel.livestream
        if (live == null && channel.isLiveFlag != true) return null
        val category = live?.categories?.firstOrNull()
        return Stream(
            id = live?.id?.toString(),
            channelId = channel.user?.id?.toString() ?: channel.id?.toString(),
            channelLogin = channel.slug,
            channelName = channel.user?.username ?: channel.slug,
            channelImageURL = channel.user?.profilePic,
            gameId = category?.id?.toString(),
            gameName = category?.name,
            title = live?.sessionTitle,
            thumbnailURL = live?.thumbnail?.url,
            viewerCount = live?.viewerCount,
            language = live?.language,
            source = SOURCE_KICK,
        )
    }

    /** Maps the verified public web channel payload (unofficial API). */
    fun toUser(channel: KickWebChannel): User = User(
        id = channel.user?.id?.toString() ?: channel.id?.toString(),
        login = channel.slug,
        name = channel.user?.username ?: channel.slug,
        profileImageURL = channel.user?.profilePic,
        bannerImageURL = channel.bannerImage?.url,
        followerCount = channel.followersCount?.toIntOrNull(),
        isLive = channel.livestream?.isLive == true || channel.isLiveFlag == true,
        liveGame = channel.livestream?.categories?.firstOrNull()?.name,
        liveViewers = channel.livestream?.viewerCount,
        broadcastTitle = channel.livestream?.sessionTitle,
    )
}
