package com.github.andreyasadchy.xtra.ui.tv

import com.github.andreyasadchy.xtra.model.ui.CustomProxy
import com.github.andreyasadchy.xtra.model.ui.VideoSwap
import com.github.andreyasadchy.xtra.util.TwitchApiHelper
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI
import java.net.URLEncoder

/**
 * Shared ad-blocker backup selection policy for both **Classic Swap** and **Swap+**:
 * - Direct VAFT 2026 + Desktop candidates (including dual Android Client-IDs: Mobile `kd1unb...` THEN TV `ue6666...`,
 *   anonymous `web/site`, `web/frontpage`, `ios/site`, `ps5/site`, `web/channel_home_live`, `web/dashboard`, `web/mobile_web`).
 * - Built-in HLS proxy last-resort fallback (only reached if every direct player is ad-laden or unreachable).
 * - Session winner memory that **never bans any direct player**:
 *   - Direct winner -> promoted to #1 (all other direct players stay behind it).
 *   - Last-resort proxy winner -> keeps #1 direct player FIRST (so playback returns to direct as soon as Twitch stops
 *     serving ads on the user's IP), places the working proxy #2 (fast <1s fallback if IP is still ad-targeted),
 *     and keeps every remaining direct player and proxy behind it.
 * - Probing cadence: probes candidate #1 **alone** (1 single request when #1 succeeds), then probes remaining
 *   candidates in **pairs of 2** (with priority preservation and zero missed clean players) when urgent, or 1-by-1
 *   during calm Swap+ background warm-up.
 */
object TvAdblockBackupPolicy {

    enum class Engine {
        CLASSIC_SWAP,
        SWAP_PLUS,
    }

    const val PROXY_PLATFORM = "xtra_custom_proxy"
    const val WINNER_TTL_MS = 15 * 60_000L
    const val PAIR_PRIORITY_GRACE_MS = 250L

    /** Number of top direct players probed before trying the first batch of diverse last-resort proxies. */
    internal const val FAST_DIRECT_HEAD_COUNT = 5

    /** Number of diverse last-resort proxies tried right after the top direct players (before niche web players). */
    internal const val EARLY_PROXY_BATCH_SIZE = 4

    /** Built-in public HLS proxy templates (matching MainViewModel.updateProxies) used only as last-resort fallback. */
    val DEFAULT_LAST_RESORT_HLS_PROXIES: List<String> = listOf(
        "eu.luminous.dev/live/\$channel",
        "twitch-al.nadeko.net/live/\$channel",
        "lb-eu.cdn-perfprod.com/live/\$channel",
        "lb-na.cdn-perfprod.com/live/\$channel",
        "eu2.luminous.dev/live/\$channel",
        "lb-eu2.cdn-perfprod.com/live/\$channel",
        "eu3.luminous.dev/live/\$channel",
        "lb-eu3.cdn-perfprod.com/live/\$channel",
        "lb-eu4.cdn-perfprod.com/live/\$channel",
        "lb-eu5.cdn-perfprod.com/live/\$channel",
        "as.luminous.dev/live/\$channel",
        "lb-sa.cdn-perfprod.com/live/\$channel",
        "lb-as.cdn-perfprod.com/live/\$channel",
    )

    private val BUILTIN_REGIONAL_FALLBACK_HOSTS = setOf(
        "lb-na.cdn-perfprod.com",
        "lb-sa.cdn-perfprod.com",
        "lb-as.cdn-perfprod.com",
        "as.luminous.dev",
    )

