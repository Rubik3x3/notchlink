# Architecture

How the two apps connect. For which file to touch in each change, see [CODE_MAP.md](CODE_MAP.md).

## The parts

```mermaid
flowchart LR
    subgraph Mac
        VIEW["IslandView, the notch"] --> MODEL["AppModel"]
        MODEL --> KIT["LocalSendKit"]
        MODEL --> TOOLS["PhoneTools, with scrcpy and adb"]
    end
    subgraph Android
        HOME["HomeScreen"] --> STATE["NotchLink, in NotchLinkState.kt"]
        SERVICE["NotchLinkService"] --> STATE
        FWD["NotificationForwarder"] --> STATE
    end
    KIT <-->|"HTTPS, port 53317"| SERVICE
    STATE -->|"HTTPS"| KIT
```

Each app is a server and a client at once. To send something, it connects to the other one's server.

- **`AppModel`** holds all the Mac's state. `AppModel.Island` says what the notch shows.
- **`NotchLink`**, in `NotchLinkState.kt`, holds the phone's state.
- **`NotchLinkService`** keeps the phone's server running with the app closed. Android requires a permanent notification for that.

## How they find each other

Each device announces itself over multicast, a message everyone on the network receives, at `224.0.0.167:53317`. The other one
answers with `POST /register`. In private mode the announcement carries no name, model or battery.

Multicast doesn't cross a VPN. That is why each device also sends its VPN addresses (`vpn`) in the details it gives over HTTPS,
and the other one saves them. When a known device doesn't answer at its last address, it is called at those: `Peer.everywhere`,
used by `call` in `AppModel.swift` and `find` in `Client.kt`. An announcement on the local network brings them back to the
direct address.

## How they recognize each other

Each device creates its own certificate the first time. The SHA-256 fingerprint of that certificate is its identity.

1. The Mac shows a QR code with its addresses, its fingerprint and a one-time key (`PairLink`).
2. The phone connects, checks that the fingerprint matches the code and sends the key to `/pair`.
3. Both save the other's fingerprint.

From then on, in private mode each server only answers trusted certificates. The exception is `/pair`. A code seen by someone
else stops working when it is closed.

## The messages

Everything goes through `/api/localsend/v2/`. LocalSend's endpoints are `info`, `register`, `prepare-upload`, `upload` and
`cancel`. These are our own:

| Endpoint | What for | Answered by |
| --- | --- | --- |
| `POST /pair` | Pairing with the key in the QR code | Mac |
| `POST /notchlink` | Notifications, calls and commands | Both |
| `POST /photo` | The phone's latest photo | Mac |
| `GET /resume` | From which byte to continue a file | Both |

LocalSend ignores these, and the fields we add to the device info: the phone's battery, the Mac's displays, its Wi-Fi
hardware address, used to wake it up, and the VPN addresses of both.

Commands travel in `/notchlink`:

| Direction | Commands |
| --- | --- |
| Mac to phone | `ring`, `stopring`, `scan`, `silence`, `reply`, `dismiss` |
| Phone to Mac | `playpause`, `next`, `previous`, `volumeup`, `volumedown`, `mute`, `lock`, `sleep`, `dismissed`, `ringstopped` |

Both apps only obey trusted devices, even with private mode off.

## A transfer

1. The sender asks for permission with `prepare-upload` and the list of files.
2. The receiver asks the user, or accepts by itself, depending on the setting. It returns a key for each file.
3. Each file goes in an `upload`. If it comes with a SHA-256, it is checked at the end.
4. On Android, an incomplete file stays hidden from other apps until it is finished.

## When the connection drops

The sender asks `/resume` how much arrived and continues from there. Each side waits a different time:

| Receiver | How long it waits |
| --- | --- |
| Mac | 20 minutes without receiving any data (`resumeWindow`) |
| Phone | 1 minute with a file halfway (`RESUME_WINDOW_MS` in `Server.kt`) |

The Mac waits longer because Android may close the app in the middle of a send. The phone saves what it was sending in
`PendingSend` and picks it up when the system opens the service again.

## What is stored

| What | Where |
| --- | --- |
| The Mac's certificate | `NotchLink/` in Application Support |
| The phone's key | Android Keystore. It can't be copied |
| Notification history | `NotchLink/history.json`. 7 days and up to 200 entries, without verification codes |
| Files received on the phone | Downloads |

## What uses other programs

The phone's screen and camera use `scrcpy` and `adb`, if installed. Controlling the Mac from the phone uses macOS Screen
Sharing, with our own client in `Vnc.kt`.
