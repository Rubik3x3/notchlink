# Google Play listing

Everything to copy into Play Console. The pictures are in this folder; `export.sh` makes them again after a design change.

## What is ready and what is missing

- [x] Texts, icon, feature graphic and screenshots
- [x] Play build, without the permissions Google restricts
- [x] Privacy policy, linked from the app
- [x] Answers for the forms
- [x] Privacy policy page online at ux.ar
- [x] Repository public, so the Mac download opens without an account
- [ ] Contact e-mail for the listing
- [x] [Video of the foreground service](#foreground-service), uploaded to YouTube as unlisted
- [ ] Decide [which key signs the app](#the-signing-key) before the first upload
- [ ] [12 testers for 14 days](#before-production), if the account needs it

## Pictures and build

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

**What's new** (500 at most)

> First release. Send files both ways, answer messages from your Mac's notch and control your Mac from the phone.

For 1.1:

> The About section now shows the version, the author and the license, with links to rate the app and to contribute.

**Alt text of the screenshots** (140 at most each)

| Picture | Alt text |
|---|---|
| `phone-1.png` | The notch of a Mac with the connected phone and its latest files, and the app on the phone |
| `phone-2.png` | The app receiving a file from a Mac at 61%, with buttons to send photos, files and the clipboard |
| `phone-3.png` | A message with a reply field in the notch of a Mac, and below, an incoming call with a Silence button |
| `phone-4.png` | The app asking whether to accept, always accept or decline a file from a Mac |
| `phone-5.png` | A Mac without a notch showing a transfer at 62% and the connected phone in a drawn one |

**Category:** Tools. **Tags:** file transfer, productivity. **Website:** https://github.com/Rubik3x3/notchlink

**Privacy policy:** https://ux.ar/apps/privacy/notchlink/ (made from `docs/PRIVACY.md`; if one changes, update the other)

**Contact e-mail:** Google shows it on the listing. Use one you don't mind being public.

## App content

| Question | Answer |
|---|---|
| Privacy policy | The link above |
| Ads | No |
| Advertising ID | No |
| App access | Some features are restricted: they need a Mac. Paste the [instructions for the reviewer](#instructions-for-the-reviewer) |
| Target age | 18 and over |
| Content rating | Category: utility, productivity, communication or other. No to everything about violence, sex, language, drugs and gambling. No public content or chat with strangers, no location, no purchases |
| Data safety | No data collected, no data shared. Google counts what leaves the phone as collected, except when it is end-to-end encrypted and only the sender and the recipient can read it. That is our case: it goes straight from one device to the other. [Google's definitions](https://support.google.com/googleplay/android-developer/answer/10787469) don't mention this exact use, so read them again when you fill in the form |
| Government, financial or health app | No |

### Instructions for the reviewer

```text
No account needed. The app pairs with the user's own Mac by QR code.
1. On a Mac (macOS 14+), open https://github.com/Rubik3x3/notchlink/releases/latest/download/NotchLink.zip and move the app to Applications. If blocked: System Settings > Privacy & Security > Open Anyway. Allow Local Network.
2. Use the same Wi-Fi on both.
3. Mac menu bar: NotchLink icon > Pair a Phone. On Android: Pair, scan the code.
4. Drag a file to the top center of the Mac screen.
Demo: https://youtu.be/H5kaUjnEIHs
```

### Foreground service

The type is "connected device". Google asks for what it does, what happens if it is interrupted, and a video.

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
| Microphone | Recording voice notes for the Mac | The first time one is recorded |
| Network, Wi-Fi and multicast | Finding the Mac and talking to it | Not asked |
| Foreground service, start at boot | Staying reachable | Not asked |

The Play version leaves out `READ_MEDIA_IMAGES`, `USE_FULL_SCREEN_INTENT` and `WRITE_SECURE_SETTINGS`, which Play restricts or which need `adb`. The reasons are in `android/app/src/play/AndroidManifest.xml`. The GitHub version keeps them.

## The signing key

Google signs what Play installs, and by default it makes a new key for that. The APK on GitHub is signed with ours, so someone who
installed that one would have to uninstall it to move to the Play version. To avoid it, choose to use your own key in **Play App
Signing** when you create the first release, and give it the one that signs the GitHub APK. It can't be changed freely
afterwards.

That key and its password aren't in the repository. `android/key.properties`, which git ignores, says where they are. Keep a copy
of both somewhere else: without them there are no more updates for the GitHub version.

Both versions have the same `applicationId`, so a phone can only have one of them.

## Android developer verification

Since September 30, 2026, Android [checks who made an app](https://developer.android.com/developer-verification) in Brazil,
Indonesia, Singapore and Thailand, and the rest of the world follows from 2027. Google Play registers most of its apps by itself.
Check in Play Console that `ar.talarico.notchlink` is registered with the key of the GitHub APK too.

## Uploading it, step by step

1. In [Play Console](https://play.google.com/console), **Create app**: the name above, English (United States), App, Free.
2. **Grow users → Store presence → Main store listing**: copy the texts and upload the pictures.
3. **Policy and programs → App content**: fill in each form with the answers above.
4. **Test and release → Testing → Closed testing → Create release**. Choose [the signing key](#the-signing-key) and upload `app-play.aab`.
5. Add the testers' Google accounts and send them the link the console gives you.
6. After the 14 days, **Dashboard → Apply for production**.

The console renames its menus now and then. If one isn't there, search for it at the top.

## Before production

Personal accounts created after November 13, 2023 need a [closed test with at least 12 testers for 14 days in a row](https://support.google.com/googleplay/android-developer/answer/14151465) before the app can be published for everyone.

Each upload needs a higher `versionCode` in `android/app/build.gradle.kts`.
