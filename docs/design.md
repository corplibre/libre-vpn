# Design

## Principles

1. **Management lives in the MDM or service; the device stays thin.** It receives configuration and connects.
2. **One owner for the VPN slot.** Android runs one VPN at a time. Which app holds it is set by policy (`slot_owner`). There is no priority scheme and no arbitration between apps.
3. **A VPN on the device is not the only answer.** A subnet router or a private mobile network may suit fixed equipment better; those are outside this repository.

## Structure

```
app (Expo UI)
  └─ modules/libre-tunnel      state and actions only, no secrets cross into JavaScript
       └─ android/tunnel-core  VpnService, managed configuration, policy, encrypted store
            └─ Engine          android/engine-wireguard (later: OpenVPN, OpenConnect)
```

- `tunnel-core` has no React dependency, so other apps can embed it, and the service works with no UI running (always-on, boot).
- An engine asks for the VPN interface when it knows the network parameters (`EngineHost.establish`). Some protocols learn them only after authentication. The administrator's `apps` and `routes` are enforced there, once, for every engine.
- Engines are found with `ServiceLoader`.
- When switching tunnels the new interface is established before the old engine stops.
- Certificate based protocols will receive a reference to a key (`CredentialRef`), never the key itself, whatever CA or MDM issued it.

## Roadmap

| Step | Contents |
|---|---|
| 1 (now) | WireGuard, managed configuration, always-on, Android |
| 2 | Enrollment with a server, status reporting, network change handling, manual import. Done so far: file import, and the library side of fetching a tunnel from a server (not yet reachable from the app) |
| 3 | OpenVPN (openvpn3 under MPL-2.0), certificates (EST, SCEP, KeyChain, PKCS#12) |
| 4 | OpenConnect (libopenconnect, LGPL, dynamically linked) |
| 5 | IKEv2 using the platform implementation |
| later | iOS |

## Not yet done

- Reconnecting when the network changes (Wi-Fi to mobile)
- Testing on physical devices and with third-party MDM products
- Release signing and distribution

## Access with subscriber authentication (decided 2026-12-12, not implemented)

libre-vpn is also meant as an access entry where bringing the tunnel up authenticates the subscriber:

- the app speaks **IKEv2 with EAP**; the gateway delegates authentication to **RADIUS**, which checks
  the subscriber in the HSS, so that Wi-Fi admission, the tunnel and IMS share one identity;
- the app never speaks RADIUS, and new authentication methods are added on the gateway side.

Open: the first EAP method (EAP-MSCHAPv2 is proposed), how to limit the tunnel to chosen apps with
the Android platform IKEv2 client, and whether IKEv2 moves ahead of OpenVPN and OpenConnect in the
roadmap.
