package com.labteto.dshmobile.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.labteto.dshmobile.BuildConfig
import com.labteto.dshmobile.R
import com.labteto.dshmobile.connection.ConnectionPhase
import com.labteto.dshmobile.termux.HarnessControl
import com.labteto.dshmobile.termux.HarnessControlFailure
import com.labteto.dshmobile.termux.TermuxPaths
import com.labteto.dshmobile.ui.components.DsButton
import com.labteto.dshmobile.ui.components.DsButtonVariant
import com.labteto.dshmobile.ui.components.DsDialog
import com.labteto.dshmobile.ui.components.DsToastHost
import com.labteto.dshmobile.ui.components.rememberDsToast
import com.labteto.dshmobile.ui.screens.connect.ConnectScreen
import com.labteto.dshmobile.ui.screens.main.MainScreen
import com.labteto.dshmobile.ui.screens.pair.PairScreen
import com.labteto.dshmobile.ui.screens.settings.SettingsScreen
import com.labteto.dshmobile.ui.scan.ScanPairScreen
import com.labteto.dshmobile.ui.webview.RemoteWebViewScreen
import com.labteto.dshmobile.ui.theme.DsAnimations
import com.labteto.dshmobile.ui.theme.DsSpacing
import com.labteto.dshmobile.ui.theme.DsTheme
import com.labteto.dshmobile.ui.theme.DsType
import com.labteto.dshmobile.ui.theme.DshTheme
import com.labteto.dshmobile.ui.theme.ThemePreference
import com.labteto.dshmobile.update.AvailableUpdate
import com.labteto.dshmobile.webview.AnchorPolicy
import com.labteto.dshmobile.webview.WebViewSessionStore
import kotlinx.coroutines.launch

