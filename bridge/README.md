# dsh-bridge

A single-file Node.js (≥ 20) reverse proxy that stands between the DSH Mobile app and a local
`dsh web` instance, adding what the harness itself does not offer a remote phone:

- **Device enrolment** — per-device 64-hex tokens, issued on the PC (`node bridge.js devices add
  "My phone"`), verified on every request (SHA-256, the raw token never stored);
- **Session bootstrap** — the phone exchanges its device token for the harness's launch-token
  cookie through the bridge, so the launch token never appears on the phone's screen or clipboard;
- **Fail-closed forwarding** — no valid device credential → no byte reaches the harness;
- **Approval routing** — tool-approval answers posted by the phone are routed to the harness's
  event stream (first answer wins; replays are inert);
- **Audit log** — one append-only line per request (no bodies, no tokens) under `审计日志/`;
- **Immediate revocation** — `devices revoke <id>` takes effect on the next request without a
  bridge restart (registry hot-reloads on file change).

## Running

```bash
node bridge.js bridge.config.json        # config optional; defaults below
node bridge.js devices add "My phone"    # prints the one-time token once
node bridge.js devices list
node bridge.js devices revoke <id>
```

`bridge.config.json`:

```json
{
  "listenHost": "<this-PC's-LAN-IP>",
  "listenPort": 3090,
  "harnessHost": "127.0.0.1",
  "harnessPort": 3080
}
```

Point the app's host field at `http://<this-PC's-LAN-IP>:3090/<device-token>/`.

## Security notes

- The listener is plain HTTP: on a shared/untrusted network, a device token can be read off the
  wire by a listener on the same segment. Keep to trusted networks, rotate/revoke freely (tokens
  are cheap), or front the bridge with TLS (see the project docs for a certificate helper).
- The bridge binds the LAN address you give it — do not bind `0.0.0.0` unless you mean to.
- Everything the bridge persists (`devices.json`, audit log) lives next to `bridge.js`.

## Test suite

27 behavior tests (Node built-in test runner): `node --test` in this directory against the
original project layout — see the repository's CI notes.
