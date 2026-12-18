package com.github.andreyasadchy.xtra.kick

import com.github.andreyasadchy.xtra.kick.auth.KickPkce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

class KickPkceTest {

    /** RFC 7636, appendix B: the reference verifier/challenge pair. */
    @Test
    fun rfc7636ReferenceVector() {
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", KickPkce.codeChallenge(verifier))
    }

    @Test
    fun verifierUsesAllowedLengthAndCharset() {
        val verifier = KickPkce.generateCodeVerifier(SecureRandom())
        assertTrue(verifier.length in 43..128)
        assertTrue(verifier.all { it.isLetterOrDigit() || it in "-._~" })
    }

    @Test
    fun verifiersAndStatesAreRandom() {
        assertNotEquals(KickPkce.generateCodeVerifier(), KickPkce.generateCodeVerifier())
        assertNotEquals(KickPkce.generateState(), KickPkce.generateState())
    }
}