/** Application root: theme + locale-aware shell, connect vs. main routing. */
@Composable
fun AppRoot(viewModel: AppViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val connection by viewModel.connectionState.collectAsStateWithLifecycle()
    val themePreference = remember(settings.themePreference) {
        runCatching { ThemePreference.valueOf(settings.themePreference.uppercase()) }
            .getOrDefault(ThemePreference.SYSTEM)
    }

    val update by viewModel.availableUpdate.collectAsStateWithLifecycle()
    // On every return to the foreground, not just the first composition: the checker decides
    // whether enough time has passed to ask GitHub again.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.checkForUpdate(BuildConfig.VERSION_NAME) }

    DshTheme(preference = themePreference) {
        val toast = rememberDsToast()
        // Hidden, not dismissed: an install that was handed to Termux should not also record
        // the release as declined, or a failed download would never be offered again.
        var updateHidden by rememberSaveable { mutableStateOf(false) }
        val harnessControl by viewModel.harnessControl.collectAsStateWithLifecycle()
        val installFailed = (harnessControl as? HarnessControl.Failed)?.reason as? HarnessControlFailure.InstallFailed
        val installFailedText = installFailed?.let { stringResource(R.string.update_install_failed, it.detail) }
        LaunchedEffect(installFailedText) {
            if (installFailedText != null) {
                toast.second(installFailedText)
                viewModel.acknowledgeHarnessControl()
                updateHidden = false
            }
        }
        var showSettings by rememberSaveable { mutableStateOf(false) }
        // Pairing is a detour off the connect screen rather than a mode of it: it owns the camera,
        // it can succeed against an address the connect screen never listed, and it ends by
        // connecting — at which point the routing below carries on as if the relay had always been
        // remembered. `pairUrl` is saveable because the scan launches another activity, and coming
        // back to an empty address field would lose the one thing the user had already supplied.
        var showPair by rememberSaveable { mutableStateOf(false) }
        var pairUrl by rememberSaveable { mutableStateOf<String?>(null) }
        // Phase 2's scan pairing is a detour of the same shape: another activity owns the camera,
        // and the route below must survive the process death that can follow, so saveable too.
        // The LAN toggle and the opened URL live here rather than in the scan screen: the WebView
        // judges navigations with the same toggle the scan was judged with, and one owner is how
        // that stays true.
        var showScanWeb by rememberSaveable { mutableStateOf(false) }
        var scanLanAllowed by rememberSaveable { mutableStateOf(false) }
        var scanWebUrl by rememberSaveable { mutableStateOf<String?>(null) }
        val showMain = connection.phase == ConnectionPhase.CONNECTED ||
            (connection.phase == ConnectionPhase.RECONNECTING && connection.hasConnected)
        val route = when {
            showSettings -> RootRoute.Settings
            showPair -> RootRoute.Pair
            showScanWeb -> RootRoute.ScanWeb
            showMain -> RootRoute.Main
            else -> RootRoute.Connect
        }
        Box(Modifier.fillMaxSize().background(DsTheme.colors.bgBase)) {
            // One motion for every top-level change: the new screen settles in from slightly
            // smaller while the old one gets out of the way. Connecting used to cut straight from
            // the connect form to a full chat in a single frame, which read as a flash rather than
            // as arriving somewhere.
            AnimatedContent(
                targetState = route,
                transitionSpec = { DsAnimations.screenEnter togetherWith DsAnimations.screenExit },
                label = "rootRoute",
            ) { current ->
                when (current) {
                    RootRoute.Settings -> SettingsScreen(onClose = { showSettings = false })
                    RootRoute.Pair -> PairScreen(onClose = { showPair = false }, prefillUrl = pairUrl)
                    RootRoute.ScanWeb -> ScanWebRoute(
                        scanLanAllowed = scanLanAllowed,
                        onScanLanAllowedChange = { scanLanAllowed = it },
                        scanWebUrl = scanWebUrl,
                        onScanWebUrlChange = { scanWebUrl = it },
                        onClose = { showScanWeb = false },
                    )
                    RootRoute.Main -> MainScreen(onOpenSettings = { showSettings = true })
                    RootRoute.Connect -> ConnectScreen(
                        onOpenSettings = { showSettings = true },
                        onPair = { url ->
                            pairUrl = url
                            showPair = true
                        },
                        onScanWeb = { showScanWeb = true },
                    )
                }
            }
            DsToastHost(toast, modifier = Modifier.fillMaxWidth())
        }

        // Offered over whatever is on screen, and only once per release: dismissing records the
        // version, so the next launch is quiet until there is a newer one.
        update?.takeIf { !updateHidden }?.let { available ->
            val installStarted = stringResource(R.string.update_install_started)
            val copied = stringResource(R.string.common_copied)
            UpdateDialog(
                update = available,
                installCommand = viewModel.installCommand(available),
                onInstallViaTermux = if (viewModel.termuxInstalled && available.apk != null) {
                    {
                        viewModel.installViaTermux(available)
                        toast.second(installStarted)
                        updateHidden = true
                    }
                } else {
                    null
                },
                hasTermuxPermission = viewModel::hasTermuxPermission,
                onCopied = { toast.second(copied) },
                onDismiss = { viewModel.dismissUpdate(available.version) },
            )
        }
    }
}

/** The top-level screens [AppRoot] switches between. */
private enum class RootRoute { Connect, Main, Settings, Pair, ScanWeb }

/**
 * The scan-web route, S4 shape: a remembered anchor opens the Web UI directly — no QR, no scan
 * screen — and everything else is a path back to one.
 *
 * Priority: an open scan result first (the user just scanned; that is the live intent), then the
 * anchor (relaunch), then the scan screen. A rescan from an anchored session flips
 * [scanOverride] so the scan screen shows even though the anchor is still valid — a failure
 * there must not strand the user in a WebView that cannot load, and a fresh pairing overwrites
 * the anchor on its first landing anyway.
 *
 * The anchor is read once via `AnchorPolicy.relaunchTarget` (storage is untrusted input: a
 * tampered value reads as "no anchor") and nothing renders until that read completes — a null
 * first guess would flash the scan screen in front of a paired session every single launch.
 */
