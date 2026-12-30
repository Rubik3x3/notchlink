# Working on the code

Guide to working on the NotchLink code. To learn what the app does and how to install it, read [README.md](../README.md)
and [GUIDE.md](GUIDE.md).
The rules for contributing are in [CONTRIBUTING.md](../CONTRIBUTING.md).

## What it is

NotchLink connects an Android phone to a Mac and shows what is going on in the notch. It is two apps that talk over the local
network. They exchange files with the LocalSend v2 protocol and add messages of their own, such as notifications, calls and
commands. There is no server on the internet.

| Folder | What's inside |
| --- | --- |
| `Sources/LocalSendKit/` | The protocol on the Mac side. No UI |
| `Sources/NotchLink/` | The Mac app, in SwiftUI |
| `Resources/` | Translations, `Info.plist` and icon |
| `Tests/` | Mac tests |
| `android/app/src/main/java/ar/talarico/notchlink/` | The Android app, in Kotlin and Compose |
| `android/app/src/play/` | What the Google Play build leaves out |
| `android/app/src/test/` | Android tests |
| `docs/` | This documentation, the brand and the pictures. Index in `docs/README.md` |

## Commands

```sh
swift build
swift test
./build-app.sh                 # creates build/NotchLink.app
./build-app.sh install         # also copies it to /Applications
./build-app.sh release         # creates build/NotchLink.zip, to share

cd android
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew testDebugUnitTest lintDebug
./gradlew installDebug         # with a phone connected
```

Only one app can use port 53317. Quit the installed NotchLink and LocalSend before opening your own build.

## Where to look

`docs/CODE_MAP.md` has the files, steps and risk of each kind of change.

| To change | Mac | Android |
| --- | --- | --- |
| The overall state | `AppModel.swift` | `NotchLinkState.kt`, object `NotchLink` |
| What the notch shows | `IslandView.swift` and its cards | — |
| The main screen | — | `HomeScreen.kt` |
| Receiving files | `Server.swift` | `Server.kt` |
| Sending files | `Client.swift` | `Client.kt` |
| Message fields | `Models.swift`, `NotchLinkMessages.swift` | `Protocol.kt` |
| Finding the other device, also over a VPN | `Discovery.swift`, `Peer.everywhere` | `Discovery.kt`, `Peer.everywhere` |
| The first launch and the permissions | `SetupView.swift` | `Onboarding.kt`, `Setup.kt` |
| Pairing | `PairingView.swift` | `PairActivity.kt`, `PairLink.kt` |
| Notifications and calls | `NotificationQueue.swift`, `PhoneCards.swift` | `NotificationForwarder.kt` |
| Remote commands | `RemoteControl.swift` | `command` in `NotchLinkService.kt` |
| Staying alive in the background | `PhoneTools.wake` | `KeepAlive.kt`, `BootReceiver.kt` |

## Rules

- Code, comments, commits and documentation are in English.
- Each file starts with two or three lines on what it is for and who uses it.
- No new dependencies. Both apps use what each platform provides.
- A new field in a message is always optional. The other device may run an older version or LocalSend.
- If a message changes, both apps change in the same commit.
- A device's identity is the fingerprint of its certificate, never its name or what the JSON says.
- All visible text goes in the translation files, in every language.
- Logic with edge cases gets a test that needs no network and no device.

## Don't touch

- Port 53317, the group 224.0.0.167 and LocalSend's endpoints. If they change, the app stops talking to LocalSend.
- The certificate check, in `Client.swift`, `Client.kt` and both servers. It keeps another device from posing as yours.
- The identifier `ar.talarico.notchlink`. If it changes, the systems treat it as another app and the permissions are lost.
- The Mac's certificate, in Application Support, and the phone's key, in the Android Keystore. Deleting them means pairing again.

## Before committing

1. Run the tests of the side you changed. Both, if the protocol changed.
2. Try it on real devices if you changed a transfer, pairing, the background or the notch. The tests don't cover that.
3. A code change that affects something described in `docs/` updates that section in the same commit.

Write the message in the imperative, short, and explain the reason if it isn't obvious.

## When the docs fall short

- Look in `docs/CODE_MAP.md` first.
- If the code and the documentation disagree, the code is right. Fix the documentation.
- Do one task at a time. `docs/TASKS.md` has some ready to start.
