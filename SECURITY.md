# Security

## Reporting a vulnerability

Report it privately through [GitHub security advisories](https://github.com/Rubik3x3/notchlink/security/advisories/new), not in
a public issue. Say which app and version it affects and how to reproduce it.

Only the [latest release](https://github.com/Rubik3x3/notchlink/releases/latest) gets fixes.

## How NotchLink protects you

- **Encrypted.** Every connection is HTTPS. Each device creates its own TLS certificate on first launch. On Android the private key lives in the Android Keystore and never leaves secure hardware.
- **Pinned identities.** The certificates are self-signed, so no authority vouches for them. Instead, each device announces the SHA-256 fingerprint of its certificate, and the connection is dropped if the certificate presented doesn't match. The sender's identity comes from that certificate, never from the request body.
- **Private by default.** With private mode on, only trusted devices can connect, and the multicast announcement carries no name, model or battery level.
- **Pairing by code.** The QR code carries the Mac's fingerprint and a random 128-bit key that only works once, while the code is on screen. The phone checks the fingerprint before sending anything.
- **Remote commands only from trusted devices.** Notifications, media keys, lock and sleep are ignored unless they come from a device you trusted.
- **Screen over Wi-Fi uses Android's Wireless debugging**, which is TLS-encrypted and only accepts computers paired with a code. NotchLink turns it on only while your Mac is on the same network, not when it is reached over a VPN. The unencrypted `adb tcpip` mode is never used.
- **Notification history stays on the Mac**, in a file only your user can read, for 7 days. Turning the history off deletes it.
- **Someone watching?** While anyone is viewing the Mac through Screen Sharing, a red dot pulses in the notch.

What data the apps use, and where it goes, is in the [privacy policy](docs/PRIVACY.md). How the devices recognize each other is
in [ARCHITECTURE.md](docs/ARCHITECTURE.md#how-they-recognize-each-other).
