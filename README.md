# libre-vpn

A VPN client for Android that is configured by your device management, not by the person holding the device. Apache-2.0.

**Status: early development.** WireGuard with managed configuration, or with a configuration file the user loads, works on an Android emulator. Nothing is released yet, and no binaries are published.

- [Managed configuration reference](docs/managed-configuration.md)
- [Design and roadmap](docs/design.md)

## What it aims to be

- **Managed first.** The app reads Android managed configurations (AppConfig). Push the configuration from your MDM and set the app as the always-on VPN; the user types nothing.
- **Several protocols, one app.** WireGuard first, then OpenVPN, OpenConnect and the platform's IKEv2. One tunnel is active at a time.
- **Embeddable.** The tunnel code is a native library with no UI dependency. The UI is an Expo (React Native) app.
- **Permissive licensing.** No GPL code is included.

## Layout

| Path | Contents |
|---|---|
| `android/tunnel-core` | VPN service, managed configuration, state, engine interface |
| `android/engine-wireguard` | WireGuard engine (wireguard-go) |
| `app` | Expo app and the native module that bridges it to `tunnel-core` |
| `e2e` | Test device policy controller, test peer and scripts |
| `docs` | Design and the managed configuration reference |

## Building

Needs JDK 17, Node.js, and the Android SDK with NDK 27.1.12297006. The WireGuard build downloads Go (checksum verified).

```sh
# unit tests of the native libraries
cd android && ./gradlew testDebugUnitTest

# the app
cd app && npm ci && npx expo prebuild --platform android
cd android && ./gradlew :app:assembleRelease -PreactNativeArchitectures=arm64-v8a
```

The release build above is signed with the debug key and is for testing only.

## End-to-end test

On a throwaway emulator without accounts (the test makes its own app the device owner):

```sh
SERIAL=emulator-5554 e2e/run.sh app/android/app/build/outputs/apk/release/app-release.apk
```

## Trademarks

"WireGuard" is a registered trademark of Jason A. Donenfeld. This project is not affiliated with or endorsed by the WireGuard project.
