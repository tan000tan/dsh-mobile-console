package com.labteto.dshmobile.webview

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The scan gate, both modes. These cases are the contract the scan screen's messages and the
 * anchor store's re-entry check both lean on: a refusal reason is UI copy, the verdict is policy.
 *
 * The QR round-trip cases exist because "扫码解析" is a chain — camera decode to string, string to
 * verdict — and the link half of it is testable without a camera: the same zxing core that the
 * camera pathway decodes with encodes here, and the decoded string is judged like a scan.
 */
class PairingDomainWhitelistTest {

    private fun reason(text: String, allowLan: Boolean = false) =
        (PairingDomainWhitelist.judge(text, allowLan) as PairingDomainWhitelist.Verdict.Refused).reason

    private fun allowedUrl(text: String, allowLan: Boolean = false): String =
        (PairingDomainWhitelist.judge(text, allowLan) as PairingDomainWhitelist.Verdict.Allowed).url

    @Test fun httpsRelayOriginAdmitted() {
        assertEquals(
            "https://ab12cd34ef56.dsh-market.com/pair?t=tok",
            allowedUrl("https://ab12cd34ef56.dsh-market.com/pair?t=tok"),
        )
    }

    @Test fun httpsQuickTunnelAdmitted() {
        assertEquals(
            "https://some-random-words-here.trycloudflare.com/",
            allowedUrl("https://some-random-words-here.trycloudflare.com/"),
        )
    }

    @Test fun httpsForeignDomainRefused() {
        assertEquals(
            PairingDomainWhitelist.Refusal.DOMAIN_NOT_ALLOWED,
            reason("https://evil.example.com/pair?t=tok"),
        )
    }

    @Test fun suffixLookalikeRefused() {
        // dsh-market.com as a prefix of someone else's host, not a suffix of it.
        assertEquals(
            PairingDomainWhitelist.Refusal.DOMAIN_NOT_ALLOWED,
            reason("https://dsh-market.com.evil.example.com/"),
        )
    }

    @Test fun lanRefusedWhileToggleOff() {
        assertEquals(
            PairingDomainWhitelist.Refusal.LAN_DISABLED,
            reason("http://172.16.0.1:52580/pair?t=tok"),
        )
    }

    @Test fun lanAdmittedWhileToggleOn() {
        assertEquals(
            "http://172.16.0.1:52580/pair?t=tok",
            allowedUrl("http://172.16.0.1:52580/pair?t=tok", allowLan = true),
        )
    }

    @Test fun emulatorHostAliasAdmittedWhileToggleOn() {
        assertEquals(
            "http://10.0.2.2:3080/",
            allowedUrl("http://10.0.2.2:3080/", allowLan = true),
        )
    }

    @Test fun publicHttpRefusedEvenWithToggleOn() {
        assertEquals(
            PairingDomainWhitelist.Refusal.NOT_HTTPS,
            reason("http://203.0.113.7:52580/pair?t=tok", allowLan = true),
        )
    }

    @Test fun httpHostnameRefusedEvenWithToggleOn() {
        // DNS is not a policy check; the plugin's LAN QR carries a literal.
        assertEquals(
            PairingDomainWhitelist.Refusal.NOT_HTTPS,
            reason("http://my-pc.local:52580/", allowLan = true),
        )
    }

    @Test fun outside172PrivateRangeRefused() {
        assertEquals(
            PairingDomainWhitelist.Refusal.NOT_HTTPS,
            reason("http://172.32.0.1:52580/", allowLan = true),
        )
    }

    @Test fun garbageRefusedAsNotAUrl() {
        assertEquals(PairingDomainWhitelist.Refusal.NOT_A_URL, reason("hello world"))
    }

    @Test fun relayPairingPayloadRefusedAsNotAUrl() {
        // The native client's QR is a JSON payload, not a link; scanning one here must not pair it.
        assertEquals(
            PairingDomainWhitelist.Refusal.NOT_A_URL,
            reason("""{"v":1,"kind":"dsh-relay-pair","url":"https://r.example/","code":"12345678","expiresAt":1}"""),
        )
    }

    @Test fun credentialsInAuthorityRefused() {
        assertEquals(
            PairingDomainWhitelist.Refusal.HAS_USERINFO,
            reason("https://user:pass@ab12cd34ef56.dsh-market.com/"),
        )
    }

    @Test fun anchorPolicyMatchesScanPolicy() {
        assertTrue(PairingDomainWhitelist.isAdmitted("https://ab12cd34ef56.dsh-market.com/".toHttpUrl()))
        // A stored anchor is never looser than a fresh scan: LAN http needs the toggle too.
        assertTrue(!PairingDomainWhitelist.isAdmitted("http://172.16.0.1:52580/".toHttpUrl()))
        assertTrue(PairingDomainWhitelist.isAdmitted("http://172.16.0.1:52580/".toHttpUrl(), allowLan = true))
    }

