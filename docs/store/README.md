# Google Play listing

Everything to copy into Play Console. The pictures are in this folder; `export.sh` makes them again after a design change.

| Field | File |
|---|---|
| App icon | `icon-512.png` |
| Feature graphic | `feature-graphic.png` |
| Phone screenshots, in this order | `phone-1.png` … `phone-5.png` |
| App bundle | `android/app/build/outputs/bundle/play/app-play.aab`, made with `./gradlew bundlePlay` |

## Texts

**App name** (30 characters at most)

> NotchLink: Android to Mac

**Short description** (80 at most)

> Send files, answer messages and control your Mac over your own Wi-Fi

**Full description** (4000 at most)

```text
NotchLink connects your Android phone to your Mac over your own network. Drag a file to the notch on your Mac and it lands on your phone. Get a message on your phone and answer it from your Mac.

It needs the free NotchLink app on your Mac: github.com/Rubik3x3/notchlink

FILES AND TEXT
• Send photos, videos, files and text in both directions, with progress, speed and time left
• Share to your Mac from any app
• If the connection drops, the transfer continues where it stopped
• Text goes straight to the other device's clipboard

MESSAGES AND CALLS ON YOUR MAC
• See your phone's notifications in the notch, and answer or dismiss them
• See who is calling and silence the phone
• Off until you turn it on

CONTROL YOUR MAC
• Use the phone as a trackpad for your Mac's screen
• Play, pause, volume, lock and sleep from the phone
• Wake a sleeping Mac

AND ALSO
• Scan documents with the phone and get a PDF on the Mac
• Make a lost phone ring from the Mac
• Quick Settings tiles to send the clipboard and control the Mac

PRIVATE
• No accounts, ads, analytics or servers
• Everything goes encrypted from one device to the other
• Only devices you pair can see your phone
• Open source under the AGPL-3.0 license

WHAT YOU NEED
• A Mac with macOS 14 or later, with or without a notch
• Both devices on the same Wi-Fi, the phone's hotspot or USB tethering

NotchLink uses the LocalSend protocol, so it can also exchange files with the LocalSend apps. It is not affiliated with LocalSend, Google or Apple. Mac is a trademark of Apple Inc.
```

**Category:** Tools. **Tags:** file transfer, productivity. **Website:** https://github.com/Rubik3x3/notchlink

**Privacy policy:** https://github.com/Rubik3x3/notchlink/blob/main/docs/PRIVACY.md (the repository has to be public)

**Contact e-mail:** Google shows it on the listing. Use one you don't mind being public.

## App content

| Question | Answer |
|---|---|
| Ads | No |
| App access | All features need a Mac with NotchLink. Give the reviewer the download link and the pairing steps from the README |
| Target age | 18 and over |
| Data safety | No data collected, no data shared. Everything goes encrypted between the user's own devices and the developer can't read it. Check it against Google's definitions when you fill in the form |
| Government, financial or health app | No |

**Foreground service, type "connected device".** Google asks for a description and a video.

> NotchLink keeps a connection with the user's own Mac over the local network, to receive files, show notifications and answer remote commands. A permanent notification shows that it is running and has a button to turn it off. If the service is interrupted, transfers in progress stop and the Mac can no longer find the phone.

The video has to show it inside the app, not in the system settings:

1. Open NotchLink on the phone and tap **Pair**.
2. Scan the code on the Mac, until both show each other.
3. Send a photo from the phone to the Mac.
4. Leave the app and send a file from the Mac to the phone, showing the notification.
5. Tap **Notifications and calls**, read the explanation, tap **Not now**, open it again and tap **Agree**.

## Permissions

| Permission | What it is for | When it is asked for |
|---|---|---|
| Notifications | Transfer requests with the app closed | When the user turns it on |
| Notification access | Showing notifications on the Mac | After an explanation with Agree and Not now |
| Camera | Scanning the pairing code and documents | The first time either is used |
| Network, Wi-Fi and multicast | Finding the Mac and talking to it | Not asked |
| Foreground service, start at boot | Staying reachable | Not asked |

The Play version leaves out `READ_MEDIA_IMAGES`, `USE_FULL_SCREEN_INTENT` and `WRITE_SECURE_SETTINGS`, which Play restricts or which need `adb`. The reasons are in `android/app/src/play/AndroidManifest.xml`. The GitHub version keeps them.

## Uploading it, step by step

1. In [Play Console](https://play.google.com/console), **Create app**: the name above, English (United States), App, Free.
2. **Grow users → Store presence → Main store listing**: copy the texts and upload the pictures.
3. **Policy and programs → App content**: fill in each form with the answers above.
4. **Test and release → Testing → Closed testing → Create release**. Accept Play App Signing and upload `app-play.aab`.
5. Add the testers' Google accounts and send them the link the console gives you.
6. After the 14 days, **Dashboard → Apply for production**.

The console renames its menus now and then. If one isn't there, search for it at the top.

## Before production

Personal accounts created after November 13, 2023 need a [closed test with at least 12 testers for 14 days in a row](https://support.google.com/googleplay/android-developer/answer/14151465) before the app can be published for everyone.

Each upload needs a higher `versionCode` in `android/app/build.gradle.kts`.
