package com.labteto.dshmobile.webview

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * What a landing URL is allowed to become an anchor to (Phase 2, S4), as policy and nothing else.
 *
 * A paired session is worth relaunching only if its origin survives a `dsh web` restart. The
 * plugin's relay origin (`<id>.dsh-market.com`) does — the market worker re-points it at every
 * new quick tunnel. A quick-tunnel hostname is re-minted per restart and a LAN literal dies with
 * the next address change, so neither anchors anything: the plan's answer for both is "rescan
 * after a restart", and this object is where that is decided rather than scattered through UI
 * code (plan P3/P4).
 *
 * Pure on purpose: the WebView reports landings as strings, the store persists strings, and every
 * "is this an anchor / is this stored anchor still openable" question routes through here, where
 * it is testable without a WebView, a DataStore, or a process restart.
 */
object AnchorPolicy {

    /** The only registrable family a landing may anchor to. */
    const val ANCHOR_SUFFIX = "dsh-market.com"

    /**
     * The anchor a landing URL contributes, or null if it contributes none.
     *
     * The anchor is the landing's *origin*, root path: relaunching loads the GUI's front door,
     * not whatever deep path happened to be current when the session last paused. A path-bearing
     * deep link still anchors cleanly — the path is simply not part of the anchor.
     */
    fun anchorFor(landed: HttpUrl): String? {
        if (!landed.isHttps) return null
        val host = landed.host.lowercase()
        val admitted = host == ANCHOR_SUFFIX || host.endsWith(".$ANCHOR_SUFFIX")
        if (!admitted) return null
        val port = if (landed.port == 443) "" else ":${landed.port}"
        return "https://$host$port/"
    }

    /** [anchorFor] for a string landing, as the WebView reports it. */
    fun anchorFor(landed: String): String? = landed.toHttpUrlOrNull()?.let(::anchorFor)

    /**
     * The URL a stored anchor should relaunch at, or null when it should not — not an anchor
     * family, not https, not parseable. Storage is untrusted input like everything else: a
     * tampered or stale entry reads back as "no anchor", never as a URL the gate would not have
     * admitted (the same law as [PairingDomainWhitelist.verdictFromSaved]).
     */
    fun relaunchTarget(stored: String?): String? {
        val url = stored?.toHttpUrlOrNull() ?: return null
        return anchorFor(url)
    }
}