    @Test fun qrRoundTripTunnelLinkJudged() {
        assertEquals(
            "https://ab12cd34ef56.dsh-market.com/pair?t=tok",
            allowedUrl(decodeQr("https://ab12cd34ef56.dsh-market.com/pair?t=tok")),
        )
    }

    @Test fun qrRoundTripLanLinkJudgedByToggle() {
        val decoded = decodeQr("http://172.16.0.1:52580/pair?t=tok")
        assertEquals(PairingDomainWhitelist.Refusal.LAN_DISABLED, reason(decoded))
        assertEquals("http://172.16.0.1:52580/pair?t=tok", allowedUrl(decoded, allowLan = true))
    }

    @Test fun savedVerdictRoundTrips() {
        val allowed = PairingDomainWhitelist.judge("https://ab12cd34ef56.dsh-market.com/pair?t=tok")
        val refused = PairingDomainWhitelist.judge("http://172.16.0.1:52580/")
        assertEquals(allowed, PairingDomainWhitelist.verdictFromSaved(PairingDomainWhitelist.verdictToSaved(allowed)))
        assertEquals(refused, PairingDomainWhitelist.verdictFromSaved(PairingDomainWhitelist.verdictToSaved(refused)))
        // The null (nothing scanned yet) is itself state; it must survive too, as the empty string.
        assertEquals(null, PairingDomainWhitelist.verdictFromSaved(PairingDomainWhitelist.verdictToSaved(null)))
        assertEquals("", PairingDomainWhitelist.verdictToSaved(null))
    }

    @Test fun tamperedSavedVerdictNeverAdmits() {
        // Unrecognised or stale entries degrade to "no verdict", never to a fabricated admission.
        assertEquals(null, PairingDomainWhitelist.verdictFromSaved("A|"))
        assertEquals(null, PairingDomainWhitelist.verdictFromSaved("R|NO_SUCH_REASON"))
        assertEquals(null, PairingDomainWhitelist.verdictFromSaved("garbage"))
    }

    /**
     * The adversarial suite (S5): hostile QR *images*, not strings — each attack is encoded to a
     * bitmap and read back through the same decode the camera pathway uses, then judged. A
     * refusal that only worked on hand-fed strings would be a gate that opens for any camera.
     */
    @Test fun adversarialQrImagesAllRefused() {
        val attacks = mapOf(
            // Foreign domains, plain and suffix-lookalike.
            "https://evil.example.com/pair?t=tok" to PairingDomainWhitelist.Refusal.DOMAIN_NOT_ALLOWED,
            "https://dsh-market.com.evil.example.com/" to PairingDomainWhitelist.Refusal.DOMAIN_NOT_ALLOWED,
            // Credentials smuggled in the authority of an otherwise-admitted host.
            "https://user:pass@ab12cd34ef56.dsh-market.com/" to PairingDomainWhitelist.Refusal.HAS_USERINFO,
            // LAN literal with the toggle off: the default posture refuses it.
            "http://172.16.0.1:52580/pair?t=tok" to PairingDomainWhitelist.Refusal.LAN_DISABLED,
            // Not http(s) at all, or not a URL at all.
            "javascript:alert(1)" to PairingDomainWhitelist.Refusal.NOT_A_URL,
            "dshmobile://host/anything" to PairingDomainWhitelist.Refusal.NOT_A_URL,
            "not a url just words" to PairingDomainWhitelist.Refusal.NOT_A_URL,
            // The native client's JSON payload must not pair through this flow either.
            """{"v":1,"kind":"dsh-relay-pair","url":"https://r.example/","code":"12345678","expiresAt":1}""" to
                PairingDomainWhitelist.Refusal.NOT_A_URL,
        )
        for ((content, expected) in attacks) {
            assertEquals("attack QR content: $content", expected, reason(decodeQr(content)))
        }
    }

    /** Adversarial with the LAN toggle already on: the widened gate still refuses non-LAN http. */
    @Test fun adversarialQrImagesRefusedEvenWithLanOn() {
        for (content in listOf(
            "http://8.8.8.8:80/", // public literal
            "http://my-pc.local:52580/", // DNS name, not a literal
            "http://172.32.0.1:52580/", // just outside the private 172.16/12
        )) {
            assertEquals(
                "attack QR content: $content",
                PairingDomainWhitelist.Refusal.NOT_HTTPS,
                reason(decodeQr(content), allowLan = true),
            )
        }
    }

    /** Encode [text] as a QR and decode it back with the same zxing core the camera path uses. */
    private fun decodeQr(text: String): String {
        val size = 256
        val matrix = QRCodeWriter().encode(
            text,
            BarcodeFormat.QR_CODE,
            size,
            size,
            mapOf(EncodeHintType.MARGIN to 1),
        )
        val pixels = IntArray(size * size) { i ->
            if (matrix[i % size, i / size]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        val source = RGBLuminanceSource(size, size, pixels)
        val result = QRCodeReader().decode(
            BinaryBitmap(HybridBinarizer(source)),
            mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)),
        )
        return result.text
    }
}
