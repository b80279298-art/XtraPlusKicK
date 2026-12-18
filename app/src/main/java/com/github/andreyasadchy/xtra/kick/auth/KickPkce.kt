package com.github.andreyasadchy.xtra.kick.auth

import okio.ByteString.Companion.toByteString
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * OAuth 2.1 PKCE helpers (RFC 7636) for the Kick authorization flow.
 *
 * The verifier uses the unreserved character set and 64 characters (within the
 * RFC range of 43..128); the challenge is BASE64URL(SHA256(verifier)) without padding.
 */
object KickPkce {
    private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
    private const val DEFAULT_LENGTH = 64
    private const val STATE_BYTES = 32

    fun generateCodeVerifier(random: SecureRandom = SecureRandom(), length: Int = DEFAULT_LENGTH): String {
        require(length in 43..128) { "PKCE verifier length must be 43..128" }
        val chars = CharArray(length)
        repeat(length) { chars[it] = UNRESERVED[random.nextInt(UNRESERVED.length)] }
        return String(chars)
    }

    fun codeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.encodeToByteArray())
        return digest.toByteString().base64Url().trimEnd('=')
    }

    fun generateState(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(STATE_BYTES).also(random::nextBytes)
        return bytes.toByteString().base64Url().trimEnd('=')
    }
}
