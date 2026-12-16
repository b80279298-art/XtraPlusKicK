package com.github.andreyasadchy.xtra.ui.player

import com.github.andreyasadchy.xtra.ui.tv.TvAdblockBackupPolicy
import com.github.andreyasadchy.xtra.ui.tv.TvProxyStatus
import com.github.andreyasadchy.xtra.util.TwitchApiHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class Release1423AdblockTest {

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
    // 1. Dec 2026 direct backup profiles + signed-in last-resort fallback + badges
    // -------------------------------------------------------------------------

    @Test
    fun classicSwapAlternatesSignedInAndAnonymousSourceProfilesFirst_andKeepsProxiesLast() {
        assertTrue(TwitchApiHelper.usesWebClientIdForPlatform("ps4"))
        assertFalse(TwitchApiHelper.usesWebClientIdForPlatform("android"))

        val proxies = TvAdblockBackupPolicy.buildLastResortProxyCandidates(
            channelLogin = "cauettv",
            supportedCodecs = "av1,h265,h264",
            configuredProxies = emptyList(),
            isHostFailed = { false },
            timeZoneId = "Europe/Paris",
        )
        val loggedOut = TvAdblockBackupPolicy.buildClassicSwapCandidates(
            savedSwaps = emptyList(),
            adblockEnabled = true,
            lastResortProxies = proxies,
            includeSignedInFallback = false,
        )
        assertTrue(loggedOut.none { it.useAuthToken })
        assertEquals("ps4/site", "${loggedOut[0].platform}/${loggedOut[0].playerType}")
        assertEquals("android/site", "${loggedOut[1].platform}/${loggedOut[1].playerType}")
        assertEquals("android/mobile_feed", "${loggedOut[2].platform}/${loggedOut[2].playerType}")
        assertEquals("web/frontpage", "${loggedOut[3].platform}/${loggedOut[3].playerType}")
        assertTrue(loggedOut.any { it.platform == "android" && it.playerType == "picture-by-picture" })

        val signedIn = TvAdblockBackupPolicy.buildClassicSwapCandidates(
            savedSwaps = emptyList(),
            adblockEnabled = true,
            lastResortProxies = proxies,
            includeSignedInFallback = true,
        )
        // Top profiles must alternate connected -> anonymous in place (source quality first, then autoplay)
        val expectedPairs = listOf(
            "ps4/site",
            "android/site",
            "android/mobile_feed",
            "web/frontpage",
            "web/site",
            "ios/site",
            "ps5/site",
            "android/autoplay",
        )
        expectedPairs.forEachIndexed { i, expected ->
            val authCand = signedIn[i * 2]
            val anonCand = signedIn[i * 2 + 1]
            assertEquals(expected, "${authCand.platform}/${authCand.playerType}")
            assertTrue("Expected auth candidate at index ${i * 2}", authCand.useAuthToken)
            assertEquals(expected, "${anonCand.platform}/${anonCand.playerType}")
            assertFalse("Expected anon candidate at index ${i * 2 + 1}", anonCand.useAuthToken)
            assertTrue(authCand.key != anonCand.key)
        }

        // Every direct candidate (auth + anon) must appear strictly before the first last-resort proxy
        val firstProxyIdx = signedIn.indexOfFirst { it.isProxy }
        assertTrue(firstProxyIdx >= expectedPairs.size * 2)
        assertTrue(signedIn.subList(0, firstProxyIdx).none { it.isProxy })
        assertTrue(signedIn.subList(firstProxyIdx, signedIn.size).all { it.isProxy && !it.isUserConfiguredProxy })
    }

    @Test
    fun backupCandidateBadgeLabels_formatActiveAndLiveProbingLabelsCleanly() {
        val ps4 = TvAdblockBackupPolicy.BackupCandidate("ps4", "site")
        assertEquals("ps4 · 1080p", ps4.badgeLabel(1080))
        assertEquals("ps4…", ps4.probingBadgeLabel())

        assertEquals("ps5 · 720p", TvAdblockBackupPolicy.BackupCandidate("ps5", "site").badgeLabel(720))
        assertEquals("ios", TvAdblockBackupPolicy.BackupCandidate("ios", "site").badgeLabel(null))

        val androidSite = TvAdblockBackupPolicy.BackupCandidate(
            "android",
            "site",
            clientIdOverride = TwitchApiHelper.ANDROID_MOBILE_CLIENT_ID,
        )
        assertEquals("android · 1080p", androidSite.badgeLabel(1080))
        assertEquals("android…", androidSite.probingBadgeLabel())

        val androidPbp = TvAdblockBackupPolicy.BackupCandidate(
            "android",
            "picture-by-picture",
            clientIdOverride = TwitchApiHelper.ANDROID_MOBILE_CLIENT_ID,
        )
        assertEquals("android pbp · 360p", androidPbp.badgeLabel(360))
        assertEquals("android pbp…", androidPbp.probingBadgeLabel())

        val proxy = TvAdblockBackupPolicy.BackupCandidate(
            platform = TvAdblockBackupPolicy.PROXY_PLATFORM,
            playerType = "https://eu.luminous.dev/live/test",
            isProxy = true,
            proxyHost = "eu.luminous.dev",
        )
        assertEquals("Proxy EU Luminous…", proxy.probingBadgeLabel())
    }

    // -------------------------------------------------------------------------
    // 2. Purple screen ("Commercial break in progress" / slate) detection
    // -------------------------------------------------------------------------

    @Test
    fun playlistStreamSourceNonLive_detectsSlateAndResetsOnLiveTag() {
        // Purple screen slate tag without stitched-ad DATERANGE -> detected as non-live
        assertTrue(
            ExoPlayerService.isPlaylistStreamSourceNonLive(
                listOf(
                    "#EXT-X-VERSION:3",
                    "#EXT-X-DATERANGE:ID=\"twitch-stream-source\",CLASS=\"twitch-stream-source\",X-TV-TWITCH-STREAM-SOURCE=\"slate\"",
                )
            )
        )
        // Stale slate tag followed by a newer live tag -> NOT falsely flagged
        assertFalse(
            ExoPlayerService.isPlaylistStreamSourceNonLive(
                listOf(
                    "#EXT-X-DATERANGE:ID=\"s1\",X-TV-TWITCH-STREAM-SOURCE=\"slate\"",
                    "#EXT-X-DATERANGE:ID=\"s2\",X-TV-TWITCH-STREAM-SOURCE=\"live\"",
                )
            )
        )
        // Segment meta with non-live stream source catches blank/non-live titles, but spares explicit "live"
        assertTrue(
            ExoPlayerService.isAdSegmentMeta(
                segmentTitle = "",
                segmentUrl = "https://video-edge.example/seg_slate.ts",
                segmentStartTimeUs = 1_000_000L,
                adRanges = emptyList(),
                streamSourceNotLive = true,
            )
        )
        assertFalse(
            ExoPlayerService.isAdSegmentMeta(
                segmentTitle = "live",
                segmentUrl = "https://video-edge.example/seg_live.ts",
                segmentStartTimeUs = 1_000_000L,
                adRanges = emptyList(),
                streamSourceNotLive = true,
            )
        )
        // Explicit "slate" title is always treated as ad/purple screen
        assertTrue(
            ExoPlayerService.isAdSegmentMeta(
                segmentTitle = "Twitch Slate",
                segmentUrl = "https://video-edge.example/seg_001.ts",
                segmentStartTimeUs = 1_000_000L,
                adRanges = emptyList(),
            )
        )
    }

    // -------------------------------------------------------------------------
    // 3. Diagnostic pre-check rejection reasons
    // -------------------------------------------------------------------------

    @Test
    fun inspectBackupMediaPlaylistCleanReason_reportsExactCauseOrNullWhenClean() {
        val clean = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:2
            #EXT-X-MEDIA-SEQUENCE:100
            #EXTINF:2.000,live
            https://video-edge.example/seg_100.ts
            #EXTINF:2.000,live
            https://video-edge.example/seg_101.ts
        """.trimIndent()
        assertNull(ExoPlayerService.inspectBackupMediaPlaylistCleanReason("https://video-weaver.example/p.m3u8", clean))
        assertTrue(ExoPlayerService.isBackupMediaPlaylistClean("https://video-weaver.example/p.m3u8", clean))

        val fullAd = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:2
            #EXT-X-MEDIA-SEQUENCE:1
            #EXTINF:2.000,Amazon|998877
            https://video-edge.example/stitched/ad_1.ts
            #EXTINF:2.000,Amazon|998877
            https://video-edge.example/stitched/ad_2.ts
        """.trimIndent()
        val fullAdReason = ExoPlayerService.inspectBackupMediaPlaylistCleanReason("https://video-weaver.example/p.m3u8", fullAd)
        assertNotNull(fullAdReason)
        assertTrue(fullAdReason!!.contains("verdict=FULL_AD"))
        assertTrue(fullAdReason.contains("adSegs=2"))
        assertTrue(fullAdReason.contains("lastIsAd=true"))
        assertTrue(fullAdReason.contains("Amazon|998877"))
        assertFalse(ExoPlayerService.isBackupMediaPlaylistClean("https://video-weaver.example/p.m3u8", fullAd))

        val unbounded = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:2
            #EXT-X-DATERANGE:ID="stitched-ad-open",CLASS="twitch-stitched-ad",START-DATE="2026-12-16T10:05:00.000Z"
            #EXTINF:2.000,live
            https://video-edge.example/seg_100.ts
        """.trimIndent()
        assertEquals(
            "unboundedAdRange",
            ExoPlayerService.inspectBackupMediaPlaylistCleanReason("https://video-weaver.example/p.m3u8", unbounded),
        )
        assertEquals("empty_text", ExoPlayerService.inspectBackupMediaPlaylistCleanReason("https://video-weaver.example/p.m3u8", "   "))
    }

    // -------------------------------------------------------------------------
    // 4. Rate-limited background proxy pre-warming & honest probing badge
    // -------------------------------------------------------------------------

    @Test
    fun proxyPrewarm_rateLimitsPerHostAndSkipsAlreadyFailedHosts() {
        val t0 = 5_000_000L
        // First check allowed; immediate repeat skipped for 10 minutes
        assertTrue(TvProxyStatus.shouldPrewarmHost("lb-eu.cdn-perfprod.com", nowMs = t0))
        assertFalse(TvProxyStatus.shouldPrewarmHost("lb-eu.cdn-perfprod.com", nowMs = t0 + 60_000L))
        assertFalse(TvProxyStatus.shouldPrewarmHost("LB-EU.CDN-PERFPROD.COM", nowMs = t0 + TvProxyStatus.PREWARM_INTERVAL_MS - 1L))
        assertTrue(TvProxyStatus.shouldPrewarmHost("lb-eu.cdn-perfprod.com", nowMs = t0 + TvProxyStatus.PREWARM_INTERVAL_MS))

        // Already-failed host is skipped until its failure cooldown expires
        TvProxyStatus.markFailed("eu3.luminous.dev", nowMs = t0)
        assertFalse(TvProxyStatus.shouldPrewarmHost("eu3.luminous.dev", nowMs = t0 + 1_000L))
        assertTrue(TvProxyStatus.shouldPrewarmHost("eu3.luminous.dev", nowMs = t0 + 10 * 60_000L + 1L))
    }

    @Test
    fun onHoldBadge_showsWhileHiddenOrWhileProbingActiveBreak() {
        assertTrue(ExoPlayerService.shouldShowOnHoldAdblockBadge(hidden = true, videoSwapActive = false, playingAds = true))
        assertTrue(ExoPlayerService.shouldShowOnHoldAdblockBadge(hidden = false, videoSwapActive = true, playingAds = true))
        assertFalse(ExoPlayerService.shouldShowOnHoldAdblockBadge(hidden = false, videoSwapActive = true, playingAds = false))
        assertFalse(ExoPlayerService.shouldShowOnHoldAdblockBadge(hidden = false, videoSwapActive = false, playingAds = true))
    }
}
