package com.github.andreyasadchy.xtra.ui.player

import com.github.andreyasadchy.xtra.repository.PlayerRepository
import com.github.andreyasadchy.xtra.ui.tv.TvAdblockBackupPolicy
import com.github.andreyasadchy.xtra.util.C
import com.github.andreyasadchy.xtra.util.TwitchApiHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class Release1424AdblockTest {

    @Before
    fun setUp() {
        TvAdblockBackupPolicy.clearWinnersForTest()
    }

    @After
    fun tearDown() {
        TvAdblockBackupPolicy.clearWinnersForTest()
    }

    @Test
    fun androidMobileFeedProfile_isInSourceTier_alternatesAuthAndAnon_andFormatsBadges() {
        val signedIn = TvAdblockBackupPolicy.buildClassicSwapCandidates(
            savedSwaps = emptyList(),
            adblockEnabled = true,
            includeSignedInFallback = true,
        )

        val mobileFeedAuth = signedIn.firstOrNull {
            it.platform == "android" && it.playerType == "mobile_feed" && it.useAuthToken
        }
        val mobileFeedAnon = signedIn.firstOrNull {
            it.platform == "android" && it.playerType == "mobile_feed" && !it.useAuthToken
        }
        assertTrue(mobileFeedAuth != null)
        assertTrue(mobileFeedAnon != null)
        assertEquals(TwitchApiHelper.ANDROID_MOBILE_CLIENT_ID, mobileFeedAuth!!.clientIdOverride)
        assertEquals(TwitchApiHelper.ANDROID_MOBILE_CLIENT_ID, mobileFeedAnon!!.clientIdOverride)
        assertEquals(signedIn.indexOf(mobileFeedAuth) + 1, signedIn.indexOf(mobileFeedAnon))
        assertEquals("mobile_feed · 1080p", mobileFeedAnon.badgeLabel(1080))
        assertEquals("mobile_feed…", mobileFeedAnon.probingBadgeLabel())
        assertEquals("android/mobile_feed[kd1unb]", mobileFeedAnon.logLabel)
    }

    @Test
    fun generateBackupPlaySessionId_producesFresh32CharLowercaseHexIds() {
        val ids = List(20) { TwitchApiHelper.generateBackupPlaySessionId() }
        ids.forEach { id ->
            assertEquals(32, id.length)
            assertTrue("Expected lowercase hex, got $id", id.all { it in '0'..'9' || it in 'a'..'f' })
        }
        assertEquals(ids.size, ids.toSet().size)
        assertNotEquals(ids[0], ids[1])
    }

    @Test
    fun buildStreamUsherQueryParams_omitsPlaySessionIdOnPrimary_andIncludesItOnBackup() {
        val primary = PlayerRepository.buildStreamUsherQueryParams(
            platform = "web",
            supportedCodecs = "av1,h265,h264",
            signature = "sig123",
            token = "{\"channel\":\"test\"}",
            playSessionId = null,
            randomP = 424242,
        ).toMap()

        assertNull(primary["play_session_id"])
        assertEquals("424242", primary["p"])
        assertEquals("web", primary["platform"])
        assertEquals("sig123", primary["sig"])
        assertEquals("av1,h265,h264", primary["supported_codecs"])

        val freshSessionId = TwitchApiHelper.generateBackupPlaySessionId()
        val backup = PlayerRepository.buildStreamUsherQueryParams(
            platform = "android",
            supportedCodecs = "av1,h265,h264",
            signature = "sig456",
            token = "{\"channel\":\"test\"}",
            playSessionId = freshSessionId,
            randomP = 999111,
        ).toMap()

        assertEquals(freshSessionId, backup["play_session_id"])
        assertEquals("999111", backup["p"])
        assertEquals("android", backup["platform"])
        assertEquals("sig456", backup["sig"])
    }

    @Test
    fun anonymousAndSignedInBackupHeaders_omitDeviceIdWhenOverrideIsNull() {
        val anonBase = mapOf(C.HEADER_CLIENT_ID to TwitchApiHelper.ANDROID_MOBILE_CLIENT_ID)
        val anonResolved = PlayerRepository.resolveStreamAccessTokenHeaders(
            gqlHeaders = anonBase,
            enableIntegrity = false,
            deviceIdOverride = null,
        )
        assertEquals(setOf(C.HEADER_CLIENT_ID), anonResolved.keys)
        assertFalse(anonResolved.containsKey("X-Device-Id"))
        assertFalse(anonResolved.containsKey(C.HEADER_TOKEN))

        val authBase = mapOf(
            C.HEADER_CLIENT_ID to TwitchApiHelper.WEB_CLIENT_ID,
            C.HEADER_TOKEN to "OAuth test-token",
        )
        val authResolved = PlayerRepository.resolveStreamAccessTokenHeaders(
            gqlHeaders = authBase,
            enableIntegrity = false,
            deviceIdOverride = null,
        )
        assertEquals("OAuth test-token", authResolved[C.HEADER_TOKEN])
        assertFalse(authResolved.containsKey("X-Device-Id"))
    }
}
