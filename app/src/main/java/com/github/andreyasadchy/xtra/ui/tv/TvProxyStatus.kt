package com.github.andreyasadchy.xtra.ui.tv

import android.content.Context
import androidx.core.net.toUri
import com.github.andreyasadchy.xtra.XtraApp
import com.github.andreyasadchy.xtra.util.NetworkUtils.executeAsync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request

/**
 * TV: whether a custom proxy answers (green / red in the proxy panels), checked like the screen of the settings: its
 * "/ping" gives back an "online" value. Kept a few minutes.
 */
object TvProxyStatus {

    private class Result(val online: Boolean, val at: Long)

    private val results = HashMap<String, Result>()

    suspend fun check(context: Context, proxyUrl: String?): Boolean = withContext(Dispatchers.IO) {
        if (proxyUrl.isNullOrBlank()) {
            return@withContext false
        }
        synchronized(results) {
            results[proxyUrl]?.takeIf { System.currentTimeMillis() - it.at < 3 * 60_000L }?.let { return@withContext it.online }
        }
        val module = (context.applicationContext as XtraApp).xtraModule
        val url = (proxyUrl.toUri().takeIf { it.host != null } ?: "https://$proxyUrl".toUri()).buildUpon().apply {
            path("ping")
        }.build().toString()
        val online = try {
            module.okHttpClient.value.newCall(Request.Builder().url(url).build()).executeAsync().use { response ->
                // as.luminous.dev gives {"online": false} even when it works: an answer with "online" is enough
                module.json.decodeFromString<JsonObject>(response.body.string())["online"]?.jsonPrimitive != null
            }
        } catch (e: Exception) {
            false
        }
        synchronized(results) {
            results[proxyUrl] = Result(online, System.currentTimeMillis())
        }
        online
    }

    private const val FAILED_KEEP_MS = 10 * 60_000L
    internal const val TRANSIENT_FAILED_KEEP_MS = 45_000L
    internal const val PREWARM_INTERVAL_MS = 10 * 60_000L
    internal const val REACHABLE_TIMEOUT_MS = 3_000L

    private val failedUntil = HashMap<String, Long>()
    private val lastPrewarmAt = HashMap<String, Long>()

    /**
     * Player: whether a custom proxy can be reached at all (its "/ping" answers, whatever it says). Only no answer (no
     * connection, timeout) counts as offline: a proxy without "/ping" is still tried.
     */
    suspend fun reachable(context: Context, proxyUrl: String): Boolean = withContext(Dispatchers.IO) {
        val module = (context.applicationContext as XtraApp).xtraModule
        val url = (proxyUrl.toUri().takeIf { it.host != null } ?: "https://$proxyUrl".toUri()).buildUpon().apply {
            path("ping")
            clearQuery()
        }.build().toString()
        try {
            module.okHttpClient.value.newBuilder()
                .connectTimeout(REACHABLE_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
                .readTimeout(REACHABLE_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
                .callTimeout(REACHABLE_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
                .build()
                .newCall(Request.Builder().url(url).build()).executeAsync().use { true }
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Returns true once per [PREWARM_INTERVAL_MS] for a host that is not currently marked failed, claiming the
     * pre-warm slot so rapid channel zapping never spams `/ping` requests.
     */
    internal fun shouldPrewarmHost(host: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val normalized = host.trim().lowercase()
        if (normalized.isEmpty() || isFailed(normalized, nowMs)) return false
        synchronized(lastPrewarmAt) {
            val previous = lastPrewarmAt[normalized]
            if (previous != null && nowMs - previous < PREWARM_INTERVAL_MS) {
                return false
            }
            lastPrewarmAt[normalized] = nowMs
            return true
        }
    }

    /**
     * Checks reachability of ad-only and automatic Swap fallback proxies in the background (at most once every
     * 10 minutes per host) so dead proxies are marked failed before a mid-roll hits instead of burning probe time.
     */
    fun prewarmReachability(
        scope: kotlinx.coroutines.CoroutineScope,
        context: Context,
        hostUrls: List<Pair<String, String>>,
    ) {
        if (hostUrls.isEmpty()) return
        val appContext = context.applicationContext
        val seen = HashSet<String>(hostUrls.size)
        for ((rawHost, url) in hostUrls) {
            val host = rawHost.trim().lowercase()
            if (host.isEmpty() || !seen.add(host)) continue
            if (!shouldPrewarmHost(host)) continue
            scope.launch {
                if (!reachable(appContext, url)) {
                    markFailed(host)
                }
            }
        }
    }

    /** Player: a custom proxy offline or returning hard HTTP errors, skipped for 10 minutes. */
    fun markFailed(host: String, nowMs: Long = System.currentTimeMillis()) {
        synchronized(failedUntil) { failedUntil[host.trim().lowercase()] = nowMs + FAILED_KEEP_MS }
    }

    /** Player: a slow or timed-out fallback proxy, skipped briefly (45 s) instead of a 10-minute ban. */
    fun markTransientFailed(
        host: String,
        cooldownMs: Long = TRANSIENT_FAILED_KEEP_MS,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val normalized = host.trim().lowercase()
        val expiry = nowMs + cooldownMs
        synchronized(failedUntil) {
            val existing = failedUntil[normalized] ?: 0L
            if (expiry > existing) {
                failedUntil[normalized] = expiry
            }
        }
    }

    fun isFailed(host: String, nowMs: Long = System.currentTimeMillis()): Boolean = synchronized(failedUntil) {
        val normalized = host.trim().lowercase()
        val until = failedUntil[normalized] ?: return false
        if (nowMs < until) {
            true
        } else {
            failedUntil.remove(normalized)
            false
        }
    }

    internal fun clearFailedForTest() {
        synchronized(failedUntil) { failedUntil.clear() }
        synchronized(lastPrewarmAt) { lastPrewarmAt.clear() }
    }

    /**
     * Short name of a custom proxy for the status of the ad blocker: "eu.luminous.dev" gives "Proxy EU Luminous",
     * "twitch-al.nadeko.net" gives "Proxy Nadeko".
     */
    fun displayName(host: String): String {
        val parts = host.removePrefix("www.").split('.').filter { it.isNotBlank() }
        if (parts.size < 2) return "Proxy $host"
        val name = parts[parts.size - 2].replaceFirstChar { it.uppercase() }
        val region = parts.first().takeIf { parts.size > 2 && it.length <= 3 }?.uppercase()
        return listOfNotNull("Proxy", region, name).joinToString(" ")
    }

    /** A proxy edited or added: its status is checked again. */
    fun forget(proxyUrl: String?) {
        synchronized(results) { results.remove(proxyUrl) }
    }
}