    data class BackupCandidate(
        val platform: String,
        val playerType: String,
        val clientIdOverride: String? = null,
        val isProxy: Boolean = false,
        val isUserConfiguredProxy: Boolean = false,
        val proxyHost: String? = null,
        val sourcePosition: Int = -1,
        val useAuthToken: Boolean = false,
    ) {
        val cidTag: String?
            get() = when (clientIdOverride) {
                TwitchApiHelper.ANDROID_MOBILE_CLIENT_ID -> "kd1unb"
                TwitchApiHelper.ANDROID_TV_CLIENT_ID -> "ue6666"
                TwitchApiHelper.WEB_CLIENT_ID -> "kimne"
                else -> null
            }

        val key: String
            get() = if (isProxy) {
                "proxy:${(proxyHost ?: extractHost(playerType) ?: playerType).lowercase()}"
            } else {
                val authSuffix = if (useAuthToken) ":auth" else ""
                "$platform/$playerType:${clientIdOverride ?: "default"}$authSuffix"
            }

        val logLabel: String
            get() = if (isProxy) {
                "proxy:${proxyHost ?: extractHost(playerType) ?: "hls"}"
            } else {
                val tag = cidTag
                if (tag != null) "$platform/$playerType[$tag]" else "$platform/$playerType"
            }

        fun badgeLabel(height: Int? = null): String {
            if (isProxy) {
                val host = proxyHost ?: extractHost(playerType)
                val base = if (!host.isNullOrBlank()) TvProxyStatus.displayName(host) else "Proxy"
                val h = height?.takeIf { it > 0 }
                return if (h != null) "$base · ${h}p" else base
            }
            val base = when {
                platform.equals("ios", ignoreCase = true) && playerType.equals("site", ignoreCase = true) -> "ios"
                platform.equals("ps4", ignoreCase = true) && playerType.equals("site", ignoreCase = true) -> "ps4"
                platform.equals("ps5", ignoreCase = true) && playerType.equals("site", ignoreCase = true) -> "ps5"
                platform.equals("android", ignoreCase = true) && playerType.equals("site", ignoreCase = true) -> "android"
                platform.equals("android", ignoreCase = true) && playerType.equals("picture-by-picture", ignoreCase = true) -> "android pbp"
                else -> playerType.substringAfterLast('/').trim().ifEmpty { "backup" }
            }
            val h = height?.takeIf { it > 0 }
            return if (h != null) "$base · ${h}p" else base
        }

        /** Live probing label shown in the adblock badge while this candidate is being tested (e.g. `ps4…`, `autoplay…`). */
        fun probingBadgeLabel(): String = "${badgeLabel(null)}…"
    }

    /** Default Swap+ direct candidates: `web/frontpage` #1, then VAFT 2026 + dual Android autoplay. */
    val SWAP_PLUS_DIRECT_CANDIDATES: List<BackupCandidate> = listOf(
        BackupCandidate("web", "frontpage"),
        BackupCandidate("web", "site"),
        BackupCandidate("ios", "site"),
        BackupCandidate("ps5", "site"),
        BackupCandidate("web", "channel_home_live"),
        BackupCandidate("web", "dashboard"),
        BackupCandidate("web", "mobile_web"),
        BackupCandidate("web", "embed"),
        BackupCandidate("web", "thunderdome"),
        BackupCandidate("android", "autoplay", clientIdOverride = TwitchApiHelper.ANDROID_MOBILE_CLIENT_ID),
        BackupCandidate("android", "autoplay", clientIdOverride = TwitchApiHelper.ANDROID_TV_CLIENT_ID),
        BackupCandidate("web", "picture-by-picture"),
    )

    /**
     * Default Classic Swap direct candidates: full Source-quality profiles first (`ps4/site`, `android/site`,
     * `android/mobile_feed`, `web/frontpage`, `web/site`, `ios/site`, `ps5/site`), followed by `android/autoplay`
     * (mobile then TV), `android/picture-by-picture`, and the remaining web fallback player types.
     *
     * When the user is signed in (`includeSignedInFallback = true`), each profile in
     * [CLASSIC_SWAP_SIGNED_IN_PAIRED_KEYS] alternates **signed-in -> anonymous** in place so both logged-in
     * and signed-out clean tokens are discovered immediately in <1 s.
     */
    val CLASSIC_SWAP_DEFAULT_DIRECT_CANDIDATES: List<BackupCandidate> = listOf(
        BackupCandidate("ps4", "site"),
        BackupCandidate("android", "site", clientIdOverride = TwitchApiHelper.ANDROID_MOBILE_CLIENT_ID),
        BackupCandidate("android", "mobile_feed", clientIdOverride = TwitchApiHelper.ANDROID_MOBILE_CLIENT_ID),
        BackupCandidate("web", "frontpage"),
        BackupCandidate("web", "site"),
        BackupCandidate("ios", "site"),
        BackupCandidate("ps5", "site"),
        BackupCandidate("android", "autoplay", clientIdOverride = TwitchApiHelper.ANDROID_MOBILE_CLIENT_ID),
        BackupCandidate("android", "autoplay", clientIdOverride = TwitchApiHelper.ANDROID_TV_CLIENT_ID),
        BackupCandidate("android", "picture-by-picture", clientIdOverride = TwitchApiHelper.ANDROID_MOBILE_CLIENT_ID),
        BackupCandidate("web", "channel_home_live"),
        BackupCandidate("web", "dashboard"),
        BackupCandidate("web", "mobile_web"),
        BackupCandidate("web", "picture-by-picture"),
        BackupCandidate("web", "embed"),
        BackupCandidate("web", "popout"),
        BackupCandidate("web", "thunderdome"),
    )

