package com.labteto.dshmobile.ui.scan

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.labteto.dshmobile.webview.PairingDomainWhitelist

/**
 * The scan entry for Phase 2 pairing: launches the zxing capture flow and routes its result
 * through [PairingDomainWhitelist] before anything downstream sees it.
 *
 * Reuses the same journeyapps contract the relay pairing screen uses, so there is one camera
 * pathway in the app, one permission prompt, and one fallback story. The plugin's QR is a URL
 * rather than the relay's JSON payload, so the two screens share nothing but the camera: a relay
 * QR scanned here is refused as NOT_A_URL noise rather than paired.
 *
 * [allowLan] is a parameter rather than read from inside so the toggle's value at scan time is the
 * value judged with — no captured-state question to get wrong across the activity result.
 */
@Composable
fun rememberPairScanLauncher(
    allowLan: Boolean,
    onVerdict: (PairingDomainWhitelist.Verdict) -> Unit,
): () -> Unit {
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        // A null payload is a cancel or a denied camera; both stay silent — the caller's screen
        // is still up, which is the fallback.
        result.contents?.let { text -> onVerdict(PairingDomainWhitelist.judge(text, allowLan)) }
    }
    return {
        scanner.launch(
            ScanOptions()
                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                // The pairing QR is read off a laptop screen often at an angle; orientation lock
                // buys nothing (same call the relay pairing screen makes).
                .setOrientationLocked(false),
        )
    }
}
