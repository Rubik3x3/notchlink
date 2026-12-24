<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/brand/banner-dark.png">
  <img src="docs/brand/banner.png" alt="NotchLink: your Android, right in your Mac's notch" width="100%">
</picture>

<p align="center">
  <a href="https://github.com/Rubik3x3/notchlink/releases/latest/download/NotchLink.zip"><img alt="Download for Mac" src="https://img.shields.io/badge/Download_for_Mac-0B0B0F?style=for-the-badge&logo=apple&logoColor=white"></a>
  <a href="https://github.com/Rubik3x3/notchlink/releases/latest/download/NotchLink.apk"><img alt="Download for Android" src="https://img.shields.io/badge/Download_for_Android-30D158?style=for-the-badge&logo=android&logoColor=white"></a>
</p>
<!-- Once the app is on Google Play, take this out of the comment:
<p align="center">
  <a href="https://play.google.com/store/apps/details?id=ar.talarico.notchlink"><img alt="Get it on Google Play" src="docs/store/google-play-badge.png" height="64"></a>
</p>
-->

<p align="center">
  <b>English</b> · <a href="README.es.md">Español</a>
</p>

**Drag a file to the notch and it's on your phone. Get a message on your phone and answer it from the notch.** NotchLink connects your Android and your Mac over your own Wi-Fi: free, open source, with no accounts and no cloud.

<p align="center">
  <img src="docs/media/send.webp" alt="Dragging a photo from a folder onto the phone in the notch, which shows the progress until it is sent" width="800">
</p>

If it's useful to you, a star helps other people find it.

## Start in three steps

