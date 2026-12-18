package com.github.andreyasadchy.xtra.ui.player

import android.view.KeyEvent
import com.github.andreyasadchy.xtra.model.ui.Stream
import com.github.andreyasadchy.xtra.model.ui.User
import com.github.andreyasadchy.xtra.ui.main.MainActivity
import com.github.andreyasadchy.xtra.ui.tv.TvStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Release1426FeaturesTest {

    // --- Feature 1: TV Screen Off / Blackout ---

    @Test
    fun tvBlackout_volumeKeysDoNotWakeScreen() {
        assertFalse(MainActivity.shouldWakeFromTvBlackout(KeyEvent.KEYCODE_VOLUME_UP))
        assertFalse(MainActivity.shouldWakeFromTvBlackout(KeyEvent.KEYCODE_VOLUME_DOWN))
        assertFalse(MainActivity.shouldWakeFromTvBlackout(KeyEvent.KEYCODE_VOLUME_MUTE))
    }

    @Test
    fun tvBlackout_otherRemoteKeysWakeScreen() {
        assertTrue(MainActivity.shouldWakeFromTvBlackout(KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(MainActivity.shouldWakeFromTvBlackout(KeyEvent.KEYCODE_BACK))
        assertTrue(MainActivity.shouldWakeFromTvBlackout(KeyEvent.KEYCODE_DPAD_UP))
        assertTrue(MainActivity.shouldWakeFromTvBlackout(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
    }

    // --- Feature 2: Mobile Hold-for-2x Speed ---

    @Test
    fun holdFor2x_allowedOnMobileVodAndRewoundLiveOnly() {
        // Mobile VOD playing -> allowed
        assertTrue(
            PlayerFragment.canHoldFor2xSpeed(
                isTv = false,
                isMaximized = true,
                isCastActive = false,
                prefEnabled = true,
                isLiveStream = false,
                isRewoundBehindLive = false,
                isPlaying = true,
            )
        )
        // Mobile live stream rewound behind live -> allowed
        assertTrue(
            PlayerFragment.canHoldFor2xSpeed(
                isTv = false,
                isMaximized = true,
                isCastActive = false,
                prefEnabled = true,
                isLiveStream = true,
                isRewoundBehindLive = true,
                isPlaying = true,
            )
        )
        // Mobile live stream at live edge -> blocked
        assertFalse(
            PlayerFragment.canHoldFor2xSpeed(
                isTv = false,
                isMaximized = true,
                isCastActive = false,
                prefEnabled = true,
                isLiveStream = true,
                isRewoundBehindLive = false,
                isPlaying = true,
            )
        )
        // TV, paused, minimized, casting, or preference disabled -> blocked
        assertFalse(PlayerFragment.canHoldFor2xSpeed(true, true, false, true, false, false, true))
        assertFalse(PlayerFragment.canHoldFor2xSpeed(false, false, false, true, false, false, true))
        assertFalse(PlayerFragment.canHoldFor2xSpeed(false, true, true, true, false, false, true))
        assertFalse(PlayerFragment.canHoldFor2xSpeed(false, true, false, false, false, false, true))
        assertFalse(PlayerFragment.canHoldFor2xSpeed(false, true, false, true, false, false, false))
    }

    // --- Feature 3: Sort by "Most Watched by Me" ---

    @Test
    fun mostWatchedSort_ranksStreamsByWatchTimeThenViewersThenName() {
        val streams = listOf(
            Stream(channelId = "1", channelLogin = "alpha", channelName = "Alpha", viewerCount = 50000),
            Stream(channelId = "2", channelLogin = "Bravo", channelName = "Bravo", viewerCount = 1200),
            Stream(channelId = "3", channelLogin = "charlie", channelName = "Charlie", viewerCount = 9000),
            Stream(channelId = "4", channelLogin = "delta", channelName = "Delta", viewerCount = 300),
        )
        val watchTimes = mapOf(
            "bravo" to 7_200_000L, // 2h
            "delta" to 3_600_000L, // 1h
        )
        val sorted = TvStats.sortStreamsByMostWatched(streams, watchTimes)
        assertEquals(listOf("Bravo", "delta", "alpha", "charlie"), sorted.map { it.channelLogin })
    }

    @Test
    fun mostWatchedSort_ranksUsersDescendingAndAscending() {
        val users = listOf(
            User(id = "1", login = "never_watched", name = "Never", lastBroadcast = "2026-12-17T20:00:00Z"),
            User(id = "2", login = "top_streamer", name = "Top", lastBroadcast = "2026-12-10T10:00:00Z"),
            User(id = "3", login = "mid_streamer", name = "Mid", lastBroadcast = "2026-12-15T10:00:00Z"),
        )
        val watchTimes = mapOf(
            "top_streamer" to 10_000_000L,
            "mid_streamer" to 2_000_000L,
        )
        val desc = TvStats.sortUsersByMostWatched(users, watchTimes, ascending = false)
        assertEquals(listOf("top_streamer", "mid_streamer", "never_watched"), desc.map { it.login })

        val asc = TvStats.sortUsersByMostWatched(users, watchTimes, ascending = true)
        assertEquals(listOf("never_watched", "mid_streamer", "top_streamer"), asc.map { it.login })
    }

    // --- Feature 4: Expanding Landscape Chat Width ---

    @Test
    fun landscapeChatExpansion_widensNarrowTabletChatWithoutShrinkingWideChat() {
        val expanded = PlayerFragment.computeExpandedLandscapeChatWidth(
            containerWidthPx = 1280,
            baseChatWidthPx = 260,
        )
        assertEquals(711, expanded)

        val preserved = PlayerFragment.computeExpandedLandscapeChatWidth(
            containerWidthPx = 1280,
            baseChatWidthPx = 800,
        )
        assertEquals(800, preserved)
    }

    // --- Feature 6: Mobile Side Seek Text + YouTube Double-Tap Seek + Live -30 DVR ---

    @Test
    fun mobileSideSeekLayout_compactAndOffsetInPortraitSplitAndFullInLandscape() {
        val portrait = PlayerFragment.resolveMobileCenterButtonSizesDp(isPortraitSplit = true)
        assertEquals(44, portrait.playPauseDp)
        assertEquals(32, portrait.seekHeightDp)
        assertEquals(16, portrait.seekMarginDp)
        assertEquals(12f, portrait.seekOffsetYDp, 0.01f)

        val landscape = PlayerFragment.resolveMobileCenterButtonSizesDp(isPortraitSplit = false)
        assertEquals(56, landscape.playPauseDp)
        assertEquals(40, landscape.seekHeightDp)
        assertEquals(44, landscape.seekMarginDp)
        assertEquals(0f, landscape.seekOffsetYDp, 0.01f)
    }

    @Test
    fun liveDvrRewindStep_enforcesAtLeast30SecondsToClearLiveEdge() {
        assertEquals(30L, PlayerFragment.resolveLiveDvrRewindSeconds(5L))
        assertEquals(30L, PlayerFragment.resolveLiveDvrRewindSeconds(10L))
        assertEquals(30L, PlayerFragment.resolveLiveDvrRewindSeconds(20L))
        assertEquals(30L, PlayerFragment.resolveLiveDvrRewindSeconds(30L))
        assertEquals(60L, PlayerFragment.resolveLiveDvrRewindSeconds(60L))
    }

    @Test
    fun doubleTapSeekZone_splitsLeftCenterRightCleanly() {
        assertEquals(-1, PlayerFragment.resolveDoubleTapSeekZone(100f, 1000f))
        assertEquals(-1, PlayerFragment.resolveDoubleTapSeekZone(349f, 1000f))
        assertEquals(0, PlayerFragment.resolveDoubleTapSeekZone(350f, 1000f))
        assertEquals(0, PlayerFragment.resolveDoubleTapSeekZone(500f, 1000f))
        assertEquals(0, PlayerFragment.resolveDoubleTapSeekZone(650f, 1000f))
        assertEquals(1, PlayerFragment.resolveDoubleTapSeekZone(651f, 1000f))
        assertEquals(1, PlayerFragment.resolveDoubleTapSeekZone(950f, 1000f))
    }

    @Test
    fun doubleTapSeek_allowedOnMobileVodAndLiveLeftOnlyAtLiveEdge() {
        // VOD: both left and right allowed on mobile
        assertTrue(PlayerFragment.canDoubleTapSeek(false, true, false, false, false, false, false, -1))
        assertTrue(PlayerFragment.canDoubleTapSeek(false, true, false, false, false, false, false, 1))
        // Live with DVR at live edge: left allowed, right blocked
        assertTrue(PlayerFragment.canDoubleTapSeek(false, true, false, false, true, true, false, -1))
        assertFalse(PlayerFragment.canDoubleTapSeek(false, true, false, false, true, true, false, 1))
        // Live with DVR rewound behind live: both allowed
        assertTrue(PlayerFragment.canDoubleTapSeek(false, true, false, false, true, true, true, 1))
        // TV, center zone, zoomed video, or live without timeline -> blocked
        assertFalse(PlayerFragment.canDoubleTapSeek(true, true, false, false, false, false, false, -1))
        assertFalse(PlayerFragment.canDoubleTapSeek(false, true, false, false, false, false, false, 0))
        assertFalse(PlayerFragment.canDoubleTapSeek(false, true, false, true, false, false, false, -1))
        assertFalse(PlayerFragment.canDoubleTapSeek(false, true, false, false, true, false, false, -1))
    }

    @Test
    fun sideSeekAndDoubleTapDeltaFormatting_handlesSecondsAndMinutes() {
        assertEquals("« -10", PlayerFragment.formatSideSeekLabel(10L, isForward = false))
        assertEquals("« -30", PlayerFragment.formatSideSeekLabel(30L, isForward = false))
        assertEquals("+10 »", PlayerFragment.formatSideSeekLabel(10L, isForward = true))

        assertEquals("« -10 s", PlayerFragment.formatDoubleTapSeekDelta(10L, isForward = false))
        assertEquals("+20 s »", PlayerFragment.formatDoubleTapSeekDelta(20L, isForward = true))
        assertEquals("« -1 min", PlayerFragment.formatDoubleTapSeekDelta(60L, isForward = false))
        assertEquals("+1 min 30 s »", PlayerFragment.formatDoubleTapSeekDelta(90L, isForward = true))
        assertEquals("« -2 min 10 s", PlayerFragment.formatDoubleTapSeekDelta(130L, isForward = false))
    }

    @Test
    fun dvrForwardStep_returnsToLiveWhenReachingEndOfDvrVod() {
        val duration = 3_600_000L // 1h DVR VOD
        // Still 45s behind -> step +10s lands at -35s -> stays in DVR
        assertFalse(PlayerFragment.shouldReturnToLiveFromDvrStep(duration - 45_000L, 10_000L, duration))
        // 25s behind -> step +10s lands at -15s (within 20s LIVE_EDGE_MS) -> returns to Live!
        assertTrue(PlayerFragment.shouldReturnToLiveFromDvrStep(duration - 25_000L, 10_000L, duration))
        // Already near end (5s behind) -> step +10s -> returns to Live!
        assertTrue(PlayerFragment.shouldReturnToLiveFromDvrStep(duration - 5_000L, 10_000L, duration))
        // Invalid duration -> never switches
        assertFalse(PlayerFragment.shouldReturnToLiveFromDvrStep(10_000L, 10_000L, 0L))
    }

    // --- Feature 7: Responsive Seekbar Preview Thumbnails ---

    @Test
    fun seekPreviewSize_scalesCleanlyAcrossTvLandscapeAndPortrait() {
        assertEquals(240 to 135, TvSeekPreview.computePreviewSizeDp(isTv = true, isPortrait = false))
        assertEquals(160 to 90, TvSeekPreview.computePreviewSizeDp(isTv = false, isPortrait = false))
        assertEquals(112 to 63, TvSeekPreview.computePreviewSizeDp(isTv = false, isPortrait = true))
    }
}
