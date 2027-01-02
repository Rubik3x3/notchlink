# User guide

Everything NotchLink does, what each feature needs and what to do when something fails. To install it, start with the
[README](../README.md#get-started).

- [Every feature](#every-feature)
- [What to turn on](#what-to-turn-on)
- [How to use it](#how-to-use-it)
- [Troubleshooting](#troubleshooting)

## Every feature

### Transfers

- Files in both directions, and whole folders from the Mac, with progress, speed and time left. If the connection drops or Android closes the app while sending, the transfer continues where it stopped.
- Cancelling deletes the file that was halfway. If others had already arrived, the notch asks whether to keep or delete them.
- Every incoming transfer asks first. Choose **Always** to trust a device and skip the question next time.
- On the Mac, drop files on the notch, use **Open With → NotchLink** in Finder, or pick files from the menu bar. Received files land in Downloads and stay on a shelf in the notch, with thumbnails you can drag into any app. Right-click one to copy it, copy its text, save it or send it with AirDrop.
- On Android, share from any app (Photos, Files, Chrome…) or use the app itself. Transfers arrive even with the app closed, as a notification with **Accept** and **Decline**.
- Text goes straight to the other device's clipboard. On the Mac, a received link opens with one click.

### Phone and Mac together

- **Notifications you can answer.** Phone notifications appear in the notch, one after another. Reply to messages from there, or dismiss them on both devices. If the Mac isn't reachable, they wait up to five minutes. Verification codes are copied to the Mac clipboard, ready to paste.
- **Calls.** See who is calling and silence the phone without touching it. The ringer goes back to how it was when the call ends.
- **Latest photo.** Take a photo or a screenshot on the phone and it shows up in the notch: drag it into any app, copy it, or copy the text in it. Off until you turn it on. [Only when you build it](#only-when-you-build-it).
- **Scan a document.** Photograph the pages with the phone and get a PDF on the Mac, with each sheet cropped, straightened and cleaned up. Start it from the phone or from the camera button in the notch. The PDF is made on the Mac.
- **Voice notes.** On the phone, open **Voice notes** and record as many as you need: hold the button and let go, or tap it to record hands-free and tap again to finish. Slide left while holding to throw one away. Listen to them, delete the bad ones and send the rest together: they arrive in Downloads, in one folder, as numbered .m4a files without the noise filters of a call. They stay on the phone until the Mac has them.
- **Notification history.** What the phone received in the last 7 days, in the notch's clock button. Verification codes are never saved, and you can turn it off in the settings.
- **Timer.** The timer button next to the history. Pick 5, 10 or 30 minutes or an hour, or type a time (`45`, `1:30`, `2h15`). What is left shows on the right of the notch. When it's over the Mac plays a sound and the phone rings, even on silent, until you stop it on either one. The Mac doesn't go to sleep while it counts. It doesn't survive quitting NotchLink.
- **Keyboard shortcuts.** Open the notch (⌃⌥N), send the clipboard (⌃⌥V) or open the history (⌃⌥H) from any app. Change them, or add one to scan or to find the phone, in the menu bar → **Settings…**
- **Battery.** The phone's battery level is shown in the notch, with a warning below 20% and a sign when you plug it in.
- **Phone screen and camera on the Mac.** One click opens the phone's screen in a window you can use with mouse and keyboard, or its front or back camera as a webcam-style window. Works over USB or Wi-Fi, using [scrcpy](https://github.com/Genymobile/scrcpy).
- **Control the Mac from the phone.** The phone becomes a trackpad for macOS Screen Sharing: move between displays, scroll, right-click, switch Spaces and type. If the Mac is asleep, the phone wakes it up with Wake-on-LAN.
- **Remote.** Play/pause, next, previous, volume, mute, lock and sleep, without opening the screen.
- **Find the phone.** One click in the notch makes it ring at full volume, even on silent, until you tap **Stop** on either one.
- **Quick Settings tiles.** *Send clipboard* and *Control Mac*, one tap from anywhere on Android.

## What to turn on

Both apps ask for what they need the first time you open them. To change it later, choose **Set Up This Mac…** in the Mac's menu bar icon. On Android, the app marks what is still off with **Turn On**.

### On the Mac

| To… | Turn on | Where |
|---|---|---|
| Use NotchLink at all | Local Network | macOS asks the first time. Later: System Settings → Privacy & Security → Local Network |
| Have it ready when you log in | Open at Login | On by default. Turn it off in the setup window or the menu bar icon |
| Control the Mac from the phone | Screen Sharing | System Settings → General → Sharing → Screen Sharing |
| Play/pause, volume, lock from the phone | Accessibility | System Settings → Privacy & Security → Accessibility → NotchLink |
| Wake the Mac from the phone | Wake for network access | System Settings → Battery → Options |
| See the phone's screen and camera | scrcpy | `brew install scrcpy` |
| Reach the phone from another network | Tailscale | See [Away from home](#away-from-home) |

NotchLink shows the phone's notifications in the notch, not in Notification Center, so it doesn't ask for macOS's notification permission. You choose what to show on the phone.

The first time you control the Mac, the phone asks for your Mac user name and password, the same ones you log in with. They are stored encrypted on the phone with the Android Keystore.

### On the phone

| To… | Turn on | Where |
|---|---|---|
| Get transfer requests with the app closed | Notifications | In the app: In the background → Transfer notifications |
| Receive with the app closed | Unrestricted battery | In the app: In the background → Receive when app is closed. On Xiaomi, also **Autostart** |
| Notifications and calls on the Mac | Notification access | In the app: In your Mac’s notch → Notifications and calls |
| New photos on the Mac | Access to all photos | In the app: In your Mac’s notch → New photos and screenshots. [Only when you build it](#only-when-you-build-it) |
| See the phone's screen over Wi-Fi | `WRITE_SECURE_SETTINGS` permission | Once, from the Mac with the phone on USB (see below). [Only when you build it](#only-when-you-build-it) |
| Reach the Mac from another network | Tailscale | In the app: Settings → Away from home. See [Away from home](#away-from-home) |

**Screen over Wi-Fi.** NotchLink turns on Android's Wireless debugging only while your Mac is on the same network. That needs a permission Android only grants through `adb`, once:

```sh
adb shell 'pm grant ar.talarico.notchlink android.permission.WRITE_SECURE_SETTINGS; appops set --uid ar.talarico.notchlink RECEIVE_SENSITIVE_NOTIFICATIONS allow'
```

The second half of the command is for verification codes: Android 15 and later hide them from apps like NotchLink unless you allow it. Turn notification access off and on afterwards.

Then pair the Mac with the phone once: on the phone open Developer options → Wireless debugging → **Pair device with pairing code**, and on the Mac choose your phone in the menu bar → **Pair over Wi-Fi…** and type the code. Over USB none of this is needed.

### Only when you build it

The Android app is on Google Play, which doesn't allow every permission. The latest photo and turning on the screen over Wi-Fi by itself are only in an app you [build yourself](../README.md#build-from-source). With the Google Play one, turn on Wireless debugging by hand to see the screen over Wi-Fi, or use USB.

### Away from home

With [Tailscale](https://tailscale.com), a VPN with a free plan, the phone and the Mac find each other from any network: the phone on mobile data, or each one on a different Wi-Fi.

1. Install Tailscale on the [Mac](https://tailscale.com/download/mac) and on the [phone](https://tailscale.com/download/android), sign in to both with the same account and turn it on.
2. Pair the phone and the Mac, if they aren't yet. The code in the notch also works from another network.
3. If they were already paired, leave them on the same network for a minute, with NotchLink open on both. They tell each other their VPN address by themselves.

There is nothing to type in NotchLink. When the phone is connected this way, the notch shows **VPN** next to its battery. Back on the same network, they use the direct connection again.

To keep it working:

- **On the phone,** open Android's Settings, search for *VPN* and turn on **Always-on VPN** for Tailscale. Otherwise the phone can turn it off, and other VPN apps replace it. Set Tailscale's battery use to **Unrestricted** too and, on Xiaomi, turn on its **Autostart**: there, swiping it away from recents also turns the VPN off.
- **On the Mac,** let Tailscale open at login and keep the Mac awake. Wake-on-LAN doesn't cross a VPN, so the phone can't wake it from another network.

Everything works except the phone's screen and camera on the Mac, which need the same Wi-Fi or a USB cable. It uses mobile data, so mind large files.

Only Tailscale has been tested. Other VPNs should work if they give each device a private address the other one can reach, as WireGuard can. VPNs made to hide your location usually can't do that.

If your Tailscale network has access rules, allow TCP port 53317 between the two devices, and 5900 to the Mac to control its screen.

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

## Troubleshooting

### The Mac shows the phone as "Not connected"

Hover the notch and NotchLink looks for it again. If the phone's system closed the app, the Mac restarts it through `adb` without opening anything on the phone; that needs `adb` (installed with `scrcpy`) and the phone on USB or [paired over Wi-Fi](#on-the-phone). Without `adb`, Android checks every 15 minutes and restarts it. On Xiaomi, turn on **Autostart** in the app's settings so it comes back right away.

### They don't connect from different networks

Check that Tailscale is on and shows both devices as connected, on the phone and on the Mac. Then put them on the same network for a minute with NotchLink open, or pair them again: that is when they learn each other's VPN address. See [Away from home](#away-from-home).

### The Mac says "Open NotchLink on your phone" but the phone is on

You see this until the two are paired. Check that both are on the same Wi-Fi (or that the Mac is on the phone's hotspot or USB tethering). If they were paired before, pair them again with a new code. Some routers block multicast between devices ("AP isolation" or "client isolation"); turn it off in the router.

### "Move NotchLink to Applications"

You opened it from Downloads. Drag it to the Applications folder and open it from there.

### macOS never asked for Local Network access

Open System Settings → Privacy & Security → Local Network and turn NotchLink on. With an ad hoc signature every rebuild counts as a new app, so the switch can reset.

### "Port 53317 is in use" on the Mac, or "Can't receive files" on the phone

The official LocalSend app uses the same port. Quit it, then reopen NotchLink.

### Transfers don't arrive when the phone app is closed

Give NotchLink unrestricted battery and, on Xiaomi, Autostart. If you tapped **Turn off** in its notification, open the app once to turn it back on. Some vendors kill background apps aggressively; [dontkillmyapp.com](https://dontkillmyapp.com) has instructions per brand.

### The phone screen doesn't open over Wi-Fi

Plug in the cable once and run the `adb shell pm grant` command above, then pair over Wi-Fi from the menu bar. The phone must be unlocked the first time scrcpy connects.

### Get the logs

```sh
log stream --level debug --predicate 'subsystem == "ar.talarico.notchlink"'   # Mac
adb logcat | grep -i notchlink                                                  # Android
```