1. **Mac:** [download NotchLink](https://github.com/Rubik3x3/notchlink/releases/latest/download/NotchLink.zip), unzip it, move it to Applications and open it. Allow **Local Network** when macOS asks. ([macOS blocks it the first time?](#install))
2. **Android:** [download the app](https://github.com/Rubik3x3/notchlink/releases/latest/download/NotchLink.apk) and open it.
3. **Pair them:** on the Mac, click the NotchLink icon in the menu bar → **Pair a Phone…**. On the phone, tap **Pair** and point it at the code.

That's it. From then on they find each other whenever they're on the same network.

<p align="center">
  <img src="docs/media/mockup.png" alt="A message in the notch of a Mac, and the Android app receiving a file" width="800">
</p>

## What you can do

### Receive from the phone

Share from any Android app and accept in the notch. Then drag the file straight into whatever you're working on.

<p align="center">
  <img src="docs/media/receive.webp" alt="Accepting a photo from the phone in the notch and dragging it into a document" width="800">
</p>

### Answer messages and silence calls

Phone notifications show up in the notch. Reply, dismiss or silence without touching the phone. Verification codes are copied, ready to paste.

<p align="center">
  <img src="docs/media/reply.webp" alt="Answering a message from the notch, then silencing a call" width="800">
</p>

### Use it on a Mac without a notch

NotchLink draws a small one at the top of the screen. At rest it shows the phone's battery, and during a transfer, the progress. It stays out of the way of full-screen apps.

<p align="center">
  <img src="docs/media/no-notch.png" alt="The drawn notch showing the phone's battery, and below, a transfer at 62%" width="800">
</p>

### And also

- **See and use the phone's screen** in a Mac window, or its camera.
- **Control the Mac from the phone**, as a trackpad or as a remote for music, volume, lock and sleep.
- **Scan documents** with the phone and get a PDF on the Mac.
- **Find the phone:** make it ring from the notch, even on silent.

<details>
<summary><b>Every feature in detail</b></summary>

**Transfers**

- Files in both directions, and whole folders from the Mac, with progress, speed and time left. If the connection drops or Android closes the app while sending, the transfer continues where it stopped.
- Cancelling deletes the file that was halfway. If others had already arrived, the notch asks whether to keep or delete them.
- Every incoming transfer asks first. Choose **Always** to trust a device and skip the question next time.
- On the Mac, drop files on the notch, use **Open With → NotchLink** in Finder, or pick files from the menu bar. Received files land in Downloads and stay on a shelf in the notch, with thumbnails you can drag into any app. Right-click one to copy it, copy its text, save it or send it with AirDrop.
- On Android, share from any app (Photos, Files, Chrome…) or use the app itself. Transfers arrive even with the app closed, as a notification with **Accept** and **Decline**.
- Text goes straight to the other device's clipboard. On the Mac, a received link opens with one click.

**Phone and Mac together**

- **Notifications you can answer.** Phone notifications appear in the notch, one after another. Reply to messages from there, or dismiss them on both devices. If the Mac isn't reachable, they wait up to five minutes. Verification codes are copied to the Mac clipboard, ready to paste.
- **Calls.** See who is calling and silence the phone without touching it. The ringer goes back to how it was when the call ends.
- **Latest photo.** Take a photo or a screenshot on the phone and it shows up in the notch: drag it into any app, copy it, or copy the text in it. Off until you turn it on. Not in the Google Play version.
- **Scan a document.** Photograph the pages with the phone and get a PDF on the Mac, with each sheet cropped, straightened and cleaned up. Start it from the phone or from the camera button in the notch. The PDF is made on the Mac.
- **Notification history.** What the phone received in the last 7 days, one click away in the notch. Verification codes are never saved, and you can turn it off in the settings.
- **Keyboard shortcuts.** Open the notch (⌃⌥N), send the clipboard (⌃⌥V) or open the history (⌃⌥H) from any app. Change them, or add one to scan or to find the phone, in the menu bar → **Settings…**
- **Battery.** The phone's battery level is shown in the notch, with a warning below 20% and a sign when you plug it in.
- **Phone screen and camera on the Mac.** One click opens the phone's screen in a window you can use with mouse and keyboard, or its front or back camera as a webcam-style window. Works over USB or Wi-Fi, using [scrcpy](https://github.com/Genymobile/scrcpy).
- **Control the Mac from the phone.** The phone becomes a trackpad for macOS Screen Sharing: move between displays, scroll, right-click, switch Spaces and type. If the Mac is asleep, the phone wakes it up with Wake-on-LAN.
- **Remote.** Play/pause, next, previous, volume, mute, lock and sleep, without opening the screen.
- **Find the phone.** One click in the notch makes it ring at full volume, even on silent, until you tap **Stop** on either one.
- **Quick Settings tiles.** *Send clipboard* and *Control Mac*, one tap from anywhere on Android.

</details>

## Contents

- [Install](#install)
- [What to turn on](#what-to-turn-on)
- [How to use it](#how-to-use-it)
- [Security](#security)
- [Troubleshooting](#troubleshooting)
- [Build from source](#build-from-source)
- [How it is built](#how-it-is-built)
- [Contributing](#contributing)
- [License](#license)

## Install

| | You need |
|---|---|
| Mac | macOS 14 or later, Apple silicon or Intel: MacBook Air and Pro from 2018, iMac from 2019, iMac Pro from 2017, Mac mini from 2018, any Mac Studio |
| Android | Android 10 or later |
| Optional | [Homebrew](https://brew.sh) and `brew install scrcpy`, to see the phone's screen and camera on the Mac |

**Mac.** The app isn't notarized by Apple, so macOS blocks it the first time. Open it once, then go to System Settings → Privacy & Security and click **Open Anyway** next to NotchLink. NotchLink adds itself to your login items; turn that off from its menu.

**Intel Macs and macOS 14.** Supported, but not yet tested on real hardware. If something fails, [open an issue](https://github.com/Rubik3x3/notchlink/issues) with your Mac model and macOS version.

**Android.** The phone asks for permission to install apps from your browser or file manager. That is normal for apps downloaded outside Google Play.

**Private mode** is on by default: only devices you paired can see or contact each other.

## What to turn on

NotchLink tells you what's missing. On the Mac, the menu bar icon shows a **Needs setup on this Mac** section with a shortcut to each setting. On Android, the first-run screens walk you through it, and the app marks what is still off with **Turn On**.

### On the Mac

| To… | Turn on | Where |
|---|---|---|
| Find the phone at all | Local Network | Asked on first launch. Later: System Settings → Privacy & Security → Local Network |
| Control the Mac from the phone | Screen Sharing | System Settings → General → Sharing → Screen Sharing |
| Play/pause, volume, lock from the phone | Accessibility | System Settings → Privacy & Security → Accessibility → NotchLink |
| Wake the Mac from the phone | Wake for network access | System Settings → Battery → Options |
| See the phone's screen and camera | scrcpy | `brew install scrcpy` |

The first time you control the Mac, the phone asks for your Mac user name and password, the same ones you log in with. They are stored encrypted on the phone with the Android Keystore.

### On the phone

| To… | Turn on | Where |
|---|---|---|
| Get transfer requests with the app closed | Notifications | In the app: In the background → Transfer notifications |
| Receive with the app closed | Unrestricted battery | In the app: In the background → Receive when app is closed. On Xiaomi, also **Autostart** |
| Notifications and calls on the Mac | Notification access | In the app: In your Mac’s notch → Notifications and calls |
| New photos on the Mac | Access to all photos | In the app: In your Mac’s notch → New photos and screenshots |
| See the phone's screen over Wi-Fi | `WRITE_SECURE_SETTINGS` permission | Once, from the Mac with the phone on USB (see below) |

**Screen over Wi-Fi.** NotchLink turns on Android's Wireless debugging only while your Mac is on the same network. That needs a permission Android only grants through `adb`, once:

```sh
adb shell 'pm grant ar.talarico.notchlink android.permission.WRITE_SECURE_SETTINGS; appops set --uid ar.talarico.notchlink RECEIVE_SENSITIVE_NOTIFICATIONS allow'
```

The second half of the command is for verification codes: Android 15 and later hide them from apps like NotchLink unless you allow it. Turn notification access off and on afterwards.

Then pair the Mac with the phone once: on the phone open Developer options → Wireless debugging → **Pair device with pairing code**, and on the Mac choose your phone in the menu bar → **Pair over Wi-Fi…** and type the code. Over USB none of this is needed.

## How to use it

| From the Mac | |
|---|---|
| Send files | Drop them on the notch (over a device to pick it), or Finder → Open With → NotchLink, or menu bar → Send Files… |
| Send the clipboard | Hover the notch → clipboard button next to the phone. Sends text, images or copied files |
| Open received files | Hover the notch: the shelf shows the latest files. Click to open, drag to move |
| Answer a message | Click **Reply…** in the notification and press Return |
| Find the phone | Hover the notch → bell button |
| Phone screen | Hover the notch → screen button. Camera: camera button → front or back. In the camera window, ⌘← and ⌘→ rotate the image |

| From the phone | |
|---|---|
| Send files | Share from any app → NotchLink, or open the app and tap your Mac |
| Send the clipboard | Quick Settings → *Send clipboard*, or Clipboard in the app |
| Control the Mac | Quick Settings → *Control Mac*, or Control in the app |
| Remote | Media, volume, lock and sleep buttons in the Mac section of the app |

Trackpad gestures while controlling the Mac:

| Gesture | Action |
|---|---|
| One finger | Move the pointer |
| Tap | Click |
| Double tap and drag | Drag |
| Two fingers | Scroll |
| Two-finger tap | Right-click |
| Pinch | Zoom in (up to 20×, follows the pointer) |
| Three fingers ← → | Switch Spaces |
| Three fingers ↑ | Mission Control |

The pointer moves to the next display when it crosses the edge of the current one.

## Security

- **Encrypted.** Every connection is HTTPS. Each device creates its own TLS certificate on first launch. On Android the private key lives in the Android Keystore and never leaves secure hardware.
- **Pinned identities.** The certificates are self-signed, so no authority vouches for them. Instead, each device announces the SHA-256 fingerprint of its certificate, and the connection is dropped if the certificate presented doesn't match. The sender's identity comes from that certificate, never from the request body.
- **Private by default.** With private mode on, only trusted devices can connect, and the multicast announcement carries no name, model or battery level.
- **Pairing by code.** The QR code carries the Mac's fingerprint and a random 128-bit key that only works once, while the code is on screen. The phone checks the fingerprint before sending anything.
- **Remote commands only from trusted devices.** Notifications, media keys, lock and sleep are ignored unless they come from a device you trusted.
- **Screen over Wi-Fi uses Android's Wireless debugging**, which is TLS-encrypted and only accepts computers paired with a code. NotchLink turns it on only while your Mac is around. The unencrypted `adb tcpip` mode is never used.
- **Notification history stays on the Mac**, in a file only your user can read, for 7 days. Turning the history off deletes it.
- **Someone watching?** While anyone is viewing the Mac through Screen Sharing, a red dot pulses in the notch.

Found a vulnerability? Please report it privately through [GitHub security advisories](https://github.com/Rubik3x3/notchlink/security/advisories/new) instead of opening a public issue.

## Troubleshooting

**The Mac shows the phone as "Not connected".**
Hover the notch and NotchLink looks for it again. If the phone's system closed the app, the Mac restarts it through `adb` without opening anything on the phone; that needs `adb` (installed with `scrcpy`) and the phone on USB or [paired over Wi-Fi](#on-the-phone). Without `adb`, Android checks every 15 minutes and restarts it. On Xiaomi, turn on **Autostart** in the app's settings so it comes back right away.

**The Mac says "Open NotchLink on your phone" but the phone is on.**
You see this until the two are paired. Check that both are on the same Wi-Fi (or that the Mac is on the phone's hotspot or USB tethering). If they were paired before, pair them again with a new code. Some routers block multicast between devices ("AP isolation" or "client isolation"); turn it off in the router.

**macOS never asked for Local Network access.**
Open System Settings → Privacy & Security → Local Network and turn NotchLink on. With an ad hoc signature every rebuild counts as a new app, so the switch can reset.

**"Port 53317 is in use" on the Mac, or "Can't receive files" on the phone.**
The official LocalSend app uses the same port. Quit it, then reopen NotchLink.

**Transfers don't arrive when the phone app is closed.**
Give NotchLink unrestricted battery and, on Xiaomi, Autostart. If you tapped **Turn off** in its notification, open the app once to turn it back on. Some vendors kill background apps aggressively; [dontkillmyapp.com](https://dontkillmyapp.com) has instructions per brand.

**The phone screen doesn't open over Wi-Fi.**
Plug in the cable once and run the `adb shell pm grant` command above, then pair over Wi-Fi from the menu bar. The phone must be unlocked the first time scrcpy connects.

**Logs.**

```sh
log stream --level debug --predicate 'subsystem == "ar.talarico.notchlink"'   # Mac
adb logcat | grep -i notchlink                                                  # Android
```

## Build from source

You need Xcode 16 or later (or its Command Line Tools) for the Mac app, and [Android Studio](https://developer.android.com/studio) for the JDK and SDK.

### Mac

```sh
git clone https://github.com/Rubik3x3/notchlink.git
cd notchlink
swift test
./build-app.sh install
```

The script builds in release mode, assembles `build/NotchLink.app` and copies it to `/Applications`. If you have an "Apple Development" certificate, it signs with it. Otherwise it signs ad hoc, and macOS will ask for Local Network access again after every rebuild.

### Android

```sh
cd android
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew testDebugUnitTest assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

Your release build is signed with your debug key. It is meant for your own phone, and it cannot update a copy signed with another key.

On Xiaomi phones (HyperOS / MIUI), turn on **Install via USB** in Developer options first.

## How it is built

| Folder | What's inside |
|---|---|
| `Sources/LocalSendKit` | The protocol in Swift: HTTPS server, client, multicast discovery and the device certificate. No UI, tested without a network. |
| `Sources/NotchLink` | The Mac app in SwiftUI: the notch island, the menu bar and the integrations with scrcpy and macOS. |
| `android/` | The Android app in Kotlin and Jetpack Compose, including the VNC client that controls the Mac. |
| `docs/` | Brand kit (logo, icons, banners), screenshots, and the clips above with the script that records them (`docs/media/recorder/record.sh`). |

The Mac app has no dependencies. The Android app uses Jetpack Compose and the decoder of [ZXing](https://github.com/zxing/zxing) to read the pairing code. The protocol, the HTTP server and the VNC client are written from scratch, without networking libraries.

The protocol is LocalSend v2 with a few optional extensions that LocalSend clients ignore. The device info also carries the phone's battery, the Mac's display layout and its Wi-Fi hardware address (for Wake-on-LAN). These endpoints are added under `/api/localsend/v2/`:

| Endpoint | What it does |
|---|---|
| `POST /pair` | Pairs with the one-time key from the QR code |
| `POST /notchlink` | Notifications, calls, replies and remote commands |
| `POST /photo` | The phone's latest photo |
| `GET /resume` | How much of a file arrived before the connection dropped |

## Contributing

Bug reports, translations and pull requests are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) before you start.

## License

Copyright © 2026 Franco Salvador Talarico.

NotchLink is free software: you can redistribute it and modify it under the terms of the [GNU Affero General Public License v3.0](LICENSE) or any later version. Anything built from it has to stay open under the same license.

NotchLink is not affiliated with LocalSend or Apple. scrcpy is a separate project under the Apache 2.0 license.
