# DSH Mobile Console

An Android client for the **DeepSeek Harness (DSH)** — plus a tiny PC-side bridge — that lets you
drive a harness running on your computer from your phone, over your LAN or over the internet,
without handing your session to a random browser.

The Android app is a fork of the open-source **DSH Mobile** app (MIT — see `LICENSE` and the
credits below), extended here with a device-token bridge mode and a scan-to-pair Web UI mode.

## Two ways in

| Mode | How it works | Best for |
|---|---|---|
| **Bridge mode** | A small Node.js reverse proxy (`bridge/`) on the PC enrolls phones with per-device tokens and forwards the app's native protocol to a local `dsh web` | Full native app UI, LAN, per-device revoke, audit log |
| **Scan mode (Web UI)** | Scan the QR shown by the [`dsh-remote-web-ui`](https://www.npmjs.com/package/@linxin666/dsh-remote-web-ui) plugin; the official Web GUI opens inside the app's hardened WebView (https-only domain whitelist by default, opt-in LAN direct, anchored to the plugin's stable relay origin) | Zero-config remote access through the plugin's Cloudflare tunnel — works from mobile data, no firewall changes |

Both modes live side by side; neither touches the other's state.

## Security posture

- **Scan mode**: a scanned URL is attacker-controlled until proven otherwise. Only `https` on
  `*.dsh-market.com` / `*.trycloudflare.com` loads; plain-http LAN IP literals are admitted only
  behind an explicit on-screen toggle (default off) because the pairing token rides the URL.
  Every in-page navigation re-passes the same gate. SSL errors are refused outright.
- **Bridge mode**: per-device 64-hex tokens, cookie-exchange handshake, fail-closed proxy
  (no credential → no forward), device revocation effective immediately across processes.
- The native pairing flow (dsh-relay QR payloads) and this project's scan mode are mutually
  incompatible by design: a relay JSON payload scanned in Web-UI mode is refused, not paired.

See `SECURITY.md` (from upstream) for the base app's trust model.

## Building the app

```bash
# JDK 17, Android SDK 35 (local.properties or ANDROID_HOME)
./gradlew :app:assembleDebug
# release (unsigned unless DSH_KEYSTORE etc. are provided)
DSH_VERSION_NAME=0.19.0 ./gradlew :app:assembleRelease
```

Unit tests (450 across `:app`, `:core`, `:conformance`): `./gradlew :app:testDebugUnitTest`.

## The bridge

See [`bridge/README.md`](bridge/README.md). It is a single-file Node ≥ 20 service: `node bridge.js
bridge.config.json`. It stores nothing about you beyond `devices.json` (device ids, names, token
hashes) and an append-only audit log, both local to its directory.

## Credits & license

- **MIT**, this repository and upstream — see [`LICENSE`](LICENSE) ("DSH Mobile contributors").
- The Android app builds on the open-source **DSH Mobile** project and its contributors
  (`com.labteto.dshmobile`); its architecture, wire protocol implementation and test harness
  (`core/`, `conformance/`, `mock-harness/`) are theirs.
- Scan mode interoperates with — but is not part of —
  [`@linxin666/dsh-remote-web-ui`](https://www.npmjs.com/package/@linxin666/dsh-remote-web-ui),
  a third-party plugin for the DeepSeek Harness.
- "DeepSeek Harness" and DSH are products of their respective owners; this project is an
  independent client and is not affiliated with them.

## Status

v0.19.0 — scan-to-pair Web UI mode (S1–S6 of the phase-2 plan), 450 unit tests green,
logic-level adversarial coverage for the QR gate. Real-device acceptance of the camera and
WebView runtime paths is in progress; see the release notes for what is and is not yet
verified on hardware.