    /**
     * Core direct profiles that alternate **signed-in -> anonymous** when the user has a Twitch account token
     * enabled for streams (source-quality profiles first, then mobile `autoplay`).
     */
    internal val CLASSIC_SWAP_SIGNED_IN_PAIRED_KEYS: Set<String> = setOf(
        BackupCandidate("ps4", "site").key,
        BackupCandidate("android", "site", clientIdOverride = TwitchApiHelper.ANDROID_MOBILE_CLIENT_ID).key,
        BackupCandidate("android", "mobile_feed", clientIdOverride = TwitchApiHelper.ANDROID_MOBILE_CLIENT_ID).key,
        BackupCandidate("web", "frontpage").key,
        BackupCandidate("web", "site").key,
        BackupCandidate("ios", "site").key,
        BackupCandidate("ps5", "site").key,
        BackupCandidate("android", "autoplay", clientIdOverride = TwitchApiHelper.ANDROID_MOBILE_CLIENT_ID).key,
    )

    private data class WinnerEntry(
        val key: String,
        val isProxy: Boolean,
        val recordedAtMs: Long,
    )

    private val winners = HashMap<Engine, WinnerEntry>(2)

    fun recordWinner(
        engine: Engine,
        candidate: BackupCandidate,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        synchronized(winners) {
            winners[engine] = WinnerEntry(
                key = candidate.key,
                isProxy = candidate.isProxy,
                recordedAtMs = nowMs,
            )
        }
    }

    internal fun currentWinner(
        engine: Engine,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<String, Boolean>? = synchronized(winners) {
        val entry = winners[engine] ?: return null
        if (nowMs - entry.recordedAtMs > WINNER_TTL_MS) {
            winners.remove(engine)
            null
        } else {
            entry.key to entry.isProxy
        }
    }

    fun clearWinnersForTest() {
        synchronized(winners) { winners.clear() }
    }

    /** Extracts a normalized lowercase hostname (without leading `www.`) using pure JVM [URI]. */
    fun extractHost(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        val host = runCatching { URI(withScheme).host }.getOrNull()
            ?: trimmed.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':')
        return host.trim().lowercase().removePrefix("www.").takeIf { it.isNotEmpty() }
    }

    /**
     * Expands an HLS proxy template (e.g. `eu.luminous.dev/live/$channel`) for [channelLogin] with Twitch
     * query parameters (`allow_source`, `allow_audio_only`, `fast_bread`, `include_unavailable`, `supported_codecs`).
     * Pure JVM (no Android `Uri` dependency) so it runs identically in unit tests and on device.
     */
    fun expandHlsProxyUrl(
        template: String,
        channelLogin: String,
        supportedCodecs: String?,
        addQueryParams: Boolean = true,
    ): String? {
        val trimmed = template.trim().takeIf { it.isNotEmpty() } ?: return null
        val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        val replaced = withScheme.replace("\$channel", channelLogin.trim().lowercase())
        if (!addQueryParams) return replaced

        val existingQuery = replaced.substringAfter('?', "")
        val existingKeys = existingQuery
            .split('&')
            .filter { it.isNotBlank() }
            .map { it.substringBefore('=').lowercase() }
            .toSet()

        val extra = ArrayList<String>(5)
        if ("allow_source" !in existingKeys) extra.add("allow_source=true")
        if ("allow_audio_only" !in existingKeys) extra.add("allow_audio_only=true")
        if ("fast_bread" !in existingKeys) extra.add("fast_bread=true")
        if ("include_unavailable" !in existingKeys) extra.add("include_unavailable=true")
        val codecs = supportedCodecs?.trim().orEmpty()
        if (codecs.isNotEmpty() && "supported_codecs" !in existingKeys) {
            extra.add("supported_codecs=${URLEncoder.encode(codecs, "UTF-8")}")
        }
        if (extra.isEmpty()) return replaced
        val sep = if (existingQuery.isEmpty()) "?" else "&"
        return "$replaced$sep${extra.joinToString("&")}"
    }

