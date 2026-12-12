# Showing the VPN state in the Libre Corp phone app (Android)

The phone app only displays the state. It cannot connect, disconnect or read configuration.

```kotlin
val uri = Uri.parse("content://info.rex.libre.vpn.status/state")
contentResolver.query(uri, null, null, null, null)?.use {
    val state = if (it.moveToFirst()) it.getString(0) else null
    // disconnected, connecting, connected, failed
}
contentResolver.registerContentObserver(uri, false, observer) // query again on change
```

The caller needs `<queries><package android:name="info.rex.libre.vpn" /></queries>`. Only
`info.rex.libre.phone` is answered; others get a `SecurityException`. A null cursor means libre-vpn
is not installed. Query once before registering the observer: changes are announced after the first
query.
