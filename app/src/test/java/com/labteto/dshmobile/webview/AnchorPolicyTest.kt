package com.labteto.dshmobile.webview

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The anchoring law: only the relay origin survives a restart, and stored anchors are untrusted
 * input. Every case here is a decision the relaunch path and the landing path both lean on — a
 * wrong anchorFor silently re-pairs to a dying origin, and a lenient relaunchTarget would open
 * something the gate never admitted.
 */
class AnchorPolicyTest {

    private fun anchorOf(landed: String) = AnchorPolicy.anchorFor(landed)

    @Test fun relayLandingAnchorsToItsOrigin() {
        assertEquals("https://ab12cd34ef56.dsh-market.com/", anchorOf("https://ab12cd34ef56.dsh-market.com/pair?t=tok"))
    }

    @Test fun deepPathStillAnchorsToFrontDoor() {
        // The path is not part of the anchor: a relaunch loads the GUI root, not a stale deep link.
        assertEquals("https://ab12cd34ef56.dsh-market.com/", anchorOf("https://ab12cd34ef56.dsh-market.com/workspace/abc/turn/3"))
    }

    @Test fun nonDefaultPortSurvivesIntoTheAnchor() {
        assertEquals("https://ab12cd34ef56.dsh-market.com:8443/", anchorOf("https://ab12cd34ef56.dsh-market.com:8443/pair"))
    }

    @Test fun quickTunnelNeverAnchors() {
        // Re-minted on every tunnel restart (P3): anchoring it would promise a relaunch that
        // cannot work.
        assertEquals(null, anchorOf("https://some-random-words.trycloudflare.com/"))
    }

    @Test fun lanNeverAnchors() {
        // Dies with the next address change (P4) — a campus reassignment is how this project
        // learned that lesson the first time.
        assertEquals(null, anchorOf("http://172.16.0.1:52580/"))
    }

    @Test fun foreignHttpsNeverAnchors() {
        assertEquals(null, anchorOf("https://example.com/"))
        assertEquals(null, anchorOf("https://dsh-market.com.evil.example.com/"))
    }

    @Test fun storedAnchorRelaunchesAtItsOrigin() {
        assertEquals("https://ab12cd34ef56.dsh-market.com/", AnchorPolicy.relaunchTarget("https://ab12cd34ef56.dsh-market.com/"))
        // Even if stored with a deep path or noise, the target is still the origin.
        assertEquals("https://ab12cd34ef56.dsh-market.com/", AnchorPolicy.relaunchTarget("https://ab12cd34ef56.dsh-market.com/deep/path"))
    }

    @Test fun tamperedOrStaleStorageNeverRelaunches() {
        assertEquals(null, AnchorPolicy.relaunchTarget(null))
        assertEquals(null, AnchorPolicy.relaunchTarget(""))
        assertEquals(null, AnchorPolicy.relaunchTarget("not a url"))
        assertEquals(null, AnchorPolicy.relaunchTarget("https://evil.example.com/"))
        assertEquals(null, AnchorPolicy.relaunchTarget("http://172.16.0.1:52580/"))
    }
}