    private enum class ProxyRegion { EU, NA, SA, AS }

    private fun detectUserRegion(timeZoneId: String?): ProxyRegion {
        val tz = timeZoneId?.trim().orEmpty()
        if (tz.startsWith("Asia/", ignoreCase = true) ||
            tz.startsWith("Australia/", ignoreCase = true) ||
            tz.startsWith("Pacific/Auckland", ignoreCase = true) ||
            tz.startsWith("Pacific/Tokyo", ignoreCase = true)
        ) {
            return ProxyRegion.AS
        }
        if (tz.startsWith("Brazil/", ignoreCase = true) ||
            tz.contains("Sao_Paulo", ignoreCase = true) ||
            tz.contains("Buenos_Aires", ignoreCase = true) ||
            tz.contains("Santiago", ignoreCase = true) ||
            tz.contains("Bogota", ignoreCase = true) ||
            tz.contains("Lima", ignoreCase = true) ||
            tz.contains("Montevideo", ignoreCase = true) ||
            tz.contains("Caracas", ignoreCase = true)
        ) {
            return ProxyRegion.SA
        }
        if (tz.startsWith("America/", ignoreCase = true) ||
            tz.startsWith("US/", ignoreCase = true) ||
            tz.startsWith("Canada/", ignoreCase = true) ||
            tz.startsWith("Mexico/", ignoreCase = true) ||
            tz.startsWith("Pacific/Honolulu", ignoreCase = true)
        ) {
            return ProxyRegion.NA
        }
        return ProxyRegion.EU
    }

    private fun proxyHostRegion(host: String): ProxyRegion? = when {
        host.startsWith("lb-na.") || host.startsWith("na.") || host.startsWith("us.") -> ProxyRegion.NA
        host.startsWith("lb-sa.") || host.startsWith("sa.") -> ProxyRegion.SA
        host.startsWith("lb-as.") || host.startsWith("as.") -> ProxyRegion.AS
        host.startsWith("lb-eu") || host.startsWith("eu") || host.contains("nadeko") -> ProxyRegion.EU
        else -> null
    }

    private fun proxyProviderFamily(host: String): String = when {
        host.endsWith("luminous.dev") -> "luminous"
        host.endsWith("nadeko.net") -> "nadeko"
        host.endsWith("cdn-perfprod.com") -> "perfprod"
        else -> host
    }

    /**
     * Reorders automatic last-resort proxies by regional proximity and provider diversity (round-robin across
     * `luminous`, `nadeko`, `cdn-perfprod`, etc.) so a single provider outage or distant EU server never stalls
     * midroll recovery for European, North/South American, or Asian viewers.
     */
    internal fun diversifyLastResortProxies(
        candidates: List<BackupCandidate>,
        timeZoneId: String = java.util.TimeZone.getDefault().id,
    ): List<BackupCandidate> {
        if (candidates.size <= 1) return candidates
        val userRegion = detectUserRegion(timeZoneId)
        val regionOrder = when (userRegion) {
            ProxyRegion.NA -> listOf(ProxyRegion.NA, ProxyRegion.EU, ProxyRegion.SA, ProxyRegion.AS)
            ProxyRegion.SA -> listOf(ProxyRegion.SA, ProxyRegion.NA, ProxyRegion.EU, ProxyRegion.AS)
            ProxyRegion.AS -> listOf(ProxyRegion.AS, ProxyRegion.NA, ProxyRegion.EU, ProxyRegion.SA)
            ProxyRegion.EU -> listOf(ProxyRegion.EU, ProxyRegion.NA, ProxyRegion.AS, ProxyRegion.SA)
        }
        val regionRank: (BackupCandidate) -> Int = { cand ->
            val r = cand.proxyHost?.let(::proxyHostRegion)
            if (r == null) 0 else regionOrder.indexOf(r).let { if (it >= 0) it else regionOrder.size }
        }

        // First put up to one best candidate matching the user's non-EU region (e.g. lb-na for Americas) right at #0,
        // then round-robin across provider families so we never hit 4 consecutive hosts on the same provider.
        val sortedByRegion = candidates.withIndex()
            .sortedWith(compareBy<IndexedValue<BackupCandidate>> { regionRank(it.value) }.thenBy { it.index })
            .map { it.value }

        val buckets = LinkedHashMap<String, ArrayDeque<BackupCandidate>>()
        for (cand in sortedByRegion) {
            val family = cand.proxyHost?.let(::proxyProviderFamily) ?: cand.key
            buckets.getOrPut(family) { ArrayDeque() }.addLast(cand)
        }
        val out = ArrayList<BackupCandidate>(candidates.size)
        while (out.size < candidates.size) {
            var progressed = false
            for (queue in buckets.values) {
                if (queue.isNotEmpty()) {
                    out.add(queue.removeFirst())
                    progressed = true
                }
            }
            if (!progressed) break
        }
        return out
    }

