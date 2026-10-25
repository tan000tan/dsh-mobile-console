package com.labteto.dshmobile.ui.scan

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.components.DsButton
import com.labteto.dshmobile.ui.components.DsButtonVariant
import com.labteto.dshmobile.ui.components.DsIconButton
import com.labteto.dshmobile.ui.components.StateDot
import com.labteto.dshmobile.ui.components.StateDotState
import com.labteto.dshmobile.ui.components.ToggleRow
import com.labteto.dshmobile.ui.theme.DsSpacing
import com.labteto.dshmobile.ui.theme.DsTheme
import com.labteto.dshmobile.ui.theme.DsType
import com.labteto.dshmobile.webview.PairingDomainWhitelist

/**
 * Phase 2 pairing, user-facing half: scan the `dsh-remote-web-ui` plugin's QR and open the Web GUI
 * it carries — inside this app, not in whatever browser a link would have grabbed.
 *
 * A sibling of the relay pairing screen, not a variant of it (plan P10): the bridge mode and the
 * relay mode below it keep working exactly as before; this is the third entry, and its outcomes
 * never touch the host list or the relay credential store.
 *
 * [allowLan] is lifted to the caller rather than owned here: the WebView opened by [onOpen] must
 * judge navigations with the same value the scan was judged with, and the anchor store (S4) will
 * need it too — one owner, no drift. The toggle reads next to its warning rather than in a
 * settings screen: it is a decision about the next scan, not a standing preference.
 */
@Composable
fun ScanPairScreen(
    allowLan: Boolean,
    onAllowLanChange: (Boolean) -> Unit,
    onOpen: (url: String) -> Unit,
    anchor: String?,
    onUnpair: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = DsTheme.colors
    BackHandler(onBack = onClose)
    // Bundle-safe through the whitelist's flatten/unflatten pair: the default saver cannot store
    // a sealed type, and a verdict set at save time (rotate, home, a second scan) would throw.
    val verdictSaver = Saver<PairingDomainWhitelist.Verdict?, String>(
        save = { PairingDomainWhitelist.verdictToSaved(it) },
        restore = { PairingDomainWhitelist.verdictFromSaved(it) },
    )
    var verdict by rememberSaveable(stateSaver = verdictSaver) { mutableStateOf<PairingDomainWhitelist.Verdict?>(null) }
    val scan = rememberPairScanLauncher(allowLan) { verdict = it }

    Surface(modifier = Modifier.fillMaxSize(), color = colors.bgBase) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(DsSpacing.xlarge),
            verticalArrangement = Arrangement.spacedBy(DsSpacing.large),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DsIconButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                    onClick = onClose,
                )
                Text(stringResource(R.string.scanweb_title), style = DsType.large20, color = colors.labelPrimary)
            }

            Text(
                stringResource(R.string.scanweb_subtitle),
                style = DsType.std14,
                color = colors.labelSecondary,
            )

            // The pairing-state half of the screen (plan: 配对状态页): with an anchor remembered,
            // the entry route opens the Web UI directly, so this card is where the anchor is
            // surfaced and where it can be dropped. Unpair clears this phone's half — the
            // plugin's device list remains the authoritative one.
            if (anchor != null) {
                Column(verticalArrangement = Arrangement.spacedBy(DsSpacing.small)) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = colors.hoverSolid,
                    ) {
                        Row(
                            modifier = Modifier.padding(DsSpacing.medium),
                            verticalAlignment = Alignment.Top,
                        ) {
                            StateDot(StateDotState.Done, size = 8.dp)
                            Spacer(Modifier.width(DsSpacing.xsmall))
                            Text(
                                stringResource(R.string.scanweb_paired_as, anchor),
                                style = DsType.small13,
                                color = colors.labelTertiary,
                            )
                        }
                    }
                    DsButton(
                        text = stringResource(R.string.scanweb_unpair),
                        onClick = onUnpair,
                        variant = DsButtonVariant.Ghost,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            DsButton(
                // The relay pairing screen's scan label, reused: same camera, same verb, and it
                // already exists in every locale.
                text = stringResource(R.string.pair_scan),
                onClick = scan,
                variant = DsButtonVariant.Info,
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                stringResource(R.string.scanweb_camera_hint),
                style = DsType.small13,
                color = colors.labelTertiary,
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = colors.bgLayer1,
            ) {
                Column(modifier = Modifier.padding(DsSpacing.medium)) {
                    ToggleRow(
                        label = stringResource(R.string.scanweb_lan_toggle),
                        checked = allowLan,
                        hint = stringResource(R.string.scanweb_lan_hint),
                        onChange = { onAllowLanChange(!allowLan) },
                    )
                }
            }

            verdict?.let { VerdictBlock(it, allowLan, onOpen) { verdict = it } }

            Spacer(Modifier.height(DsSpacing.xlarge))
        }
    }
}

