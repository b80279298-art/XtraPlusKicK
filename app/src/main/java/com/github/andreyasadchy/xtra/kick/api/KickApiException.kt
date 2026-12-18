package com.github.andreyasadchy.xtra.kick.api

/** Base type for every failure of the Kick integration. */
open class KickApiException(
    message: String,
    val httpCode: Int? = null,
    cause: Throwable? = null,
) : Exception(message, cause)

class KickUnauthorizedException(message: String = "Kick token missing or expired") :
    KickApiException(message, 401)

class KickForbiddenException(message: String = "Kick app lacks the required scope") :
    KickApiException(message, 403)

class KickNotFoundException(message: String = "Kick resource not found") :
    KickApiException(message, 404)

class KickRateLimitedException(val retryAfterSeconds: Long) :
    KickApiException("Kick rate limit reached, retry after ${retryAfterSeconds}s", 429)

class KickServerException(httpCode: Int, message: String) :
    KickApiException(message, httpCode)

class KickNetworkException(cause: Throwable) :
    KickApiException(cause.message ?: "Kick network error", null, cause)

class KickPlaybackUnavailableException(slug: String) :
    KickApiException("No playback URL available for $slug")
