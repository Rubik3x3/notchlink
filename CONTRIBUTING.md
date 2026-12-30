# Contributing to NotchLink

Thanks for helping. This file explains how to build the project, what a good change looks like and how to send it.

## Reporting bugs

Open an issue with:

- What you did, what you expected and what happened instead.
- Mac model and macOS version, phone model and Android version (and the vendor skin, such as HyperOS or One UI).
- How the devices were connected: same Wi-Fi, hotspot, USB tethering or a VPN.
- Logs, if you can get them (see [Get the logs](docs/GUIDE.md#get-the-logs) in the user guide).

Report security problems privately through [GitHub security advisories](https://github.com/Rubik3x3/notchlink/security/advisories/new), not in a public issue.

## Development setup

You need the tools in [Build from source](README.md#build-from-source): Xcode or its Command Line Tools for the Mac app, and Android Studio for the Android app.

```sh
# Mac: build, test, and run a debug build
swift build
swift test
./build-app.sh && open build/NotchLink.app

# Android: test and install a debug build
cd android
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew testDebugUnitTest lintDebug installDebug
```

Only one app can listen on port 53317 at a time. Quit the installed NotchLink and the official LocalSend app before running a build from source.

## Code guidelines

- **Small changes.** Fix one thing per pull request. Search for every caller of the code you touch before changing it.
- **No new dependencies** unless they replace a lot of code. Both apps are built on the platform alone (SwiftUI, Network.framework, Jetpack Compose), and that is on purpose.
- **Comments explain why, not what.** Each file starts with two or three lines on what it is for and who uses it. Public functions say what they take, what they return and when to use them.
- **Tests for logic.** Parsing, protocol handling and anything with edge cases gets a unit test. `Tests/LocalSendKitTests` and `android/app/src/test` show the style: no network, no device.
- **Don't break the protocol.** The Mac and Android apps must keep working with each other and with the official LocalSend apps. JSON fields, endpoints and the private-mode announcement are shared. If you change one side, change the other in the same pull request.
- **Errors the user can act on.** A message should say what went wrong and what to do about it ("Port 53317 is in use. Quit LocalSend…"), not just report an error code.

## Translations

The source language is English. Translations live in:

- Mac: `Resources/<language>.lproj/Localizable.strings` and `InfoPlist.strings`
- Android: `android/app/src/main/res/values-<language>/strings.xml`

To add a language, copy the English file (`Resources/en.lproj`, `android/app/src/main/res/values/strings.xml`), translate the values and keep every key and placeholder (`%@`, `%lld`, `%1$s`, `%d`) as it is. Keep the wording short: most strings sit in the notch or in a list row.

## Pull requests

Every pull request needs a reason: say what problem it solves and who runs into it. Changes made only for the sake of opening a pull request, such as rewording comments or reformatting code that works, will be closed. For a new feature or a large change, open an issue first so we can agree on it before you put in the work.

1. Fork the repository and create a branch from `main`.
2. Make the change and run the tests and lint for the side you changed (both, if you touched the protocol).
3. Try it on real devices when the change affects transfers, discovery or the notch. Say in the pull request what you tested on.
4. Write commit messages in the imperative, with a short first line ("Fix progress stalling on large folders"). Explain the reason in the body if it isn't obvious.
5. Add screenshots or a short recording for UI changes.

By contributing you agree that your work is released under the [GNU Affero General Public License v3.0 or later](LICENSE).