    /**
     * Builds last-resort built-in HLS proxy candidates for [channelLogin], preferring enabled entries from
     * [configuredProxies] (or [DEFAULT_LAST_RESORT_HLS_PROXIES] if none are stored), while skipping any host
     * already present in [excludedHosts] (e.g. user ads-only proxies, offline proxies, or 403 geo-blocked hosts).
     */
    fun buildLastResortProxyCandidates(
        channelLogin: String,
        supportedCodecs: String?,
        configuredProxies: List<CustomProxy>,
        excludedHosts: Set<String> = emptySet(),
        isHostFailed: (String) -> Boolean = { TvProxyStatus.isFailed(it) },
        timeZoneId: String = java.util.TimeZone.getDefault().id,
    ): List<BackupCandidate> {
        val userRegion = detectUserRegion(timeZoneId)
        val eligibleCustom = configuredProxies
            .filter { proxy ->
                val url = proxy.url
                if (url.isNullOrBlank()) {
                    false
                } else if (proxy.enabled) {
                    true
                } else {
                    val host = extractHost(url)
                    host != null && host in BUILTIN_REGIONAL_FALLBACK_HOSTS && proxyHostRegion(host) == userRegion
                }
            }
            .sortedBy { it.position }
        val templates: List<Pair<String, Boolean>> = if (eligibleCustom.isNotEmpty()) {
            eligibleCustom.map { it.url!! to it.addQueryParams }
        } else {
            DEFAULT_LAST_RESORT_HLS_PROXIES.map { it to true }
        }
        val seenHosts = HashSet<String>(excludedHosts.map { it.lowercase() })
        val raw = ArrayList<BackupCandidate>(templates.size)
        for ((tpl, addParams) in templates) {
            val host = extractHost(tpl) ?: continue
            if (host in seenHosts || isHostFailed(host)) continue
            val expanded = expandHlsProxyUrl(tpl, channelLogin, supportedCodecs, addQueryParams = addParams) ?: continue
            seenHosts.add(host)
            raw.add(
                BackupCandidate(
                    platform = PROXY_PLATFORM,
                    playerType = expanded,
                    isProxy = true,
                    isUserConfiguredProxy = false,
                    proxyHost = host,
                )
            )
        }
        return diversifyLastResortProxies(raw, timeZoneId = timeZoneId)
    }

