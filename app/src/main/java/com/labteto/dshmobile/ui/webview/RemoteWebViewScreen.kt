package com.labteto.dshmobile.ui.webview

import android.graphics.Bitmap
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.labteto.dshmobile.BuildConfig
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.components.DsButton
import com.labteto.dshmobile.ui.components.DsButtonVariant
import com.labteto.dshmobile.ui.components.StateDot
import com.labteto.dshmobile.ui.components.StateDotState
import com.labteto.dshmobile.ui.theme.DsSpacing
import com.labteto.dshmobile.ui.theme.DsTheme
import com.labteto.dshmobile.ui.theme.DsType
import com.labteto.dshmobile.webview.PairingDomainWhitelist
import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Budget for the first page of a pairing session. A tunnel origin reachable from the computer
 * answers in single-digit seconds (measured); 25 covers a slow mobile network without letting a
 * blackholed connection — which the WebView may never error out on its own — spin forever.
 */
private const val LOAD_TIMEOUT_MS = 25_000L

/**
 * The Phase 2 shell: the official Web GUI, served by the `dsh-remote-web-ui` plugin, running
 * inside this app instead of whatever browser a QR link would have opened.
 *
 * Session persistence is the whole point of the shell: cookies are accepted up front and flushed
 * on every page finish, so a paired session survives the process dying — and the plugin's reopen
 * service worker is enabled explicitly, because it is what turns a relaunch into one tap (it does
 * nothing unless a controller exists to host it).
 *
 * Every navigation — link, redirect, form target — re-passes the same gate the scan passed
 * ([PairingDomainWhitelist.isAdmitted], with the same LAN-toggle value). The first URL is admitted
 * by construction (it arrived as a [PairingDomainWhitelist.Verdict.Allowed] or an anchor that
 * [AnchorPolicy] re-validated); everything after it is only ever the page's own say-so, which is
 * exactly what the gate is for (plan P1).
 *
 * Landing and revocation are reported rather than handled here (S4): every page finish calls
 * [onLanded] with the URL the WebView actually settled on — the caller turns a relay landing into
 * an anchor — and a main-frame 403 calls [onRevoked] and shows the revocation message: the gate
 * answers 403 to a device it no longer knows, which is what the plugin's "stop" and an expired
 * pairing token both look like from here (plan P8). The failure overlay's buttons are the
 * recovery paths: retry, rescan ([onRescan]), and — when there is an anchor to drop — unpair
 * ([onUnpair]).
 *
 * The bridge mode (device token → PC bridge → harness) is untouched by this screen; scan pairing
 * is a parallel entry, and the two never share state (plan P10).
 *
 * @param url the admitted pairing URL or re-validated anchor to load.
 * @param allowLan the scan screen's LAN-toggle value at pairing time; navigations are judged with
 * it, so a session can never widen what its own scan allowed.
 * @param onExit called when the user leaves the screen with no WebView history to pop.
 * @param onLanded called with the settled URL on every page finish.
 * @param onRevoked called once when the main frame is answered 403.
 * @param onRescan called when the user chooses re-scan from the failure overlay.
 * @param onUnpair called when the user chooses to drop the anchor from the failure overlay;
 * null hides the button (nothing anchored to drop).
 */
