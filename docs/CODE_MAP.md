# Code map

The most common changes, taken from the history. Names without a folder are in `Sources/NotchLink/` if they end in `.swift`
and in `android/app/src/main/java/ar/talarico/notchlink/` if they end in `.kt`.

The tests are always these:

```sh
swift test                                              # Mac, from the root
cd android && ./gradlew testDebugUnitTest lintDebug     # Android, with JAVA_HOME set
```

If a section no longer matches the code, fix it before going on.

- [Add a card to the notch](#add-a-card-to-the-notch)
- [Add a command between the devices](#add-a-command-between-the-devices)
- [Add a field to the protocol](#add-a-field-to-the-protocol)
- [Change how a transfer resumes](#change-how-a-transfer-resumes)
- [Change notifications, calls or codes](#change-notifications-calls-or-codes)
- [Add a keyboard shortcut](#add-a-keyboard-shortcut)
- [Change or translate a text](#change-or-translate-a-text)
- [Add a Mac permission or setting](#add-a-mac-permission-or-setting)
- [Add an Android permission](#add-an-android-permission)
- [Change how it stays alive in the background](#change-how-it-stays-alive-in-the-background)
- [Change the phone's screen or camera on the Mac](#change-the-phones-screen-or-camera-on-the-mac)
- [Change how the phone controls the Mac](#change-how-the-phone-controls-the-mac)
- [Change the icon or the brand](#change-the-icon-or-the-brand)
- [Publish a version for the Mac](#publish-a-version-for-the-mac)

## Add a card to the notch

**Files:** `AppModel.swift` (`Island`, `kind` and `show`), `IslandView.swift`, `PhoneCards.swift` or a file of its own,
`Resources/*.lproj/Localizable.strings`, `Tests/NotchLinkTests/IslandTests.swift`.

**Know first:**
- The notch shows one state at a time. `show` changes it.
- `kind` identifies the type of state. If two states share it, the change isn't animated.
- The view sets the size. The window is fixed and transparent (`IslandPanel.swift`).
- Macs without a notch get a drawn one (`NotchGeometry.drawn`), which shows the battery or the progress in the middle (`middle`
  and `resting` in `IslandView.swift`). It doesn't appear in full screen.

**Steps:**
1. Add the case to `Island` and `kind`.
2. Set in `show` how many seconds it stays. Without that, it doesn't close by itself.
3. Draw it in the `switch` of `IslandView`, with the pieces in `IslandComponents.swift`.
4. Add the texts in every language.

**Before committing:** `swift test`. Try it with the mouse over it, on a Mac with a notch and on a display without one.

**Risk:** MEDIUM. A card that doesn't close hides the next ones.
**Example commits:** `e735b00`, `00b48bd`.

## Add a command between the devices

**Files, Mac to phone:** `AppModel.swift` (see how `scan` is sent), `NotchLinkService.kt` (`command`).
**Files, phone to Mac:** `HomeScreen.kt` (`MacSection`), `RemoteControl.swift` (`run`).
**In both cases:** the comment in `Sources/LocalSendKit/NotchLinkMessages.swift` and the table in
[ARCHITECTURE.md](ARCHITECTURE.md).

**Steps:**
1. Choose a short lowercase name. It is the same text in both apps.
2. Add the receiving side first.
3. Add the button on the sending side, with its text translated.
4. Think of what the user sees if the other device has an older version that doesn't know it.

**Before committing:** the tests of both sides and a try on real devices.

**Risk:** MEDIUM. HIGH if the command deletes something or shows private data.
**Example commits:** `2375932` makes the phone ring, `f7b1493` adds the scanner.

## Add a field to the protocol

**Files:** `Sources/LocalSendKit/Models.swift` or `NotchLinkMessages.swift`, `Protocol.kt` or `NotificationForwarder.kt`,
`Tests/LocalSendKitTests/MessageTests.swift`.

**Steps:**
1. In Swift, add it as optional.
2. In Kotlin, read it with a default value and don't send it empty.
3. Add a test that reads a message without the field.

**Before committing:** the tests of both sides. If you touched `DeviceInfo` or `FileInfo`, try it with LocalSend too.

**Risk:** HIGH. A required field cuts the connection with older versions.

## Change how a transfer resumes

**Files:** `Sources/LocalSendKit/Server.swift` and `Client.swift`, `Server.kt`, `Client.kt`, `PendingSend.kt`,
`NotchLinkState.kt`, `Tests/LocalSendKitTests/ServerTests.swift`.

**Know first:**
- The section "When the connection drops" in [ARCHITECTURE.md](ARCHITECTURE.md).
- A dropped connection can look alive for a while. That is why `/resume` takes the file away from the previous one.
- LocalSend doesn't know `/resume`. With those apps, a drop ends the transfer.

**Steps:**
1. Write the case in `ServerTests.swift`, which simulates the drop without a network.
2. Change both sides if what they agreed on changes.
3. Try turning Wi-Fi off in the middle of a large file, in both directions.
4. For sends from the phone, also try closing the app halfway.

**Risk:** HIGH. A mistake here loses files or leaves them incomplete.
**Example commit:** `5a74d97`.

## Change notifications, calls or codes

**Files:** `NotificationForwarder.kt`, `PhoneEventsTest.kt` in `android/app/src/test/`, `NotificationQueue.swift`,
`NotificationHistory.swift`, `PhoneCards.swift`.

**Know first:**
- The phone decides what is sent. The Mac decides how it is shown.
- `verificationCode` looks for the code in the text. `isIncomingCall` recognizes a call.
- Notifications with a code aren't saved in the history.

**Steps:**
1. For a code that isn't detected, add to the test an invented text of the same shape.
2. Change the function and run the tests.
3. Try it with a real notification.

**Risk:** MEDIUM. This is private data. Don't write it to the log or to a new file.

## Add a keyboard shortcut

**Files:** `Shortcuts.swift` (`ShortcutAction` and `initial`), `AppModel.swift` (`perform`), `SettingsView.swift`
(`ShortcutRow`), `Resources/*.lproj/Localizable.strings`.

**Steps:**
1. Add the case to `ShortcutAction`. The compiler points out the other places.
2. Handle it in `perform` and name it in `ShortcutRow`.
3. If it comes with a default combination, it goes in `initial`.

**Don't change** the name of an existing case. That is how it is saved on the user's Mac.

**Risk:** LOW.
**Example commit:** `f7b1493`.

## Change or translate a text

**Files:** on the Mac, `Resources/<language>.lproj/Localizable.strings`. On Android,
`android/app/src/main/res/values*/strings.xml`.

**Know first:** on the Mac, the key is the English text. If it changes in the code, the key changes in every language.

**Steps:**
1. Find the English text with `grep -rn "text" Resources Sources android/app/src/main/res`.
2. Change it in every language and keep the placeholders, such as `%@`, `%lld` or `%1$s`.
3. Keep it short. Almost everything is read in the notch or in a row.

4. If it names a macOS setting, use the name macOS gives it in that language.

**Before committing:** `swift test` and Android lint. Both fail if a language lacks a text or a placeholder.

**Risk:** LOW.

## Add a Mac permission or setting

**Files:** `SetupView.swift` (`mac`), `SystemStatus.swift` (`Setup`), `Resources/*.lproj/Localizable.strings`, the table "What to
turn on" in [GUIDE.md](GUIDE.md).

**Know first:**
- The setup window opens by itself until it is closed once or a phone is paired (`AppDelegate`). To see it again:
  `defaults delete ar.talarico.notchlink setupDone` and forget the trusted devices.
- macOS doesn't tell an app whether it has Local Network access. `Discovery.swift` finds out when an announcement can't go out.

**Steps:**
1. Add how to check it to `Setup` and `SystemStatus.setup`.
2. Add its row to `mac`, with a sentence on what it is for. If NotchLink works without it, it goes under Optional.
3. The app has to keep working if the user says no.

**Risk:** LOW.

## Add an Android permission

**Files:** `android/app/src/main/AndroidManifest.xml`, `Setup.kt`, every `strings.xml`, the table "What to turn on" in
[GUIDE.md](GUIDE.md).

**Steps:**
1. Declare it in the manifest.
2. Add its state to `Setup` and to `Setup.refresh`.
3. Add the row where it belongs, with a sentence on what it is for.
4. The app has to keep working if the user says no.
5. Check whether Google Play allows it. If not, take it out in `android/app/src/play/AndroidManifest.xml` and hide its row with
   `Context.declares` (`Setup.kt`). Explain what it is for in `docs/store/README.md` and `docs/PRIVACY.md`.

**Risk:** MEDIUM. Each vendor shows these settings its own way.

## Change how it stays alive in the background

**Files:** `KeepAlive.kt`, `BootReceiver.kt`, `NotchLinkService.kt`, `PhoneTools.swift` (`wake`).

**Know first:** Android can close the service. `KeepAlive` checks it every 15 minutes and `BootReceiver` opens it at startup.
The Mac can also wake it with `adb`. Some vendors add an autostart permission of their own (`Autostart`).

**Steps:**
1. Change one thing at a time.
2. Try restarting the phone, swiping the app away from recents and force stopping it.
3. Leave it alone with the screen off for a good while and send it a file.

**Risk:** HIGH. It fails differently on each brand and version, and no test covers it.
**Example commits:** `2375932`, `d22dbcd`.

## Change the phone's screen or camera on the Mac

**Files:** `PhoneTools.swift` (`open`), `WirelessAdb.kt`.

**Steps:**
1. Try the new `scrcpy` option in the terminal first.
2. Add it in `open`.
3. Try it over USB and Wi-Fi. The way to find the phone is different.

**Risk:** MEDIUM. It depends on the installed version of `scrcpy`.

## Change how the phone controls the Mac

**Files:** `MacScreenActivity.kt` for the gestures and the keyboard, `Vnc.kt` for the connection and the image, `VncTest.kt`.

**Steps:**
1. If how the image is read changes, write the case in `VncTest.kt`.
2. Make the change.
3. Try it with the Mac's screen locked and with two displays.

**Risk:** MEDIUM.

## Change the icon or the brand

**Files:** the SVGs in `docs/brand/`. The PNGs and the Mac icon are generated.

**Steps:** read [brand/README.md](brand/README.md), edit the SVG and run `docs/brand/export.sh`, which needs `librsvg`. The
Android icon is separate, in `android/app/src/main/res/drawable/`.

**Risk:** LOW.

## Publish a version for the Mac

**Files:** `build-app.sh`, `Resources/Info.plist`.

**Steps:**
1. Raise `CFBundleShortVersionString` and `CFBundleVersion` in `Info.plist`.
2. Run `./build-app.sh release`. It builds for both processors and leaves `build/NotchLink.zip`.
3. Download it with a browser in a new user account, so macOS treats it like any download, and go through the setup window.
4. Upload it to the GitHub release as `NotchLink.zip`. The README links to that name. Don't add an APK: the Android app is only on
   Google Play.

**Risk:** MEDIUM. A mistake here stops new users from installing it.
