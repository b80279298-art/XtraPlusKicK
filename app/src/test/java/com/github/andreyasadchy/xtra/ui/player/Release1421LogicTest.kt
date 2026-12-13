package com.github.andreyasadchy.xtra.ui.player

import com.github.andreyasadchy.xtra.ui.common.StreamLanguageBadge
import com.github.andreyasadchy.xtra.ui.common.StreamLanguageBadge.FlagSpec
import com.github.andreyasadchy.xtra.ui.login.LoginActivity
import com.github.andreyasadchy.xtra.ui.tv.TvPreviewSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Release1421LogicTest {

    @Test
    fun streamLanguageBadgesUseAuthenticFlagSpecs() {
        assertTrue(StreamLanguageBadge.flagSpec("EN") is FlagSpec.UnionJack)
        assertTrue(StreamLanguageBadge.flagSpec("en") is FlagSpec.UnionJack)

        val pt = StreamLanguageBadge.flagSpec("PT") as? FlagSpec.SplitEmblem
        assertNotNull(pt)
        assertEquals(0xFF006600.toInt(), pt!!.leftColor)
        assertEquals(0xFFFF0000.toInt(), pt.rightColor)
        assertEquals(0xFFFFCC00.toInt(), pt.emblemColor)

        val es = StreamLanguageBadge.flagSpec("ES") as? FlagSpec.Horizontal
        assertNotNull(es)
        assertEquals(listOf(1f, 2f, 1f), es!!.weights?.toList())

        val th = StreamLanguageBadge.flagSpec("TH") as? FlagSpec.Horizontal
        assertNotNull(th)
        assertEquals(5, th!!.colors.size)
        assertEquals(listOf(1f, 1f, 2f, 1f, 1f), th.weights?.toList())

        assertTrue(StreamLanguageBadge.flagSpec("SV") is FlagSpec.NordicCross)
        assertTrue(StreamLanguageBadge.flagSpec("FI") is FlagSpec.NordicCross)
        assertTrue(StreamLanguageBadge.flagSpec("DA") is FlagSpec.NordicCross)
        val no = StreamLanguageBadge.flagSpec("NO") as? FlagSpec.NordicCross
        assertNotNull(no)
        assertNotNull(no!!.innerCrossColor)

        assertTrue(StreamLanguageBadge.flagSpec("CS") is FlagSpec.Chevron)
        assertTrue(StreamLanguageBadge.flagSpec("AR") is FlagSpec.Chevron)
        assertTrue(StreamLanguageBadge.flagSpec("EL") is FlagSpec.CantonCrossStripes)
        assertTrue(StreamLanguageBadge.flagSpec("TR") is FlagSpec.Crescent)
        assertTrue(StreamLanguageBadge.flagSpec("KO") is FlagSpec.Korea)
        assertTrue(StreamLanguageBadge.flagSpec("JA") is FlagSpec.Dot)
        assertTrue(StreamLanguageBadge.flagSpec("SK") is FlagSpec.HorizontalEmblem)

        val vi = StreamLanguageBadge.flagSpec("VI") as? FlagSpec.Star
        val zh = StreamLanguageBadge.flagSpec("ZH") as? FlagSpec.Star
        assertNotNull(vi)
        assertNotNull(zh)
        assertFalse(vi!!.cantonOnly)
        assertTrue(zh!!.cantonOnly)

        assertTrue(StreamLanguageBadge.flagSpec("FR") is FlagSpec.Vertical)
        assertTrue(StreamLanguageBadge.flagSpec("IT") is FlagSpec.Vertical)
        assertTrue(StreamLanguageBadge.flagSpec("DE") is FlagSpec.Horizontal)
        assertTrue(StreamLanguageBadge.flagSpec("RU") is FlagSpec.Horizontal)
        assertTrue(StreamLanguageBadge.flagSpec("PL") is FlagSpec.Horizontal)

        assertNull(StreamLanguageBadge.flagSpec("UNKNOWN"))
        assertNull(StreamLanguageBadge.flagSpec(""))
    }

    @Test
    fun releaseAllOnlyReleasesInPlayerPreviewersWhenRequested() {
        var browseReleased = 0
        var inPlayerReleased = 0
        val browsePreviewer = object : TvPreviewSource.Previewer {
            override fun stopPreview() {}
            override fun releasePreview() {
                browseReleased++
            }
        }
        val inPlayerPreviewer = object : TvPreviewSource.Previewer {
            override fun stopPreview() {}
            override fun releasePreview() {
                inPlayerReleased++
            }
        }

        TvPreviewSource.register(browsePreviewer)
        TvPreviewSource.registerInPlayer(inPlayerPreviewer)

        // Normal screen/player switch keeps in-player switcher previewers untouched
        TvPreviewSource.releaseAll(includeInPlayer = false)
        assertEquals(1, browseReleased)
        assertEquals(0, inPlayerReleased)

        // Leaving the app / opening WebView releases both browsing and in-player previewers
        TvPreviewSource.releaseAll(includeInPlayer = true)
        assertEquals(2, browseReleased)
        assertEquals(1, inPlayerReleased)
    }

    @Test
    fun loginWebViewFireTvHelpersBehaveSafely() {
        // Never enable FORCE_DARK on TV (prevents Fire OS 8 / API 30+ renderer crash)
        assertFalse(LoginActivity.shouldEnableForceDark(isLightTheme = false, useSoftwareLayer = false, isTv = true))
        assertFalse(LoginActivity.shouldEnableForceDark(isLightTheme = true, useSoftwareLayer = false, isTv = true))

        // Mobile keeps existing behavior: dark theme + hardware layer enables FORCE_DARK
        assertTrue(LoginActivity.shouldEnableForceDark(isLightTheme = false, useSoftwareLayer = false, isTv = false))
        assertFalse(LoginActivity.shouldEnableForceDark(isLightTheme = true, useSoftwareLayer = false, isTv = false))
        assertFalse(LoginActivity.shouldEnableForceDark(isLightTheme = false, useSoftwareLayer = true, isTv = false))

        // Only enable software layer on actual renderer crash, not OOM kills
        assertTrue(LoginActivity.shouldUseSoftwareLayerOnRetry(didCrash = true))
        assertFalse(LoginActivity.shouldUseSoftwareLayerOnRetry(didCrash = false))

        assertEquals(
            "low memory · chromium 118.0.5993.111",
            LoginActivity.formatWebViewFailureHint(
                didCrash = false,
                packageName = "com.amazon.webview.chromium",
                versionName = "118.0.5993.111 (extra)",
            ),
        )
        assertEquals(
            "renderer crash · webview 124.0",
            LoginActivity.formatWebViewFailureHint(
                didCrash = true,
                packageName = "com.google.android.webview",
                versionName = "124.0",
            ),
        )
        assertEquals(
            "renderer gone",
            LoginActivity.formatWebViewFailureHint(
                didCrash = null,
                packageName = null,
                versionName = null,
            ),
        )
    }
}
