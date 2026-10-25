package com.labteto.dshmobile.webview

import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** One DataStore for the scan-web session, per process. */
private val Context.scanWebSession by preferencesDataStore(name = "scan_web_session")

/**
 * Where a paired scan session remembers itself (Phase 2, S4): the anchored relay origin, and the
 * local web state an unpair must clear.
 *
 * The anchor is the whole of the persisted state — "paired" *is* "an anchor exists". It is always
 * a relay origin by construction ([AnchorPolicy] decides that), so nothing here re-validates the
 * value on write; the read side ([anchorFlow]/[currentAnchor]) routes through
 * [AnchorPolicy.relaunchTarget], which treats storage as untrusted input like everything else in
 * this flow.
 *
 * Unpairing clears what this app holds for the origin: the cookies CookieManager keeps for it
 * (expired one by one — `removeAllCookies` would take every other WebView's cookies down with it,
 * and the terminal and workspace panels have their own) and the origin's web storage. What it
 * cannot clear is a registered service worker: the host has no API to unregister one, and a
 * stranded SW is inert — its gated requests fail without the cookies. The plugin side's own
 * revoke remains the authoritative cut-off either way; this is the phone tidying its half.
 */
class WebViewSessionStore(private val context: Context) {

    private val anchorKey = stringPreferencesKey("anchor")

    /** The stored anchor, as it changes. Null = not paired. */
    val anchorFlow: Flow<String?> = context.scanWebSession.data.map { it[anchorKey] }

    /** The stored anchor, once, for launch-time routing. */
    suspend fun currentAnchor(): String? = anchorFlow.first()

    /** Remember [origin] as the anchor. Overwrites: a new pairing replaces the old one. */
    suspend fun setAnchor(origin: String) {
        context.scanWebSession.edit { it[anchorKey] = origin }
    }

    /** Forget the anchor only (e.g. the relay reported the session revoked). Web state is left —
     * a re-pair on the same origin keeps working without it having been destroyed. */
    suspend fun clearAnchor() {
        context.scanWebSession.edit { it.remove(anchorKey) }
    }

    /** Forget the anchor and clear this app's web state for it: the full local unpair. */
    suspend fun unpair() {
        val origin = currentAnchor()
        clearAnchor()
        if (origin != null) clearWebState(origin)
    }

    /**
     * Expire the cookies held for [origin] and drop its web storage. Best-effort by design: a
     * failure to clear (no WebView machinery up yet, malformed value) must not lose the unpair —
     * the anchor is already gone by the time this runs.
     */
    private fun clearWebState(origin: String) {
        val parsed = Uri.parse(origin)
        val host = parsed.host ?: return
        runCatching {
            val manager = CookieManager.getInstance()
            manager.getCookie(origin)
                ?.split(';')
                ?.map { it.substringBefore('=').trim() }
                ?.filter { it.isNotEmpty() }
                ?.forEach { name -> manager.setCookie(origin, "$name=; Path=/; Max-Age=0") }
            manager.flush()
        }
        runCatching { WebStorage.getInstance().deleteOrigin("${parsed.scheme ?: "https"}://$host") }
    }
}
