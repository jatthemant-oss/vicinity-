# Vicinity

Voice and video calls between two Android phones over **Wi-Fi Direct** — no internet,
no SIM, no account and no server in the middle.

The UI follows the **Porcelain** theme (light, deep blue accent).

## How it works

1. `WifiDirectManager` uses the Android Wi-Fi P2P API to discover nearby phones and form a
   direct group. One phone becomes the group owner (`192.168.49.1`), the other joins it.
2. `Signaling` opens a plain TCP socket on port `8988` over that local link and swaps SDP
   and ICE messages as JSON lines. There is no cloud relay.
3. `RtcClient` runs a WebRTC peer connection with **no STUN/TURN servers** — both devices
   sit on the same subnet, so host candidates are enough and media never leaves the link.


## First run

The app opens on a setup screen that lists every prerequisite with its live state and a
button that opens the exact system screen:

| Requirement | Destination |
|---|---|
| Wi-Fi | `Settings.ACTION_WIFI_SETTINGS` |
| Location services (Android 12 and 12L only) | `Settings.ACTION_LOCATION_SOURCE_SETTINGS` |
| Camera, microphone, nearby devices | runtime permission dialog, or the app's own settings page if permanently denied |

"Start using Vicinity" stays disabled until Wi-Fi is on, location services are on (Android 12),
and the permissions are granted. Phones without Wi-Fi Direct hardware are told so directly.

## Requirements

- Android 12 (API 31) or newer on both phones
- Wi-Fi chip with Wi-Fi Direct support (almost every phone since 2015)
- Same app installed on both devices
- Phones within roughly 50–100 m, line of sight works best

## Build

```bash
./gradlew assembleDebug
```

The APK lands in `app/build/outputs/apk/debug/app-debug.apk`.

## Permissions

Camera, microphone, and nearby devices (Wi-Fi Direct). Nothing is uploaded anywhere.

## Status

Working proof of concept: discovery, group formation, signaling, audio and video.
Known gaps: no foreground service yet (a call stops if the app is swiped away), no
reconnect handling after the link drops, and call history is not persisted.