@Composable
fun RemoteWebViewScreen(
    url: String,
    allowLan: Boolean,
    onExit: () -> Unit,
    onLanded: (String) -> Unit,
    onRevoked: () -> Unit,
    onRescan: () -> Unit,
    onUnpair: (() -> Unit)? = null,
) {
    val colors = DsTheme.colors
    var webView by remember { mutableStateOf<WebView?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf<String?>(null) }
    var revoked by remember { mutableStateOf(false) }
    var lastLoaded by remember { mutableStateOf<String?>(null) }
    // Whether this screen has ever rendered a page. The loading overlay and the load timeout
    // apply only until then: a first load that never arrives is the phone-network-is-dead case
    // (a blackholed connection errors slowly or never, and "Loading…" would otherwise spin
    // forever), while an in-GUI navigation is covered by the chrome already on screen.
    var everLoaded by remember { mutableStateOf(false) }

    // First-load watchdog: if nothing has rendered within the budget, say so through the failure
    // overlay instead of spinning. Retrying is one tap; the honest state beats a fake one.
    val firstLoadContext = LocalContext.current
    LaunchedEffect(everLoaded, url) {
        if (!everLoaded) {
            delay(LOAD_TIMEOUT_MS)
            if (!everLoaded && !loaded && failed == null) {
                failed = firstLoadContext.getString(R.string.scanweb_load_timeout)
            }
        }
    }

    // Back is history-first: the GUI is a multi-page app, and a back that exits on the first
    // press would throw the user out of a page they only just opened (plan P7).
    BackHandler { webView?.let { if (it.canGoBack()) it.goBack() else onExit() } }

    DisposableEffect(webView) {
        onDispose { webView?.destroy() }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                CookieManager.getInstance().setAcceptCookie(true)
                // The plugin's reopen flow is service-worker-based; without an explicit
                // controller the SW never registers and relaunches lose their one-tap path.
                // The setter is deprecated from API 34 in favour of ServiceWorkerWebClient, which
                // does not exist below 34 — minSdk is 26, so the one call that works everywhere
                // is this one. There is no getter, so Kotlin will not synthesise a property.
                runCatching {
                    ServiceWorkerController.getInstance().setServiceWorkerClient(
                        object : ServiceWorkerClient() {
                            // Null = let the WebView handle it: the SW serves same-origin shell
                            // requests, and duplicating the navigation gate here would only break it.
                            override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? = null
                        },
                    )
                }
                WebView(context).apply {
                    // Same debug affordance the terminal panel gives: inspect while developing,
                    // nothing in a release build.
                    WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        setSupportZoom(false)
                        setBuiltInZoomControls(false)
                        // A tunnel origin loading clear-text subresources is not a shape this
                        // plugin produces; refusing it is free and closes a downgrade path.
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val target = request.url.toString().toHttpUrlOrNull()
                            // True = refused: the WebView stays where it is. The user sees the
                            // page not move; the refusal surfaces by not happening.
                            return target == null || !PairingDomainWhitelist.isAdmitted(target, allowLan)
                        }

                        override fun onPageStarted(view: WebView, requestUrl: String, favicon: Bitmap?) {
                            loaded = false
                            failed = null
                            revoked = false
                        }

                        override fun onPageFinished(view: WebView, requestUrl: String) {
                            loaded = true
                            everLoaded = true
                            // Not optional: cookies live in RAM until flushed, and a process
                            // death before the next flush is how a pairing silently evaporates.
                            CookieManager.getInstance().flush()
                            // The settled URL is the anchor decision's input: the caller's
                            // policy decides whether this landing is worth relaunching at.
                            onLanded(requestUrl)
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError,
                        ) {
                            // Subresource failures are the page's business. Only a dead main
                            // frame means "the computer is off or the tunnel changed".
                            if (request.isForMainFrame) failed = error.description?.toString() ?: request.url.toString()
                        }

                        override fun onReceivedHttpError(
                            view: WebView,
                            request: WebResourceRequest,
                            errorResponse: WebResourceResponse,
                        ) {
                            // The gate answers 403 to a device it no longer knows — the plugin's
                            // "stop", or a pairing token that expired between QR and claim. Other
                            // statuses are ordinary failures for the overlay below.
                            if (request.isForMainFrame && errorResponse.statusCode == 403) {
                                revoked = true
                                failed = "HTTP ${errorResponse.statusCode}"
                                onRevoked()
                            }
                        }

                        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                            // A tunnel origin presents a valid certificate; anything else is not
                            // the plugin, and proceeding would pair the phone to an impostor.
                            handler.cancel()
                        }
                    }
                    webView = this
                    lastLoaded = url
                    loadUrl(url)
                }
            },
            update = { view ->
                // The screen is keyed to one pairing; a url change while alive (not a navigation —
                // those never reach here) means a new pairing was opened over this one.
                if (lastLoaded != url) {
                    lastLoaded = url
                    view.loadUrl(url)
                }
            },
        )

        // Progress and failure read as states of this screen, not of a browser: until the first
        // frame there is nothing to interact with, and a failed main frame has a retry and an out.
        // In-GUI navigations keep the old page visible, the way a browser tab does.
        if (!loaded && failed == null && !everLoaded) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.common_loading), style = DsType.std14, color = colors.labelTertiary)
            }
        }
        failed?.let { detail ->
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = colors.bgBase,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                        .padding(DsSpacing.xlarge),
                    verticalArrangement = Arrangement.spacedBy(DsSpacing.large, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StateDot(StateDotState.Error, size = 8.dp)
                        Spacer(Modifier.width(DsSpacing.xsmall))
                        Text(
                            stringResource(
                                // A 403 is not "broken" — it is "no longer yours". The message
                                // says the thing the user can act on: rescan.
                                if (revoked) R.string.scanweb_revoked else R.string.scanweb_load_failed,
                            ),
                            style = DsType.std14Strong,
                            color = colors.labelPrimary,
                        )
                    }
                    Text(detail, style = DsType.small13, color = colors.labelTertiary)
                    if (!revoked) {
                        DsButton(
                            text = stringResource(R.string.common_retry),
                            onClick = { webView?.reload() },
                            variant = DsButtonVariant.Info,
                        )
                    }
                    DsButton(
                        text = stringResource(R.string.scanweb_fail_rescan),
                        onClick = onRescan,
                        variant = if (revoked) DsButtonVariant.Info else DsButtonVariant.Ghost,
                    )
                    if (onUnpair != null) {
                        DsButton(
                            text = stringResource(R.string.scanweb_unpair),
                            onClick = onUnpair,
                            variant = DsButtonVariant.Ghost,
                        )
                    }
                    DsButton(
                        text = stringResource(R.string.common_back),
                        onClick = onExit,
                        variant = DsButtonVariant.Ghost,
                    )
                }
            }
        }
    }
}