    /**
     * Builds the ordered Classic Swap candidate list:
     * 1. User-configured ads-only proxies ([userAdsOnlyProxies]) first, unchanged.
     * 2. Source-quality direct profiles first (`ps4/site`, `android/site`, `web/frontpage`, `web/site`, `ios/site`,
     *    `ps5/site`), then `android/autoplay` and remaining web fallbacks. When [includeSignedInFallback] is true
     *    (user signed in with stream tokens enabled), each core profile in [CLASSIC_SWAP_SIGNED_IN_PAIRED_KEYS]
     *    alternates **signed-in -> anonymous** right in place.
     * 3. Reachable built-in last-resort HLS proxies strictly at the end (only touched if every direct candidate fails
     *    or carries ads).
     * 4. Applies session winner memory ([applyWinnerPriority]) without ever banning any direct player.
     */
    fun buildClassicSwapCandidates(
        savedSwaps: List<VideoSwap>,
        adblockEnabled: Boolean,
        userAdsOnlyProxies: List<BackupCandidate> = emptyList(),
        lastResortProxies: List<BackupCandidate> = emptyList(),
        winnerKey: String? = null,
        winnerIsProxy: Boolean = false,
        includeSignedInFallback: Boolean = false,
    ): List<BackupCandidate> {
        val enabledSaved = savedSwaps
            .filter { it.enabled && !it.platform.isNullOrBlank() && !it.playerType.isNullOrBlank() }
            .sortedBy { it.position }

        val direct = ArrayList<BackupCandidate>(24)
        val seenKeys = HashSet<String>(32)
        fun addUnique(c: BackupCandidate) {
            if (seenKeys.add(c.key)) direct.add(c)
        }

        val isDefaultOrder = enabledSaved.isEmpty() ||
            (enabledSaved[0].platform == "android" && enabledSaved[0].playerType == "autoplay")

        if (adblockEnabled && isDefaultOrder) {
            CLASSIC_SWAP_DEFAULT_DIRECT_CANDIDATES.forEach(::addUnique)
            // Preserve any extra custom player types the user manually added
            for (swap in enabledSaved) {
                val plat = swap.platform!!
                val pType = swap.playerType!!
                if (plat == "android" && pType == "autoplay") continue
                addUnique(BackupCandidate(plat, pType))
            }
        } else {
            for (swap in enabledSaved) {
                val plat = swap.platform!!
                val pType = swap.playerType!!
                if (plat == "android" && pType == "autoplay") {
                    addUnique(BackupCandidate("android", "autoplay", clientIdOverride = TwitchApiHelper.ANDROID_MOBILE_CLIENT_ID))
                    addUnique(BackupCandidate("android", "autoplay", clientIdOverride = TwitchApiHelper.ANDROID_TV_CLIENT_ID))
                } else {
                    addUnique(BackupCandidate(plat, pType))
                }
            }
            if (adblockEnabled) {
                CLASSIC_SWAP_DEFAULT_DIRECT_CANDIDATES.forEach(::addUnique)
            }
        }

        val directExpanded = if (adblockEnabled && includeSignedInFallback) {
            val out = ArrayList<BackupCandidate>(direct.size + CLASSIC_SWAP_SIGNED_IN_PAIRED_KEYS.size)
            for (cand in direct) {
                if (!cand.isProxy && !cand.useAuthToken && cand.key in CLASSIC_SWAP_SIGNED_IN_PAIRED_KEYS) {
                    out.add(cand.copy(useAuthToken = true))
                }
                out.add(cand)
            }
            out
        } else {
            direct
        }

        val userProxyKeys = userAdsOnlyProxies.map { it.key }.toSet()
        val dedupedLastResort = lastResortProxies.filter { it.key !in userProxyKeys }

        val combined = userAdsOnlyProxies + directExpanded + dedupedLastResort
        return applyWinnerPriority(
            candidates = combined,
            winnerKey = winnerKey,
            winnerIsProxy = winnerIsProxy,
        )
    }

    /**
     * Builds the ordered Swap+ candidate list:
     * 1. [SWAP_PLUS_DIRECT_CANDIDATES] (`web/frontpage` #1, then `web/site`, `ios/site`, `ps5/site`, ..., dual `autoplay`).
     * 2. [lastResortProxies] at the very end (never touched unless all direct candidates fail or carry ads).
     * 3. Applies session winner memory ([applyWinnerPriority]) without ever banning any direct player.
     */
    fun buildSwapPlusCandidates(
        lastResortProxies: List<BackupCandidate> = emptyList(),
        winnerKey: String? = null,
        winnerIsProxy: Boolean = false,
    ): List<BackupCandidate> {
        val combined = SWAP_PLUS_DIRECT_CANDIDATES + lastResortProxies
        return applyWinnerPriority(
            candidates = combined,
            winnerKey = winnerKey,
            winnerIsProxy = winnerIsProxy,
        )
    }

