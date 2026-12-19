package com.github.andreyasadchy.xtra.kick

/**
 * Fixed Kick endpoints and OAuth scopes.
 *
 * Everything here comes from the public documentation at https://docs.kick.com
 * (checked 2026-12). Nothing secret belongs in this file: the OAuth client secret
 * must never ship inside the APK, see [com.github.andreyasadchy.xtra.kick.auth.KickAuthRepository].
 */
object KickConfig {

    /** Public API base URL (OAuth lives on a different host, id.kick.com). */
    const val API_BASE_URL = "https://api.kick.com"

    const val OAUTH_AUTHORIZE_URL = "https://id.kick.com/oauth/authorize"
    const val OAUTH_TOKEN_URL = "https://id.kick.com/oauth/token"
    const val OAUTH_REVOKE_URL = "https://id.kick.com/oauth/revoke"

    /** Unofficial web API used by kick.com itself (playback URL and chatroom id). */
    const val WEB_API_BASE_URL = "https://kick.com/api/v2"

    /**
     * Unofficial browse API used by the kick.com directory (livestreams with a
     * cursor, category and language filters). No token needed, but no guarantee.
     */
    const val BROWSE_API_BASE_URL = "https://web.kick.com/api/v1"

    /** Unofficial legacy API (categories list). */
    const val LEGACY_API_BASE_URL = "https://kick.com/api/v1"

    /** Unofficial website search (channels and categories), 3 characters or more. */
    const val WEB_SEARCH_URL = "https://kick.com/api/search"

    /** Public image CDN of the emotes: {EMOTE_CDN_URL}/{emote id}/fullsize. */
    const val EMOTE_CDN_URL = "https://files.kick.com/emotes"

    /** Pusher endpoint used by the kick.com web player for live chat (unofficial). */
    const val PUSHER_WS_BASE_URL = "wss://ws-us2.pusher.com/app"

    /** Scopes requested by this app. Only ask for what is actually used. */
    val DEFAULT_SCOPES = listOf(
        "user:read",
        "channel:read",
        "chat:write",
        "events:subscribe",
    )

    /** Maximum ids accepted per request by the public API. */
    const val MAX_IDS_PER_REQUEST = 50

    /** Default page size for cursor paginated endpoints. */
    const val DEFAULT_PAGE_SIZE = 25
}
