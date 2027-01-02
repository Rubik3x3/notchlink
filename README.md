<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/brand/banner-dark.png">
  <img src="docs/brand/banner.png" alt="NotchLink: your Android, right in your Mac's notch" width="100%">
</picture>

<p align="center">
  <b>Drag a file to the notch and it's on your phone.<br>Get a message on your phone and answer it from the notch.</b>
</p>

<p align="center">
  Over your own Wi-Fi. Free and open source, with no accounts and no cloud.
</p>

<p align="center">
  <a href="https://github.com/Rubik3x3/notchlink/releases/latest/download/NotchLink.zip"><picture><source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/Download_for_Mac-F4F4F6?style=for-the-badge&logo=apple&logoColor=0B0B0F"><img alt="Download for Mac" src="https://img.shields.io/badge/Download_for_Mac-0B0B0F?style=for-the-badge&logo=apple&logoColor=white"></picture></a>
  &nbsp;
  <a href="https://github.com/Rubik3x3/notchlink/releases/latest/download/NotchLink.apk"><img alt="Download for Android" src="https://img.shields.io/badge/Download_for_Android-30D158?style=for-the-badge&logo=android&logoColor=white"></a>
</p>
<!-- Once the app is on Google Play, take this out of the comment:
<p align="center">
  <a href="https://play.google.com/store/apps/details?id=ar.talarico.notchlink"><img alt="Get it on Google Play" src="docs/store/google-play-badge.png" height="64"></a>
</p>
-->

<p align="center">
  <a href="#get-started">Get started</a> ·
  <a href="#what-you-can-do">What you can do</a> ·
  <a href="docs/GUIDE.md">User guide</a> ·
  <a href="docs/GUIDE.md#troubleshooting">Troubleshooting</a> ·
  <a href="#build-from-source">Build from source</a>
</p>

<p align="center">
  <img src="docs/media/send.webp" alt="Dragging a photo from a folder onto the phone in the notch, which shows the progress until it is sent" width="100%">
</p>

## Get started