    /**
     * Reorders [candidates] using the session winner while **never banning any direct player**:
     * - User-configured ads-only proxies (`isUserConfiguredProxy == true`) always stay untouched at the front.
     * - If the last winner was a **direct** player: promotes it to #1 right after user proxies; all other direct
     *   players and last-resort proxies stay intact right behind it.
     * - If the last winner was a **last-resort proxy**: keeps the #1 direct player FIRST (so playback immediately
     *   returns to direct as soon as Twitch stops putting ads on the user's IP), places the winning proxy #2 for
     *   a fast <1s fallback, and keeps every remaining direct player and proxy right behind it.
     */
    fun applyWinnerPriority(
        candidates: List<BackupCandidate>,
        winnerKey: String?,
        winnerIsProxy: Boolean,
    ): List<BackupCandidate> {
        if (winnerKey.isNullOrBlank() || candidates.size <= 1) return candidates
        val userProxies = candidates.filter { it.isUserConfiguredProxy }
        val rest = candidates.filterNot { it.isUserConfiguredProxy }
        val winIdx = rest.indexOfFirst { it.key == winnerKey }
        if (winIdx < 0) return candidates

        val winner = rest[winIdx]
        val withoutWinner = rest.filterIndexed { idx, _ -> idx != winIdx }
        val reorderedRest = if (!winnerIsProxy) {
            listOf(winner) + withoutWinner
        } else {
            val topDirectIdx = withoutWinner.indexOfFirst { !it.isProxy }
            if (topDirectIdx >= 0) {
                val topDirect = withoutWinner[topDirectIdx]
                val remaining = withoutWinner.filterIndexed { idx, _ -> idx != topDirectIdx }
                listOf(topDirect, winner) + remaining
            } else {
                listOf(winner) + withoutWinner
            }
        }
        return userProxies + reorderedRest
    }

    /**
     * Probes [candidates] with the agreed stealth & speed strategy:
     * - Candidate #1 is **always** probed alone (1 single request when #1 succeeds).
     * - If [usePairsAfterFirst] is `false`: probes remaining candidates strictly 1-by-1.
     * - If [usePairsAfterFirst] is `true`: probes remaining candidates in **pairs of 2** concurrently.
     *   Inside each pair `(first, second)`:
     *   - If `first` succeeds cleanly -> cancels `second` immediately and returns `first` (priority preserved).
     *   - If `first` fails -> awaits `second` completely so a clean `second` is **never missed**.
     *   - If `second` succeeds cleanly while `first` is still in flight -> waits up to [pairPriorityGraceMs] for
     *     `first` so a slightly slower higher-priority `first` still wins, otherwise cancels slow/dead `first`
     *     and immediately returns `second`.
     */
    suspend fun <T : Any> probeCandidates(
        candidates: List<BackupCandidate>,
        usePairsAfterFirst: Boolean,
        pairPriorityGraceMs: Long = PAIR_PRIORITY_GRACE_MS,
        probe: suspend (BackupCandidate) -> T?,
    ): Pair<BackupCandidate, T>? {
        if (candidates.isEmpty()) return null

        // Always probe candidate #1 alone first
        val firstCandidate = candidates[0]
        probe(firstCandidate)?.let { return firstCandidate to it }

        if (candidates.size == 1) return null

        if (!usePairsAfterFirst) {
            for (i in 1 until candidates.size) {
                val cand = candidates[i]
                probe(cand)?.let { return cand to it }
            }
            return null
        }

        var idx = 1
        while (idx < candidates.size) {
            val a = candidates[idx]
            val b = candidates.getOrNull(idx + 1)
            if (b == null) {
                probe(a)?.let { return a to it }
                break
            }
            val pairResult: Pair<BackupCandidate, T>? = coroutineScope {
                val d1 = async { probe(a) }
                val d2 = async { probe(b) }
                // Track which completes cleanly first while preserving priority for `a`
                val winner = kotlinx.coroutines.selects.select<Pair<Int, T?>> {
                    d1.onAwait { 1 to it }
                    d2.onAwait { 2 to it }
                }
                when (winner.first) {
                    1 -> {
                        val r1 = winner.second
                        if (r1 != null) {
                            d2.cancel()
                            a to r1
                        } else {
                            val r2 = d2.await()
                            if (r2 != null) b to r2 else null
                        }
                    }
                    else -> {
                        val r2 = winner.second
                        if (r2 != null) {
                            val r1 = if (pairPriorityGraceMs > 0L) {
                                withTimeoutOrNull(pairPriorityGraceMs) { d1.await() }
                            } else {
                                null
                            }
                            if (r1 != null) {
                                a to r1
                            } else {
                                d1.cancel()
                                b to r2
                            }
                        } else {
                            val r1 = d1.await()
                            if (r1 != null) a to r1 else null
                        }
                    }
                }
            }
            if (pairResult != null) return pairResult
            idx += 2
        }
        return null
    }
}
