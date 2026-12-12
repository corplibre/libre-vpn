# Managed configuration (AppConfig) reference

libre-vpn reads Android [managed configurations](https://developer.android.com/work/managed-configurations). It reads them at startup and whenever they change.

## Setting up a device

1. Install the app from your MDM.
2. Set the keys below.
3. **Make the app the always-on VPN** (a device policy setting of your MDM, not a key of this app). The tunnel then comes up without the user doing anything.

Without step 3 the user has to open the app and accept the Android VPN prompt once.

## Keys

| Key | Type | Default | Meaning |
|---|---|---|---|
| `tunnels` | bundle array | none | The connections, see below |
| `active_tunnel` | string | first in the list | Which one to use. If it names a tunnel that does not exist, nothing is connected |
| `auto_connect` | bool | `false` | Connect when the configuration arrives and after a reboot (needs the VPN permission) |
| `allow_switch` | bool | `false` | The user may choose another tunnel |
| `allow_user_disconnect` | bool | `false` | The user may disconnect in the app. The choice lasts until reboot |
| `allow_user_profiles` | bool | `false` | The user may add tunnels by loading a configuration file. They are kept apart from delivered ones, and a delivery never changes them |
| `slot_owner` | choice | `vpn_app` | Who provides the VPN on this device. With `embedded`, `external` or `none` the app never starts a VPN. An unrecognised value counts as `none` |
| `disable_config_export` | bool | `false` | Kept for compatibility. The app never exports managed tunnels |

When none of these keys is set the device counts as unmanaged.

### Elements of `tunnels`

| Key | Required | Meaning |
|---|---|---|
| `name` | yes | Unique name |
| `protocol` | no | `wireguard` (default). Others are reported as unsupported |
| `config` | one of the two | wg-quick configuration text |
| `config_base64` | one of the two | The same, Base64 encoded, for consoles without multi-line input. `config` wins |
| `apps` | no | Comma separated package names that may use the tunnel. Overrides the configuration. If none of them is installed, the tunnel is not started |
| `routes` | no | Comma separated destinations (`10.0.0.0/8`) routed into the tunnel. Overrides the configuration |

Example:

```json
{
  "tunnels": [
    {
      "name": "office",
      "config": "[Interface]\nPrivateKey = ...\nAddress = 10.0.0.2/32\n\n[Peer]\nPublicKey = ...\nEndpoint = vpn.example.com:51820\nAllowedIPs = 10.0.0.0/8\n"
    }
  ]
}
```

## Updates and removal

- A changed tunnel is restarted. An unchanged one is left alone.
- A tunnel removed from the list is disconnected and deleted from the device.
- A broken update keeps the previous version of that tunnel and is reported on the app's screen.

## Secrets

Managed configurations are visible to the administrators of your MDM. Give every device its own key. Error messages and logs carry codes, not configuration content.

## Compatibility

`tunnels` elements with just `name` and `config`, as used by [managed-tunnel-android](https://github.com/corplibre/managed-tunnel-android), are read as WireGuard tunnels. The package name differs, so the configuration has to be assigned to this app.

## Without management

On a device without managed configuration the app offers two ways to add a connection, from the ＋ button in the top right. "Load configuration file": pick a wg-quick file; the tunnel is named after the file. The file is read natively, and its content never reaches the JavaScript side. "Add manually": type the name, keys, addresses and server; only what is typed passes from the screen to native storage. Both are stored encrypted and go through the same validation. Managed devices offer the same two only when `allow_user_profiles` is set.
