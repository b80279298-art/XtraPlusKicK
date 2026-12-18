package com.github.andreyasadchy.xtra.kick.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.github.andreyasadchy.xtra.kick.model.KickTokens
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted storage for Kick tokens.
 *
 * A non-exportable AES-256-GCM key lives in the Android keystore; only the
 * ciphertext (IV + payload, Base64) is written to SharedPreferences. Nothing
 * readable is persisted and no secret is ever logged.
 */
class KickTokenStore(
    context: Context,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun save(tokens: KickTokens) {
        val plain = json.encodeToString(KickTokens.serializer(), tokens)
        prefs.edit().putString(KEY_TOKENS, encrypt(plain)).apply()
    }

    fun load(): KickTokens? {
        val stored = prefs.getString(KEY_TOKENS, null) ?: return null
        return runCatching {
            json.decodeFromString(KickTokens.serializer(), decrypt(stored))
        }.getOrElse {
            clear()
            null
        }
    }

    fun clear() {
        prefs.edit().remove(KEY_TOKENS).apply()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val ciphertext = cipher.doFinal(plain.encodeToByteArray())
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val payload = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        return "$iv:$payload"
    }

    private fun decrypt(stored: String): String {
        val (ivPart, payloadPart) = stored.split(':', limit = 2)
        val iv = Base64.decode(ivPart, Base64.NO_WRAP)
        val payload = Base64.decode(payloadPart, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
        return cipher.doFinal(payload).decodeToString()
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val PREFS = "kick_auth"
        const val KEY_TOKENS = "tokens"
        const val KEY_ALIAS = "kick_token_key"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
    }
}
