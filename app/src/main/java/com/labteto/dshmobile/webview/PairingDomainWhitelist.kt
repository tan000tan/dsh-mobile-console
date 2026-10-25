package com.labteto.dshmobile.webview

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The gate every scanned URL passes before the WebView will load it (Phase 2: scan pairing with
 * the `dsh-remote-web-ui` plugin).
 *
 * The plugin's QR is a plain link to the official Web GUI behind a tunnel, and any string can sit
 * in a QR, so a scan result is treated as attacker-controlled until this says otherwise. Admission
 * is by registrable suffix, never by full-URL match, so a plugin upgrade that changes the path or
 * a query parameter does not break pairing (plan P16); only the host is policy.
 *
 * Two families are admitted:
 *  - over https, always: `dsh-market.com` — the plugin's stable relay origin, the address a paired
 *    session should anchor to (the quick-tunnel hostname changes on every restart; see
 *    [WebViewSessionStore]); and `trycloudflare.com` — Cloudflare quick tunnels, the QR's
 *    first-entry address;
 *  - over plain http, only when [allowLan] is on (the scan screen's toggle, off by default): a
 *    private-range IP literal, which is the plugin's LAN QR shape. The pairing token rides the
 *    URL, so plaintext is opt-in per scan screen, not a property of the app. A hostname (as
 *    opposed to a literal) is never admitted over http: DNS is not a policy check, and the plugin
 *    never puts a name in its LAN QR.
 */
object PairingDomainWhitelist {

    /** Registrable suffixes admitted for scan pairing, matched against the host only. */
    private val ALLOWED_SUFFIXES = listOf("dsh-market.com", "trycloudflare.com")

    /** What a scanned text was judged to be. */
    sealed interface Verdict {
        /** Load it. [url] is the trimmed absolute address to open. */
        data class Allowed(val url: String) : Verdict

        /** Refuse it. [reason] names the rule that fired, so the scan screen can say which one. */
        data class Refused(val reason: Refusal) : Verdict
    }

    /** The refusal the scan screen reports; one per rule, in the order the rules run. */
    enum class Refusal {
        /** Not a URL this app can address at all — some other QR. */
        NOT_A_URL,

        /** Scheme is not http(s), or is http in a shape the LAN toggle does not cover. */
        NOT_HTTPS,

        /** Credentials embedded in the authority — no legitimate pairing link carries them. */
        HAS_USERINFO,

        /** Host is not under an admitted suffix (and not an admitted LAN literal). */
        DOMAIN_NOT_ALLOWED,

        /** A LAN http address, well-formed, but the scan screen's LAN toggle is off. */
        LAN_DISABLED,
    }

    /**
     * Judge a decoded QR (or pasted link) against the whitelist.
     *
     * Runs before anything is loaded and before anything is stored: the caller's contract is that
     * a [Verdict.Refused] never reaches a WebView, only a message.
     *
     * @param allowLan whether the scan screen's "allow LAN direct" toggle is on; admits plain-http
     * private IP literals when it is. Defaults off: the secure default is the behaviour the app
     * has when nobody touched anything.
     */
    fun judge(text: String, allowLan: Boolean = false): Verdict {
        val url = text.trim().toHttpUrlOrNull() ?: return Verdict.Refused(Refusal.NOT_A_URL)
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) {
            return Verdict.Refused(Refusal.HAS_USERINFO)
        }
        if (url.isHttps) {
            return if (isAdmittedDomain(url)) Verdict.Allowed(url.toString()) else Verdict.Refused(Refusal.DOMAIN_NOT_ALLOWED)
        }
        if (url.scheme != "http") return Verdict.Refused(Refusal.NOT_HTTPS)
        // Plain http from here down: admissible only as a private IP literal behind the toggle.
        if (!isPrivateLiteral(url)) return Verdict.Refused(Refusal.NOT_HTTPS)
        return if (allowLan) Verdict.Allowed(url.toString()) else Verdict.Refused(Refusal.LAN_DISABLED)
    }

    /**
     * Whether [url] is one a paired session may be re-opened on: https under an admitted suffix,
     * or — when the LAN toggle was on — a private http literal. A stored anchor must never be
     * looser than what a fresh QR could have granted, so this is the same policy as [judge].
     */
    fun isAdmitted(url: HttpUrl, allowLan: Boolean = false): Boolean =
        when {
            url.isHttps -> isAdmittedDomain(url)
            allowLan && url.scheme == "http" -> isPrivateLiteral(url)
            else -> false
        }

    private fun isAdmittedDomain(url: HttpUrl): Boolean {
        val host = url.host.lowercase()
        return ALLOWED_SUFFIXES.any { suffix -> host == suffix || host.endsWith(".$suffix") }
    }

    /**
     * A [Verdict] flattened to a Bundle-safe string, for scan state that must survive process
     * death under the camera activity. A `rememberSaveable` of the verdict itself would only
     * hold while the value stayed null — the default saver cannot put a custom sealed type into
     * a Bundle, and saving with a verdict set (rotate, home, a second scan) would throw.
     */
    fun verdictToSaved(verdict: Verdict?): String = when (verdict) {
        null -> ""
        is Verdict.Allowed -> "A|${verdict.url}"
        is Verdict.Refused -> "R|${verdict.reason.name}"
    }

    /**
     * [verdictToSaved] undone. Anything unrecognised reads back as null — a stale or tampered
     * entry degrades to "no verdict yet", never to a fabricated admission.
     */
    fun verdictFromSaved(saved: String): Verdict? = when {
        saved.isEmpty() -> null
        // An "A|" with nothing behind it is a truncated or tampered entry, not an admission.
        saved.startsWith("A|") -> saved.removePrefix("A|").takeIf { it.isNotBlank() }?.let { Verdict.Allowed(it) }
        saved.startsWith("R|") -> {
            val reason = runCatching { Refusal.valueOf(saved.removePrefix("R|")) }.getOrNull()
            reason?.let { Verdict.Refused(it) }
        }
        else -> null
    }

    /**
     * A host that is an IP literal inside a private range (or loopback/link-local): 10/8,
     * 172.16/12, 192.168/16, 169.254/16, IPv6 ULA fc00::/7, fe80::/10, ::1. The emulator's host
     * alias 10.0.2.2 is covered by 10/8, which is what makes the LAN path testable there.
     */
    private fun isPrivateLiteral(url: HttpUrl): Boolean {
        val host = url.host
        val v4 = host.substringBefore('.').toIntOrNull()
        if (v4 != null && host.count { it == '.' } == 3 &&
            host.split('.').all { part -> part.toIntOrNull() in 0..255 }
        ) {
            return when (v4) {
                10, 127, 169 -> true
                172 -> host.split('.')[1].toIntOrNull() in 16..31
                192 -> host.split('.')[1] == "168"
                else -> false
            }
        }
        val v6 = host.removePrefix("[").removeSuffix("]").lowercase()
        return v6.startsWith("fc") || v6.startsWith("fd") || v6.startsWith("fe80") || v6 == "::1"
    }
}