@Composable
private fun ScanWebRoute(
    scanLanAllowed: Boolean,
    onScanLanAllowedChange: (Boolean) -> Unit,
    scanWebUrl: String?,
    onScanWebUrlChange: (String?) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val store = remember { WebViewSessionStore(context) }
    val scope = rememberCoroutineScope()
    val anchorState by produceState(false to (null as String?)) {
        value = true to AnchorPolicy.relaunchTarget(store.currentAnchor())
    }
    val (anchorKnown, anchor) = anchorState
    var scanOverride by rememberSaveable { mutableStateOf(false) }

    val rememberAnchor: (String) -> Unit = { landed ->
        AnchorPolicy.anchorFor(landed)?.let { origin -> scope.launch { store.setAnchor(origin) } }
    }
    val dropToScanScreen: () -> Unit = {
        onScanWebUrlChange(null)
        scanOverride = true
    }

    val opened = scanWebUrl
    when {
        opened != null -> RemoteWebViewScreen(
            url = opened,
            allowLan = scanLanAllowed,
            onExit = { onScanWebUrlChange(null) },
            onLanded = rememberAnchor,
            onRevoked = { scope.launch { store.clearAnchor() } },
            onRescan = dropToScanScreen,
            onUnpair = {
                scope.launch { store.unpair() }
                onScanWebUrlChange(null)
                scanOverride = false
            },
        )

        anchor != null && !scanOverride -> RemoteWebViewScreen(
            url = anchor,
            allowLan = scanLanAllowed,
            onExit = onClose,
            onLanded = rememberAnchor,
            // Revoked while relaunching: the anchor is dropped now; the overlay's rescan button
            // is the way out (retrying a 403 would only 403 again).
            onRevoked = { scope.launch { store.clearAnchor() } },
            onRescan = dropToScanScreen,
            onUnpair = {
                scope.launch { store.unpair() }
                scanOverride = false
            },
        )

        anchorKnown -> ScanPairScreen(
            allowLan = scanLanAllowed,
            onAllowLanChange = onScanLanAllowedChange,
            anchor = anchor,
            onUnpair = {
                scope.launch { store.unpair() }
                scanOverride = false
            },
            onOpen = onScanWebUrlChange,
            onClose = onClose,
        )

        // Anchor not yet read: nothing — the route animation covers the gap.
        else -> {}
    }
}

/**
 * "There is a newer release."
 *
 * The app still cannot update itself: the release page is a link out. What it can do, on a phone
 * with Termux, is hand Termux the download — `curl` the APK, check it against the published
 * `SHA256SUMS.txt`, and open the package installer — which needs no install permission of its
 * own. The same command is offered for the clipboard, for a phone administered over SSH.
 */
@Composable
private fun UpdateDialog(
    update: AvailableUpdate,
    installCommand: String?,
    onInstallViaTermux: (() -> Unit)?,
    hasTermuxPermission: () -> Boolean,
    onCopied: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = DsTheme.colors
    val uriHandler = LocalUriHandler.current
    val clipboard = LocalClipboardManager.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) onInstallViaTermux?.invoke() }
    DsDialog(title = stringResource(R.string.update_available_title), onDismiss = onDismiss) {
        Text(
            stringResource(R.string.update_available_body, update.version, BuildConfig.VERSION_NAME),
            style = DsType.std14,
            color = colors.labelSecondary,
            modifier = Modifier.padding(bottom = DsSpacing.medium),
        )
        Column(verticalArrangement = Arrangement.spacedBy(DsSpacing.small)) {
            if (onInstallViaTermux != null) {
                DsButton(
                    text = stringResource(R.string.update_install_termux),
                    onClick = {
                        if (hasTermuxPermission()) onInstallViaTermux() else permissionLauncher.launch(TermuxPaths.PERMISSION)
                    },
                    variant = DsButtonVariant.Info,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            DsButton(
                text = stringResource(R.string.update_open),
                onClick = {
                    runCatching { uriHandler.openUri(update.url) }
                    onDismiss()
                },
                variant = if (onInstallViaTermux == null) DsButtonVariant.Info else DsButtonVariant.Outline,
                modifier = Modifier.fillMaxWidth(),
            )
            if (installCommand != null) {
                DsButton(
                    text = stringResource(R.string.update_copy_command),
                    onClick = {
                        clipboard.setText(AnnotatedString(installCommand))
                        onCopied()
                    },
                    variant = DsButtonVariant.Ghost,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            DsButton(
                text = stringResource(R.string.update_later),
                onClick = onDismiss,
                variant = DsButtonVariant.Ghost,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