1. **Install it on the Mac.** [Download NotchLink](https://github.com/Rubik3x3/notchlink/releases/latest/download/NotchLink.zip), open the zip, drag NotchLink to Applications and open it.
2. **Allow it, only this once.** macOS blocks apps that Apple hasn't reviewed. Go to **System Settings → Privacy & Security** and click **Open Anyway** next to NotchLink. A window guides you from there.
3. **Install it on the phone.** The same window shows a code to download the Android app. You can also [download it here](https://github.com/Rubik3x3/notchlink/releases/latest/download/NotchLink.apk).
4. **Pair them.** On the phone, tap **Pair** and point it at the code in the Mac's notch.

From then on they connect by themselves whenever they're on the same network. With [Tailscale](docs/GUIDE.md#away-from-home) on both, they also do it from different ones.

| | You need |
|---|---|
| **Mac** | macOS 14 or later, Apple silicon or Intel, with or without a notch |
| **Android** | Android 10 or later |
| **Optional** | [scrcpy](https://github.com/Genymobile/scrcpy) (`brew install scrcpy`), to see the phone's screen and camera on the Mac |

Intel Macs and macOS 14 are supported but not yet tested on real hardware. If something fails, [open an issue](https://github.com/Rubik3x3/notchlink/issues).

## What you can do

### Receive from the phone

Share from any Android app and accept in the notch. Then drag the file straight into whatever you're working on.

<p align="center">
  <img src="docs/media/receive.webp" alt="Accepting a photo from the phone in the notch and dragging it into a document" width="100%">
</p>

### Answer messages and silence calls

Phone notifications show up in the notch. Reply, dismiss or silence without touching the phone. Verification codes are copied, ready to paste.

<p align="center">
  <img src="docs/media/reply.webp" alt="Answering a message from the notch, then silencing a call" width="100%">
</p>

### Use it from the phone too

Send photos, files and the clipboard, scan a document or control the Mac from one screen.

<p align="center">
  <img src="docs/media/mockup.png" alt="The Android app connected to the Mac, whose notch shows the phone's battery" width="100%">
</p>

### And a Mac without a notch

NotchLink draws a small one at the top of the screen. At rest it shows the phone's battery, and during a transfer, the progress. It hides in full-screen apps.

<p align="center">
  <img src="docs/media/no-notch.png" alt="The drawn notch showing the phone's battery, and below, a transfer at 62%" width="100%">
</p>

### Also

| Feature | What it does |
|---|---|
| **Phone screen and camera** | Use the phone in a Mac window with mouse and keyboard, or open its camera |
| **Control the Mac** | The phone becomes a trackpad, or a remote for music, volume, lock and sleep |
| **Shared clipboard** | Send text, links and images to the other device's clipboard |
| **Document scanner** | Photograph the pages and get a clean PDF on the Mac |
| **Voice notes** | Record several on the phone and send them to a folder on the Mac together |
| **Transfers that resume** | If the connection drops, the file continues where it stopped |
| **Find the phone** | Make it ring from the notch, even on silent |
| **Notification history** | The last 7 days, kept only on your Mac |
| **Timer** | Counts down in the notch and, when it's over, rings on the Mac and the phone |
| **Seven languages** | English, Spanish, Portuguese, French, German, Japanese and Chinese |

Some of these need a permission or a setting. The [user guide](docs/GUIDE.md) explains every feature and [what to turn on](docs/GUIDE.md#what-to-turn-on).

## Privacy

- **Nothing leaves your network.** The devices talk directly to each other. There are no servers, analytics or ads.
- **Everything is encrypted,** and each device checks the other's certificate before sending anything.
- **Only paired devices** can see or contact each other. That is the default, and pairing uses a code that works once.

The details, and how to report a vulnerability, are in [SECURITY.md](SECURITY.md). What data the apps use is in the [privacy policy](docs/PRIVACY.md).

## How it works

NotchLink is two native apps: SwiftUI on the Mac, with no dependencies, and Kotlin with Jetpack Compose on Android. They talk over HTTPS with the [LocalSend](https://localsend.org) v2 protocol, so both can also exchange files with the LocalSend apps. The protocol, the HTTP server and the VNC client that controls the Mac are written from scratch.

[ARCHITECTURE.md](docs/ARCHITECTURE.md) explains how the parts fit together, and [CODE_MAP.md](docs/CODE_MAP.md) says which files to touch for each kind of change.

## Build from source

**Mac.** You need Xcode 16 or later, or its Command Line Tools.

```sh
git clone https://github.com/Rubik3x3/notchlink.git
cd notchlink
swift test
./build-app.sh install      # builds NotchLink.app and copies it to /Applications
```

With an "Apple Development" certificate, the script signs with it. Otherwise it signs ad hoc, and macOS asks for Local Network access again after every rebuild.

**Android.** You need [Android Studio](https://developer.android.com/studio), for the JDK and the SDK.

```sh
cd android
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew testDebugUnitTest assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

Your build is signed with your debug key, so it can't update a copy signed with another key: uninstall that one first. On Xiaomi phones, turn on **Install via USB** in Developer options.

## Contributing

Bug reports, translations and pull requests are welcome. Start with [CONTRIBUTING.md](CONTRIBUTING.md); [TASKS.md](docs/TASKS.md) has small tasks ready to pick up. If NotchLink is useful to you, a star helps other people find it.

## License

Copyright © 2026 Franco Salvador Talarico. NotchLink is free software under the [GNU Affero General Public License v3.0](LICENSE) or any later version: if you distribute something built from it, or offer it over a network, you have to publish its source under the same license and credit NotchLink as [NOTICE](NOTICE) says.

NotchLink is not affiliated with LocalSend, Google or Apple. scrcpy is a separate project under the Apache 2.0 license.
