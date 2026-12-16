package com.github.andreyasadchy.xtra.ui.player

import com.github.andreyasadchy.xtra.model.ui.CustomProxy
import com.github.andreyasadchy.xtra.ui.tv.TvAdblockBackupPolicy
import com.github.andreyasadchy.xtra.ui.tv.TvExperimentalAdblock
import com.github.andreyasadchy.xtra.ui.tv.TvProxyStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class Release1422AdblockTest {

    @Before
    fun setUp() {
        TvAdblockBackupPolicy.clearWinnersForTest()
        TvProxyStatus.clearFailedForTest()
    }

    @After
    fun tearDown() {
        TvAdblockBackupPolicy.clearWinnersForTest()
        TvProxyStatus.clearFailedForTest()
    }

    // -------------------------------------------------------------------------
    // 1. Retired Swap+ automatic migration to Classic Swap
    // -------------------------------------------------------------------------

    @Test
    fun swapPlusMigration_switchesMobileAndTvUsersAutomaticallyToClassicSwap() {
        // Mobile user who had Swap+ enabled (even if player_adblock was somehow false) -> migrates to Swap
        val mobileSwapPlus = TvExperimentalAdblock.computeNormalizedAdblockPrefs(
            swapPlusWasEnabled = true,
            expEnabled = false,
            customProxyEnabled = false,
            streamProxyEnabled = false,
            swapEnabled = false,
            isTv = false,
        )
        assertTrue(mobileSwapPlus.clearSwapPlus)
        assertTrue(mobileSwapPlus.enableSwap)
        assertFalse(mobileSwapPlus.disableProxies)

        // TV user who had Swap+ enabled + Swap already true -> clears stale Swap+ flag cleanly
        val tvSwapPlus = TvExperimentalAdblock.computeNormalizedAdblockPrefs(
            swapPlusWasEnabled = true,
            expEnabled = false,
            customProxyEnabled = false,
            streamProxyEnabled = false,
            swapEnabled = true,
            isTv = true,
        )
        assertTrue(tvSwapPlus.clearSwapPlus)
        assertFalse(tvSwapPlus.enableSwap)
        assertFalse(tvSwapPlus.disableProxies)

        // User on Custom Proxy with stale Swap+ flag -> clears Swap+ WITHOUT disabling their proxy
        val proxyUser = TvExperimentalAdblock.computeNormalizedAdblockPrefs(
            swapPlusWasEnabled = true,
            expEnabled = false,
            customProxyEnabled = true,
            streamProxyEnabled = false,
            swapEnabled = false,
            isTv = false,
        )
        assertTrue(proxyUser.clearSwapPlus)
        assertFalse(proxyUser.enableSwap)
        assertFalse(proxyUser.disableProxies)

        // User on Adblock VOD -> keeps VOD and disables conflicting proxies if any
        val vodUser = TvExperimentalAdblock.computeNormalizedAdblockPrefs(
            swapPlusWasEnabled = false,
            expEnabled = true,
            customProxyEnabled = true,
            streamProxyEnabled = false,
            swapEnabled = false,
            isTv = true,
        )
        assertFalse(vodUser.clearSwapPlus)
        assertTrue(vodUser.enableSwap)
        assertTrue(vodUser.disableProxies)

        // Normal Classic Swap user -> no unnecessary pref writes
        val normalUser = TvExperimentalAdblock.computeNormalizedAdblockPrefs(
            swapPlusWasEnabled = false,
            expEnabled = false,
            customProxyEnabled = false,
            streamProxyEnabled = false,
            swapEnabled = true,
            isTv = true,
        )
        assertFalse(normalUser.clearSwapPlus)
        assertFalse(normalUser.enableSwap)
        assertFalse(normalUser.disableProxies)
    }

    // -------------------------------------------------------------------------
    // 2. Early proxy interleaving after top 5 direct players
    // -------------------------------------------------------------------------

    @Test
    fun classicSwapInterleavesEarlyProxyBatchAfterTopFiveDirectPlayers() {
        val lastResort = TvAdblockBackupPolicy.buildLastResortProxyCandidates(
            channelLogin = "zerator",
            supportedCodecs = "av1,h265,h264",
            configuredProxies = emptyList(),
            isHostFailed = { false },
            timeZoneId = "Europe/Paris",
        )
        val candidates = TvAdblockBackupPolicy.buildClassicSwapCandidates(
            savedSwaps = emptyList(),
            adblockEnabled = true,
            lastResortProxies = lastResort,
        )

        // First 5 candidates must stay pure direct players (zero proxies touched when direct works)
        assertEquals(5, TvAdblockBackupPolicy.FAST_DIRECT_HEAD_COUNT)
        assertTrue(candidates.take(5).none { it.isProxy })
        assertEquals("android/autoplay", "${candidates[0].platform}/${candidates[0].playerType}")
        assertEquals("ps4/site", "${candidates[1].platform}/${candidates[1].playerType}")
        assertEquals("android/site", "${candidates[2].platform}/${candidates[2].playerType}")
        assertEquals("web/frontpage", "${candidates[3].platform}/${candidates[3].playerType}")
        assertEquals("web/site", "${candidates[4].platform}/${candidates[4].playerType}")

        // Positions 5..8 must be the first 4 diverse last-resort proxies (fast midroll recovery)
        val earlyProxies = candidates.subList(5, 9)
        assertTrue(earlyProxies.all { it.isProxy && !it.isUserConfiguredProxy })

        // Remaining direct players still appear right after the early proxy batch
        val remainingStart = candidates[9]
        assertFalse(remainingStart.isProxy)
        assertTrue(candidates.drop(9).any { it.platform == "web" && it.playerType == "dashboard" })
        // Remaining tail proxies follow after the tail direct players
        assertTrue(candidates.last().isProxy)
    }

    // -------------------------------------------------------------------------
    // 3. Regional proximity & provider diversity for last-resort proxies
    // -------------------------------------------------------------------------

    @Test
    fun lastResortProxies_favorRegionalProximityAndDiversifyProviders() {
        // Simulate exact DB rows from MainViewModel.updateProxies (4 Luminous hosts consecutively at positions 0..3,
        // and lb-na/lb-sa/lb-as seeded with enabled = false, addQueryParams = true)
        val dbProxies = listOf(
            CustomProxy("eu.luminous.dev/live/\$channel", addQueryParams = true, position = 0, enabled = true),
            CustomProxy("eu2.luminous.dev/live/\$channel", addQueryParams = true, position = 1, enabled = true),
            CustomProxy("eu3.luminous.dev/live/\$channel", addQueryParams = true, position = 2, enabled = true),
            CustomProxy("as.luminous.dev/live/\$channel", addQueryParams = true, position = 3, enabled = true),
            CustomProxy("twitch-al.nadeko.net/live/\$channel", addQueryParams = true, position = 4, enabled = true),
            CustomProxy("lb-eu.cdn-perfprod.com/live/\$channel", addQueryParams = true, position = 5, enabled = true),
            CustomProxy("lb-eu2.cdn-perfprod.com/live/\$channel", addQueryParams = true, position = 6, enabled = true),
            CustomProxy("lb-na.cdn-perfprod.com/live/\$channel", addQueryParams = true, position = 7, enabled = false),
            CustomProxy("lb-sa.cdn-perfprod.com/live/\$channel", addQueryParams = true, position = 8, enabled = false),
            CustomProxy("lb-as.cdn-perfprod.com/live/\$channel", addQueryParams = true, position = 9, enabled = false),
        )

        // North America: lb-na auto-activates for last-resort fallback and comes FIRST, followed by diverse EU providers
        val naList = TvAdblockBackupPolicy.buildLastResortProxyCandidates(
            channelLogin = "shroud",
            supportedCodecs = "av1,h265,h264",
            configuredProxies = dbProxies,
            isHostFailed = { false },
            timeZoneId = "America/New_York",
        )
        assertEquals("lb-na.cdn-perfprod.com", naList[0].proxyHost)
        assertTrue(naList[0].playerType.startsWith("https://lb-na.cdn-perfprod.com/live/shroud?"))
        val naTop3Providers = naList.take(3).map { it.proxyHost!!.substringAfter('.') }.toSet()
        assertEquals(3, naTop3Providers.size)

        // South America: lb-sa auto-activates and comes FIRST
        val saList = TvAdblockBackupPolicy.buildLastResortProxyCandidates(
            channelLogin = "gaules",
            supportedCodecs = "av1,h265,h264",
            configuredProxies = dbProxies,
            isHostFailed = { false },
            timeZoneId = "America/Sao_Paulo",
        )
        assertEquals("lb-sa.cdn-perfprod.com", saList[0].proxyHost)

        // Europe: first 3 proxies come from 3 distinct providers (luminous, nadeko, cdn-perfprod)
        val euList = TvAdblockBackupPolicy.buildLastResortProxyCandidates(
            channelLogin = "kamet0",
            supportedCodecs = "av1,h265,h264",
            configuredProxies = dbProxies,
            isHostFailed = { false },
            timeZoneId = "Europe/Paris",
        )
        val euTop3Hosts = euList.take(3).map { it.proxyHost }
        assertTrue("eu.luminous.dev" in euTop3Hosts)
        assertTrue("twitch-al.nadeko.net" in euTop3Hosts)
        assertTrue("lb-eu.cdn-perfprod.com" in euTop3Hosts)

        // Asia: an Asian proxy comes first
        val asList = TvAdblockBackupPolicy.buildLastResortProxyCandidates(
            channelLogin = "fps_shaka",
            supportedCodecs = "av1,h265,h264",
            configuredProxies = dbProxies,
            isHostFailed = { false },
            timeZoneId = "Asia/Tokyo",
        )
        assertTrue(asList[0].proxyHost == "as.luminous.dev" || asList[0].proxyHost == "lb-as.cdn-perfprod.com")

        // Default list (empty DB) includes NA, SA, and AS proxies with lb-na first for Americas
        val defaultNa = TvAdblockBackupPolicy.buildLastResortProxyCandidates(
            channelLogin = "shroud",
            supportedCodecs = "av1,h265,h264",
            configuredProxies = emptyList(),
            isHostFailed = { false },
            timeZoneId = "America/Los_Angeles",
        )
        assertEquals("lb-na.cdn-perfprod.com", defaultNa[0].proxyHost)
        assertTrue(defaultNa[0].playerType.startsWith("https://lb-na.cdn-perfprod.com/live/shroud?"))
        assertTrue(defaultNa.any { it.proxyHost == "lb-sa.cdn-perfprod.com" })
        assertTrue(defaultNa.any { it.proxyHost == "lb-as.cdn-perfprod.com" })
    }

    // -------------------------------------------------------------------------
    // 4. Transient proxy cooldown (45s) vs 403 geo-block vs hard 10-min ban
    // -------------------------------------------------------------------------

    @Test
    fun fallbackProxyFailure_usesShortTransientCooldownOnTimeoutsAndOverload() {
        val geoBlocked = HashSet<String>()
        val t0 = 1_000_000L

        // Timeout (0) & 503 overload -> 45s transient cooldown, NOT 10 minutes
        ExoPlayerService.recordFallbackProxyFailure("eu.luminous.dev", 0, geoBlocked, nowMs = t0)
        ExoPlayerService.recordFallbackProxyFailure("lb-na.cdn-perfprod.com", 503, geoBlocked, nowMs = t0)
        assertTrue(TvProxyStatus.isFailed("eu.luminous.dev", nowMs = t0 + 44_000L))
        assertFalse(TvProxyStatus.isFailed("eu.luminous.dev", nowMs = t0 + 45_001L))
        assertTrue(TvProxyStatus.isFailed("lb-na.cdn-perfprod.com", nowMs = t0 + 44_000L))
        assertFalse(TvProxyStatus.isFailed("lb-na.cdn-perfprod.com", nowMs = t0 + 45_001L))
        assertTrue(geoBlocked.isEmpty())

        // HTTP 403 -> channel-only geo-block, NOT globally failed
        ExoPlayerService.recordFallbackProxyFailure("twitch-al.nadeko.net", 403, geoBlocked, nowMs = t0)
        assertTrue("twitch-al.nadeko.net" in geoBlocked)
        assertFalse(TvProxyStatus.isFailed("twitch-al.nadeko.net", nowMs = t0 + 1_000L))

        // Hard HTTP 404 -> full 10-minute ban
        ExoPlayerService.recordFallbackProxyFailure("dead.proxy.dev", 404, geoBlocked, nowMs = t0)
        assertTrue(TvProxyStatus.isFailed("dead.proxy.dev", nowMs = t0 + 5 * 60_000L))
        assertFalse(TvProxyStatus.isFailed("dead.proxy.dev", nowMs = t0 + 10 * 60_000L + 1L))
    }

    // -------------------------------------------------------------------------
    // 5. Tablet landscape vs narrow phone media card density
    // -------------------------------------------------------------------------

    @Test
    fun mobileCardDensity_keepsProfilePictureAndBadgesOnTabletLandscape() {
        val full = com.github.andreyasadchy.xtra.ui.mobile.MobileUi.MobileCardDensity.FULL
        val compact = com.github.andreyasadchy.xtra.ui.mobile.MobileUi.MobileCardDensity.COMPACT
        val ultra = com.github.andreyasadchy.xtra.ui.mobile.MobileUi.MobileCardDensity.ULTRA_COMPACT

        // Tablet landscape (default 3 cols on 1000-1280dp screen -> 333-426dp per card) -> FULL (profile pic + badges shown!)
        assertEquals(full, com.github.andreyasadchy.xtra.ui.mobile.MobileUi.resolveMobileCardDensity(1024, 3))
        assertEquals(full, com.github.andreyasadchy.xtra.ui.mobile.MobileUi.resolveMobileCardDensity(1200, 3))
        // Tablet landscape 4 cols (256dp per card) -> COMPACT (profile pic still shown!)
        assertEquals(compact, com.github.andreyasadchy.xtra.ui.mobile.MobileUi.resolveMobileCardDensity(1024, 4))
        // Tablet portrait (default 2 cols on 768dp screen -> 384dp per card) -> FULL
        assertEquals(full, com.github.andreyasadchy.xtra.ui.mobile.MobileUi.resolveMobileCardDensity(768, 2))

        // Phone portrait (390dp): 1 col -> FULL, 2 cols -> COMPACT, 3 cols -> ULTRA_COMPACT (unchanged)
        assertEquals(full, com.github.andreyasadchy.xtra.ui.mobile.MobileUi.resolveMobileCardDensity(390, 1))
        assertEquals(compact, com.github.andreyasadchy.xtra.ui.mobile.MobileUi.resolveMobileCardDensity(390, 2))
        assertEquals(ultra, com.github.andreyasadchy.xtra.ui.mobile.MobileUi.resolveMobileCardDensity(390, 3))
    }
}
