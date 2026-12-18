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
        // Tablet 1280px wide with narrow 260px chat -> expands to ~711px
        val expanded = PlayerFragment.computeExpandedLandscapeChatWidth(
            containerWidthPx = 1280,
            baseChatWidthPx = 260,
        )
        assertEquals(711, expanded)

        // If user already set an extra-wide 800px chat -> never shrinks below user's base width
        val preserved = PlayerFragment.computeExpandedLandscapeChatWidth(
            containerWidthPx = 1280,
            baseChatWidthPx = 800,
        )
        assertEquals(800, preserved)
    }

    // --- Feature 6: Mobile Portrait Center Buttons + Live -30 DVR Rewind ---

    @Test
    fun mobileCenterButtons_compactInPortraitSplitAndFullInLandscape() {
        val portrait = PlayerFragment.resolveMobileCenterButtonSizesDp(isPortraitSplit = true)
        assertEquals(44, portrait.playPauseDp)
        assertEquals(38, portrait.seekDp)
        assertEquals(26, portrait.seekMarginDp)

        val landscape = PlayerFragment.resolveMobileCenterButtonSizesDp(isPortraitSplit = false)
        assertEquals(56, landscape.playPauseDp)
        assertEquals(52, landscape.seekDp)
        assertEquals(42, landscape.seekMarginDp)
    }

    @Test
    fun liveDvrRewindStep_enforcesAtLeast30SecondsToClearLiveEdge() {
        assertEquals(30L, PlayerFragment.resolveLiveDvrRewindSeconds(5L))
        assertEquals(30L, PlayerFragment.resolveLiveDvrRewindSeconds(10L))
        assertEquals(30L, PlayerFragment.resolveLiveDvrRewindSeconds(20L))
        assertEquals(30L, PlayerFragment.resolveLiveDvrRewindSeconds(30L))
        assertEquals(60L, PlayerFragment.resolveLiveDvrRewindSeconds(60L))
    }

    // --- Feature 7: Responsive Seekbar Preview Thumbnails ---

    @Test
    fun seekPreviewSize_scalesCleanlyAcrossTvLandscapeAndPortrait() {
        assertEquals(240 to 135, TvSeekPreview.computePreviewSizeDp(isTv = true, isPortrait = false))
        assertEquals(160 to 90, TvSeekPreview.computePreviewSizeDp(isTv = false, isPortrait = false))
        assertEquals(112 to 63, TvSeekPreview.computePreviewSizeDp(isTv = false, isPortrait = true))
    }
}
