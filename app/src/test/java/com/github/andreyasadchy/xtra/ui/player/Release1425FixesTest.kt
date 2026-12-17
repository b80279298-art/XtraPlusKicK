package com.github.andreyasadchy.xtra.ui.player

import com.github.andreyasadchy.xtra.repository.PlayerRepository
import com.github.andreyasadchy.xtra.ui.main.MainViewModel
import com.github.andreyasadchy.xtra.ui.tv.TvChangelog
import com.github.andreyasadchy.xtra.util.C
import com.github.andreyasadchy.xtra.util.TwitchApiHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Release1425FixesTest {

    // -------------------------------------------------------------------------
    // 1. Update URL migration & non-numeric "Latest" update loop fix
    // -------------------------------------------------------------------------

    @Test
    fun migrateLegacyUpdateUrl_rewritesKnownLegacyRepos_andPreservesCustomForks() {
        assertEquals(
            "https://api.github.com/repos/razeNFR/XtraPlus/releases/latest",
            MainViewModel.migrateLegacyUpdateUrl("https://api.github.com/repos/crackededed/Xtra/releases/latest"),
        )
        assertEquals(
            "https://api.github.com/repos/razeNFR/XtraPlus/releases/latest",
            MainViewModel.migrateLegacyUpdateUrl("https://api.github.com/repos/andreyasadchy/Xtra/releases/latest"),
        )
        assertEquals(
            "https://api.github.com/repos/razeNFR/XtraPlus/releases/latest",
            MainViewModel.migrateLegacyUpdateUrl("https://api.github.com/repos/razeNFR/XtraATV/releases/latest"),
        )
        assertEquals(
            "https://api.github.com/repos/razeNFR/XtraPlus/releases?per_page=15",
            MainViewModel.resolveUpdateRequestUrl("https://api.github.com/repos/crackededed/Xtra/releases/latest"),
        )
        assertEquals(
            "https://api.github.com/repos/razeNFR/XtraPlus/releases?per_page=25",
            TvChangelog.resolveReleasesListUrl("https://api.github.com/repos/crackededed/Xtra/releases/latest"),
        )
        assertEquals(
            "https://api.github.com/repos/razeNFR/XtraPlus/releases?per_page=25",
            TvChangelog.resolveReleasesListUrl("https://api.github.com/repos/razeNFR/XtraATV/releases/latest"),
        )
        // Custom personal fork URL stays untouched
        val customFork = "https://api.github.com/repos/someone/MyXtraFork/releases/latest"
        assertEquals(customFork, MainViewModel.migrateLegacyUpdateUrl(customFork))
        assertEquals(
            "https://api.github.com/repos/someone/MyXtraFork/releases?per_page=25",
            TvChangelog.resolveReleasesListUrl(customFork),
        )
    }

    @Test
    fun isNewerVersion_rejectsNonNumericRollingTagsLikeLatest_andComparesNumericTagsNormally() {
        assertFalse(MainViewModel.isNewerVersion("latest", "1.4.24-tv"))
        assertFalse(MainViewModel.isNewerVersion("Latest", "1.4.24-tv"))
        assertFalse(MainViewModel.isNewerVersion("XtraPlus Latest", "1.4.24-tv"))
        assertFalse(MainViewModel.isNewerVersion("nightly", "1.4.24-tv"))

        assertTrue(MainViewModel.isNewerVersion("v1.4.25-tv", "1.4.24-tv"))
        assertTrue(MainViewModel.isNewerVersion("XtraPlus 1.4.25", "1.4.24-tv"))
        assertFalse(MainViewModel.isNewerVersion("v1.4.24-tv", "1.4.24-tv"))
        assertFalse(MainViewModel.isNewerVersion("v1.4.23-tv", "1.4.24-tv"))
    }

    // -------------------------------------------------------------------------
    // 2. 30-second elastic-weaver VOD routing fix
    // -------------------------------------------------------------------------

    @Test
    fun resolveVodAccessTokenHeaders_stripsDeviceIdWhenNotIntegrity() {
        val raw = mapOf(
            C.HEADER_CLIENT_ID to TwitchApiHelper.ANDROID_MOBILE_CLIENT_ID,
            C.HEADER_TOKEN to "OAuth my-token",
            "X-Device-Id" to "should-be-stripped",
        )
        val cleaned = PlayerRepository.resolveVodAccessTokenHeaders(raw, enableIntegrity = false)
        assertFalse(cleaned.containsKey("X-Device-Id"))
        assertEquals(TwitchApiHelper.ANDROID_MOBILE_CLIENT_ID, cleaned[C.HEADER_CLIENT_ID])
        assertEquals("OAuth my-token", cleaned[C.HEADER_TOKEN])

        // Integrity mode preserves integrity-bound headers untouched
        val integrity = PlayerRepository.resolveVodAccessTokenHeaders(raw, enableIntegrity = true)
        assertEquals("should-be-stripped", integrity["X-Device-Id"])

        // Anonymous Android fallback headers contain strictly Android mobile Client-ID
        val anonAndroid = PlayerRepository.buildAnonymousAndroidVodHeaders()
        assertEquals(mapOf(C.HEADER_CLIENT_ID to TwitchApiHelper.ANDROID_MOBILE_CLIENT_ID), anonAndroid)
        assertFalse(anonAndroid.containsKey("X-Device-Id"))
        assertFalse(anonAndroid.containsKey(C.HEADER_TOKEN))
    }

    @Test
    fun isWeaverVodMaster_detectsWeaverClusterAndElasticWeaver_andIgnoresCloudfrontVod() {
        val weaverMaster = """
            #EXTM3U
            #EXT-X-TWITCH-INFO:NODE="video-weaver.fra02",MANIFEST-NODE-TYPE="weaver_cluster",SERVER-TIME="1797500000.0"
            #EXT-X-STREAM-INF:BANDWIDTH=6500000,RESOLUTION=1920x1080
            https://video-weaver.fra02.hls.ttvnw.net/v1/playlist/elastic-weaver-xyz.m3u8
        """.trimIndent()
        assertTrue(PlayerRepository.isWeaverVodMaster(weaverMaster))

        val elasticOnly = """
            #EXTM3U
            https://d1234.elastic-weaver.ttvnw.net/v1/playlist/abc.m3u8
        """.trimIndent()
        assertTrue(PlayerRepository.isWeaverVodMaster(elasticOnly))

        val cloudfrontMaster = """
            #EXTM3U
            #EXT-X-TWITCH-INFO:CLUSTER="cloudfront_vod",MANIFEST-NODE-TYPE="cloudfront_vod"
            #EXT-X-STREAM-INF:BANDWIDTH=6500000,RESOLUTION=1920x1080
            https://d2nvs31859zcd8.cloudfront.net/abc123_stream_1797500000/chunked/index-dvr.m3u8
        """.trimIndent()
        assertFalse(PlayerRepository.isWeaverVodMaster(cloudfrontMaster))
        assertFalse(PlayerRepository.isWeaverVodMaster(null))
        assertFalse(PlayerRepository.isWeaverVodMaster(""))
    }

    @Test
    fun buildVodUsherQueryParams_usesRequestedPlatformAndOmitsPlayerBackend() {
        val androidParams = PlayerRepository.buildVodUsherQueryParams(
            platform = "android",
            supportedCodecs = "av1,h265,h264",
            signature = "sigA",
            token = "tokA",
            randomP = 123456,
        ).toMap()
        assertEquals("android", androidParams["platform"])
        assertEquals("123456", androidParams["p"])
        assertEquals("sigA", androidParams["sig"])
        assertEquals("tokA", androidParams["token"])
        assertNull(androidParams["player_backend"])
    }

    // -------------------------------------------------------------------------
    // 3. Offline channel TV black screen timer guard & safe initial 404 fast-fail
    // -------------------------------------------------------------------------

    @Test
    fun hideLoadingPicture_neverDismissesOfflineOverlayFromSafetyTimeout() {
        assertFalse(PlayerFragment.shouldDismissOfflineOverlayOnHideLoadingPicture(fromTimeout = true, tvOfflineScreenActive = true))
        assertFalse(PlayerFragment.shouldDismissOfflineOverlayOnHideLoadingPicture(fromTimeout = true, tvOfflineScreenActive = false))
        assertTrue(PlayerFragment.shouldDismissOfflineOverlayOnHideLoadingPicture(fromTimeout = false, tvOfflineScreenActive = true))
        assertFalse(PlayerFragment.shouldDismissOfflineOverlayOnHideLoadingPicture(fromTimeout = false, tvOfflineScreenActive = false))
    }

    @Test
    fun shouldFailFastOnOfflineManifest404_onlyTriggersForInitialUsherChannelManifest() {
        val usherUrl = "https://usher.ttvnw.net/api/v2/channel/hls/offlinechannel.m3u8?allow_source=true"
        // Offline channel on initial open -> fail fast to offline screen
        assertTrue(
            ExoPlayerService.shouldFailFastOnOfflineManifest404(
                responseCode = 404,
                requestUrl = usherUrl,
                isManifest = true,
                streamPictureShown = false,
                isCustomProxy = false,
            )
        )
        // Already-playing live stream -> NEVER fail fast
        assertFalse(
            ExoPlayerService.shouldFailFastOnOfflineManifest404(
                responseCode = 404,
                requestUrl = usherUrl,
                isManifest = true,
                streamPictureShown = true,
                isCustomProxy = false,
            )
        )
        // Media segment 404 -> NEVER fail fast
        assertFalse(
            ExoPlayerService.shouldFailFastOnOfflineManifest404(
                responseCode = 404,
                requestUrl = "https://video-edge.example/seg_100.ts",
                isManifest = false,
                streamPictureShown = false,
                isCustomProxy = false,
            )
        )
        // Custom proxy 404 -> let proxy failover handle it
        assertFalse(
            ExoPlayerService.shouldFailFastOnOfflineManifest404(
                responseCode = 404,
                requestUrl = usherUrl,
                isManifest = true,
                streamPictureShown = false,
                isCustomProxy = true,
            )
        )
        // Non-404 status -> NEVER fail fast
        assertFalse(
            ExoPlayerService.shouldFailFastOnOfflineManifest404(
                responseCode = 503,
                requestUrl = usherUrl,
                isManifest = true,
                streamPictureShown = false,
                isCustomProxy = false,
            )
        )
    }
}