/**
 * What became of the last scan, in terms of what to do next. A refusal names its rule; an
 * admission states the address and offers to open it, so a mis-scanned-but-allowed link can be
 * caught by eye before anything loads.
 */
@Composable
private fun VerdictBlock(
    verdict: PairingDomainWhitelist.Verdict,
    allowLan: Boolean,
    onOpen: (url: String) -> Unit,
    onVerdict: (PairingDomainWhitelist.Verdict) -> Unit,
) {
    val colors = DsTheme.colors
    when (verdict) {
        is PairingDomainWhitelist.Verdict.Allowed -> Column(verticalArrangement = Arrangement.spacedBy(DsSpacing.small)) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = colors.hoverSolid,
            ) {
                Row(
                    modifier = Modifier.padding(DsSpacing.medium),
                    verticalAlignment = Alignment.Top,
                ) {
                    StateDot(StateDotState.Done, size = 8.dp)
                    Spacer(Modifier.width(DsSpacing.xsmall))
                    Text(
                        stringResource(R.string.scanweb_admitted, verdict.url),
                        style = DsType.small13,
                        color = colors.labelTertiary,
                    )
                }
            }
            DsButton(
                text = stringResource(R.string.scanweb_open),
                onClick = {
                    // Re-judged here rather than trusted from the verdict: the verdict may be a
                    // restored save (stale policy, tampered state), and this button is the last
                    // thing between a URL and the WebView.
                    val recheck = PairingDomainWhitelist.judge(verdict.url, allowLan)
                    if (recheck is PairingDomainWhitelist.Verdict.Allowed) onOpen(recheck.url) else onVerdict(recheck)
                },
                variant = DsButtonVariant.Primary,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        is PairingDomainWhitelist.Verdict.Refused -> Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = colors.warnTertiary,
        ) {
            Row(
                modifier = Modifier.padding(DsSpacing.medium),
                verticalAlignment = Alignment.Top,
            ) {
                StateDot(StateDotState.Error, size = 8.dp)
                Spacer(Modifier.width(DsSpacing.xsmall))
                Text(
                    stringResource(refusalText(verdict.reason)),
                    style = DsType.small13,
                    color = colors.warnLabel,
                )
            }
        }
    }
}

private fun refusalText(reason: PairingDomainWhitelist.Refusal) = when (reason) {
    PairingDomainWhitelist.Refusal.NOT_A_URL -> R.string.scanweb_refusal_not_url
    PairingDomainWhitelist.Refusal.NOT_HTTPS -> R.string.scanweb_refusal_not_https
    PairingDomainWhitelist.Refusal.HAS_USERINFO -> R.string.scanweb_refusal_userinfo
    PairingDomainWhitelist.Refusal.DOMAIN_NOT_ALLOWED -> R.string.scanweb_refusal_domain
    PairingDomainWhitelist.Refusal.LAN_DISABLED -> R.string.scanweb_refusal_lan_off
}
